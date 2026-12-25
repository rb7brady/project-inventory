package discinventory.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.awaitility.Awaitility.await;

import discinventory.testing.StubServer;
import discinventory.testing.TestDatabase;
import discinventory.timing.RequestDeadline;
import discinventory.timing.RequestDeadlineForTests;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.SSLContext;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;

@ExtendWith(OutputCaptureExtension.class)
class DatabaseConnectorTest {

  private static final String INSERT = "insert into manufacturer (name) values ('Not Allowed')";

  @AfterEach
  void removeSamples() {
    TestDatabase.sql().update("delete from manufacturer");
  }

  @Test
  void theDatabaseItselfRefusesChanges() throws Exception {
    try (Connection connection = realConnector().getConnection()) {
      assertThat(connection.getAutoCommit()).isTrue();
      assertThatThrownBy(() -> connection.createStatement().executeUpdate(INSERT))
          .isInstanceOfSatisfying(
              SQLException.class,
              // PostgreSQL's code for a change in a read-only transaction.
              refused -> assertThat(refused.getSQLState()).isEqualTo("25006"));
    }

    try (Connection ordinary = TestDatabase.ordinaryConnection()) {
      assertThat(ordinary.createStatement().executeUpdate(INSERT)).isEqualTo(1);
    }
  }

  @Test
  void theDatabaseStopsASlowRead() throws Exception {
    try (Connection connection = realConnector().getConnection()) {
      SQLException stopped =
          catchThrowableOfType(
              SQLException.class,
              () -> connection.createStatement().execute("select pg_sleep(2.5)"));

      assertThat(DatabaseFailures.isUnavailable(stopped)).isTrue();
      assertThat(stopped.getSQLState()).isEqualTo("57014");
      assertThat(connection.getNetworkTimeout()).isEqualTo(3000);
    }
  }

  @Test
  void nothingStaysOpenAfterwards(CapturedOutput log) throws Exception {
    try (Connection connection = realConnector().getConnection()) {
      assertThat(connection.isValid(1)).isTrue();
      assertThat(openInDatabase()).isEqualTo(1);
    }

    await().atMost(Duration.ofSeconds(5)).until(() -> openInDatabase() == 0);
    assertThat(log.toString())
        .containsPattern("Database connection opened in \\d+ ms after 1 try")
        .contains("Database connection closed");
  }

  @Test
  void aThirdRequestWaitsForItsTurn() throws Exception {
    DatabaseConnector connector = realConnector();
    Connection first = connector.getConnection();
    Connection second = connector.getConnection();
    CompletableFuture<Connection> third = connectLater(connector);

    Thread.sleep(300);
    assertThat(third).isNotDone();
    assertThat(openInDatabase()).isEqualTo(2);

    first.close();
    // Closing twice must not let in more than one.
    first.close();
    Connection thirdOpen = third.get(5, TimeUnit.SECONDS);
    CompletableFuture<Connection> fourth = connectLater(connector);
    Thread.sleep(300);
    assertThat(fourth).isNotDone();

    second.close();
    fourth.get(5, TimeUnit.SECONDS).close();
    thirdOpen.close();
  }

  @Test
  void waitingForATurnCountsTowardTheTimeLimit() throws Exception {
    DatabaseConnector connector =
        new DatabaseConnector(
            limit -> TestDatabase.appPassword(),
            PostgresOpener.unencrypted(realSettings()),
            new LogCleaner(realSettings()),
            Duration.ofMillis(400),
            Stopwatch.REAL);
    try (Connection first = connector.getConnection();
        Connection second = connector.getConnection()) {
      assertThatThrownBy(connector::getConnection)
          .isInstanceOf(DatabaseUnavailableException.class)
          .hasMessageContaining("stayed in use for 400 ms");
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"08001", "08006", "57P03", "53300"})
  void aPassingFailureIsTriedAgain(String code) throws Exception {
    FakeTime time = new FakeTime();
    FakeDatabase database = new FakeDatabase(time, code, code, code, code);

    database.connector().getConnection().close();

    assertThat(database.tries).hasValue(5);
    assertThat(time.pauses)
        .containsExactly(
            Duration.ofMillis(500),
            Duration.ofSeconds(1),
            Duration.ofSeconds(2),
            Duration.ofSeconds(2));
    assertThat(database.passwordsUsed).doesNotHaveDuplicates().hasSize(5);
  }

  @ParameterizedTest
  @ValueSource(strings = {"28P01", "28000", "3D000"})
  void aLastingFailureIsNotTriedAgain(String code) {
    FakeDatabase database = new FakeDatabase(new FakeTime(), code);

    assertThatThrownBy(() -> database.connector().getConnection())
        .isInstanceOf(DatabaseUnavailableException.class)
        .hasMessageContaining(code);
    assertThat(database.tries).hasValue(1);
  }

  @Test
  void anUnreachableDatabaseIsGivenUpInTimeAndWorksOnceItIsBack() throws Exception {
    FakeTime time = new FakeTime();
    FakeDatabase database = new FakeDatabase(time);
    database.timePerTry = Duration.ofSeconds(5);
    database.down = true;
    DatabaseConnector connector = database.connector();

    for (int request = 1; request <= DatabaseConnector.MOST_OPEN + 1; request++) {
      long started = time.nanos();
      assertThatThrownBy(connector::getConnection).isInstanceOf(DatabaseUnavailableException.class);
      assertThat(Duration.ofNanos(time.nanos() - started))
          .isBetween(Duration.ofSeconds(19), Duration.ofSeconds(22));
    }

    database.down = false;
    connector.getConnection().close();
  }

  @Test
  void aServerThatNeverAnswersIsGivenUpInTime() throws Exception {
    try (StubServer server = StubServer.silent()) {
      DatabaseSettings settings = settingsFor("localhost", server.port());
      DatabaseConnector connector =
          new DatabaseConnector(
              limit -> "unused",
              PostgresOpener.unencrypted(settings),
              new LogCleaner(settings),
              Duration.ofSeconds(1),
              Stopwatch.REAL);

      long started = System.nanoTime();
      assertThatThrownBy(connector::getConnection).isInstanceOf(DatabaseUnavailableException.class);

      assertThat(Duration.ofNanos(System.nanoTime() - started))
          .isBetween(Duration.ofMillis(500), Duration.ofMillis(1800));
    }
  }

  @Test
  void aDatabaseThatWakesUpIsReached() throws Exception {
    try (PostgreSQLContainer sleeping = new PostgreSQLContainer(TestDatabase.POSTGRES_IMAGE)) {
      sleeping.start();
      DatabaseSettings settings =
          new DatabaseSettings(
              sleeping.getHost(),
              sleeping.getMappedPort(5432),
              sleeping.getDatabaseName(),
              sleeping.getUsername(),
              null,
              sleeping.getPassword());
      DatabaseConnector connector =
          DatabaseConfiguration.localConnector(settings, new LogCleaner(settings));
      var docker = DockerClientFactory.instance().client();
      docker.pauseContainerCmd(sleeping.getContainerId()).exec();
      CompletableFuture<Connection> waiting = connectLater(connector);

      Thread.sleep(1500);
      assertThat(waiting).isNotDone();
      docker.unpauseContainerCmd(sleeping.getContainerId()).exec();

      try (Connection connection = waiting.get(20, TimeUnit.SECONDS)) {
        assertThat(connection.isValid(1)).isTrue();
      }
    }
  }

  @Test
  void aNewTokenIsUsedEachTimeAndNeverLogged(CapturedOutput log) throws Exception {
    List<String> tokens = new ArrayList<>();
    DatabaseConnector connector =
        new DatabaseConnector(
            limit -> {
              tokens.add("marked-token-" + (tokens.size() + 1));
              return tokens.getLast();
            },
            PostgresOpener.unencrypted(realSettings()),
            new LogCleaner(realSettings()));

    for (int request = 1; request <= 2; request++) {
      assertThatThrownBy(connector::getConnection)
          .isInstanceOf(DatabaseUnavailableException.class)
          .hasMessageContaining("28P01")
          .hasMessageContaining("[account]")
          .hasMessageNotContainingAny("marked-token", TestDatabase.appUser());
    }

    assertThat(tokens).containsExactly("marked-token-1", "marked-token-2");
    assertThat(log.toString()).doesNotContain("marked-token");
  }

  @Test
  void theLiveSettingsDemandFullChecks() {
    var properties =
        PostgresOpener.verified(settingsFor("db.example.com", 5432))
            .properties("unused", Duration.ofMillis(21_400));

    assertThat(properties)
        .containsEntry("sslmode", "verify-full")
        .containsEntry("sslfactory", "org.postgresql.ssl.DefaultJavaSSLFactory")
        .containsEntry("loginTimeout", "21.400")
        .containsEntry("connectTimeout", "5");
    assertThat(DatabaseConnector.MOST_OPEN).isEqualTo(2);
    assertThat(DatabaseConnector.TIME_TO_CONNECT).isEqualTo(Duration.ofSeconds(22));
  }

  @Test
  void aServerWithAnUntrustedCertificateIsRefusedAtOnce() throws Exception {
    try (StubServer impostor = StubServer.encrypted(StubServer.certificateFor("localhost"))) {
      assertThatThrownBy(liveConnectorTo(impostor)::getConnection)
          .isInstanceOf(DatabaseUnavailableException.class)
          .hasMessageContaining("refused the connection")
          .hasMessageContaining("certification path");
      assertThat(impostor.visits()).isEqualTo(1);
    }
  }

  @Test
  void aTrustedCertificateForAnotherNameIsRefusedAtOnce() throws Exception {
    SSLContext usual = SSLContext.getDefault();
    SSLContext otherName = StubServer.certificateFor("other.example.com");
    try (StubServer impostor = StubServer.encrypted(otherName)) {
      SSLContext.setDefault(otherName);
      assertThatThrownBy(liveConnectorTo(impostor)::getConnection)
          .isInstanceOf(DatabaseUnavailableException.class)
          .hasMessageContaining("refused the connection")
          .hasMessageContaining("could not be verified");
      assertThat(impostor.visits()).isEqualTo(1);
    } finally {
      SSLContext.setDefault(usual);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"db.example.com", "10.0.0.5", "localhost.", "fd00::1", "a/b"})
  void theTestProfileRefusesARealAddress(String host) {
    DatabaseSettings settings = settingsFor(host, 5432);

    assertThatThrownBy(
            () -> DatabaseConfiguration.localConnector(settings, new LogCleaner(settings)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("only accepts a throwaway database");
  }

  @ParameterizedTest
  @ValueSource(strings = {"localhost", "127.0.0.1", "db"})
  void theTestProfileAcceptsAThrowawayAddress(String host) {
    DatabaseSettings settings = settingsFor(host, 5432);

    assertThat(DatabaseConfiguration.localConnector(settings, new LogCleaner(settings)))
        .isNotNull();
  }

  @Test
  void exactlyOneWayToSignInMustBeChosen() {
    MockEnvironment both = new MockEnvironment();
    both.setActiveProfiles("aurora", "local");
    MockEnvironment one = new MockEnvironment();
    one.setActiveProfiles("local");

    assertThatThrownBy(() -> new DatabaseConfiguration(both))
        .hasMessageContaining("Choose exactly one profile: aurora, local or live.");
    assertThatThrownBy(() -> new DatabaseConfiguration(new MockEnvironment()))
        .hasMessageContaining("Choose exactly one profile: aurora, local or live.");
    assertThat(new DatabaseConfiguration(one)).isNotNull();
  }

  @ParameterizedTest
  @ValueSource(strings = {"aurora", "live"})
  void theRealDatabaseIsOnlyUsedWithTheAppsOwnAccount(String profile) {
    MockEnvironment environment = new MockEnvironment();
    environment.setActiveProfiles(profile);
    DatabaseSettings settings =
        new DatabaseSettings("db.example.com", 5432, "example", "postgres", "us-east-1", null);

    assertThatThrownBy(() ->
            new DatabaseConfiguration(environment)
                .databaseConnector(settings, new LogCleaner(settings), () -> "db.example.com"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Set database.user to inventory_app.");
  }

  @Test
  void onlineTheAddressIsAskedForAtEachConnectionAndNotBefore() throws Exception {
    AtomicInteger asked = new AtomicInteger();
    try (StubServer impostor = StubServer.encrypted(StubServer.certificateFor("localhost"))) {
      DatabaseSettings settings =
          new DatabaseSettings(
              null, impostor.port(), "example", "inventory_app", "us-east-1", null);
      DatabaseConnector connector =
          DatabaseConfiguration.liveConnector(
              settings,
              new LogCleaner(settings),
              () -> AwsBasicCredentials.create("EXAMPLEKEYID", "example-secret"),
              () -> {
                asked.incrementAndGet();
                return "localhost";
              });
      assertThat(asked).hasValue(0);

      // The same full checks as on the owner's computer.
      assertThatThrownBy(connector::getConnection).hasMessageContaining("certification path");

      assertThat(asked.get()).isPositive();
      assertThat(impostor.visits()).isEqualTo(1);
      assertThat(connector.isAnyOpen()).isFalse();
    }
  }

  @Test
  void connectingLeavesTimeToReadWithinTheWholeRequest() throws Exception {
    List<Duration> limits = new ArrayList<>();
    DatabaseSettings settings = settingsFor("localhost", 1);
    DatabaseConnector connector =
        new DatabaseConnector(
            limit -> {
              limits.add(limit);
              throw new DatabaseUnavailableException("made up");
            },
            PostgresOpener.unencrypted(settings),
            new LogCleaner(settings));

    RequestDeadlineForTests.startWith(Duration.ofSeconds(10));
    try {
      assertThatThrownBy(connector::getConnection).hasMessageContaining("made up");
      RequestDeadlineForTests.startWith(Duration.ofSeconds(3));
      assertThatThrownBy(connector::getConnection).hasMessageContaining("no time left");
    } finally {
      RequestDeadline.clear();
    }

    assertThat(limits)
        .singleElement(InstanceOfAssertFactories.DURATION)
        .isBetween(Duration.ofSeconds(6), Duration.ofMillis(6500));
    assertThat(RequestDeadline.WHOLE_REQUEST).isEqualTo(Duration.ofSeconds(27));
  }

  private static DatabaseConnector realConnector() {
    return DatabaseConfiguration.localConnector(realSettings(), new LogCleaner(realSettings()));
  }

  private static DatabaseSettings realSettings() {
    return new DatabaseSettings(
        TestDatabase.host(),
        TestDatabase.port(),
        TestDatabase.name(),
        TestDatabase.appUser(),
        null,
        TestDatabase.appPassword());
  }

  private static DatabaseSettings settingsFor(String host, int port) {
    return new DatabaseSettings(host, port, "example", "example_user", "us-east-1", "example");
  }

  /** Wired exactly as for Aurora, but with made-up AWS keys and a server on this computer. */
  private static DatabaseConnector liveConnectorTo(StubServer server) {
    DatabaseSettings settings = settingsFor("localhost", server.port());
    return DatabaseConfiguration.auroraConnector(
        settings,
        new LogCleaner(settings),
        () -> AwsBasicCredentials.create("EXAMPLEKEYID", "example-secret"));
  }

  private static CompletableFuture<Connection> connectLater(DatabaseConnector connector) {
    return CompletableFuture.supplyAsync(() -> {
      try {
        return connector.getConnection();
      } catch (SQLException e) {
        throw new IllegalStateException(e);
      }
    });
  }

  private static int openInDatabase() {
    return TestDatabase.sql()
        .queryForObject(
            "select count(*) from pg_stat_activity where application_name = ?",
            Integer.class,
            PostgresOpener.APPLICATION_NAME);
  }

  private static final class FakeTime implements Stopwatch {
    private final List<Duration> pauses = new ArrayList<>();
    private Duration now = Duration.ZERO;

    @Override
    public long nanos() {
      return now.toNanos();
    }

    @Override
    public void pause(Duration time) {
      pauses.add(time);
      pass(time);
    }

    private void pass(Duration time) {
      now = now.plus(time);
    }
  }

  /** Fails with each given code in turn, then works. */
  private static final class FakeDatabase {
    private final AtomicInteger tries = new AtomicInteger();
    private final List<String> passwordsUsed = new ArrayList<>();
    private final Deque<String> failures;
    private final FakeTime time;
    private Duration timePerTry = Duration.ofMillis(10);
    private boolean down;

    private FakeDatabase(FakeTime time, String... failures) {
      this.time = time;
      this.failures = new ArrayDeque<>(List.of(failures));
    }

    private DatabaseConnector connector() {
      DatabaseSettings settings = settingsFor("localhost", 1);
      AtomicInteger made = new AtomicInteger();
      return new DatabaseConnector(
          limit -> "password-" + made.incrementAndGet(),
          this::open,
          new LogCleaner(settings),
          DatabaseConnector.TIME_TO_CONNECT,
          time);
    }

    private Connection open(String password, Duration limit) throws SQLException {
      tries.incrementAndGet();
      passwordsUsed.add(password);
      time.pass(timePerTry.compareTo(limit) < 0 ? timePerTry : limit);
      if (down) {
        throw new SQLException("no answer", "08001");
      }
      if (!failures.isEmpty()) {
        throw new SQLException("made up", failures.pop());
      }
      return TestDatabase.ordinaryConnection();
    }
  }
}
