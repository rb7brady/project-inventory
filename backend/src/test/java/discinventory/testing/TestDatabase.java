package discinventory.testing;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/** A throwaway PostgreSQL, started once per run, with the project's own migrations applied. */
public final class TestDatabase {

  public static final String POSTGRES_IMAGE = "postgres:17.12";
  // The same image and settings file as .github/workflows/migrate.yml.
  private static final String FLYWAY_IMAGE = "flyway/flyway:13.15.0";
  private static final String NAME = "inventory";
  private static final String USER = "test_account";
  private static final String PASSWORD = "pw-" + UUID.randomUUID();
  private static final String APP_USER = "inventory_app";
  private static final String APP_PASSWORD = "pw-" + UUID.randomUUID();
  private static final PostgreSQLContainer CONTAINER = start();

  private TestDatabase() {}

  private static PostgreSQLContainer start() {
    Network network = Network.newNetwork();
    PostgreSQLContainer postgres =
        new PostgreSQLContainer(POSTGRES_IMAGE)
            .withNetwork(network)
            .withNetworkAliases("db")
            .withDatabaseName(NAME)
            .withUsername(USER)
            .withPassword(PASSWORD);
    postgres.start();
    applyMigrations(network);
    // Online this account signs in through AWS, so its migration gives it no password.
    sqlOn(postgres).execute("alter role %s password '%s'".formatted(APP_USER, APP_PASSWORD));
    return postgres;
  }

  private static void applyMigrations(Network network) {
    try (GenericContainer<?> flyway = new GenericContainer<>(FLYWAY_IMAGE)) {
      flyway
          .withNetwork(network)
          .withEnv("FLYWAY_DB_URL", "jdbc:postgresql://db:5432/" + NAME)
          .withEnv("FLYWAY_DB_USER", USER)
          .withEnv("FLYWAY_DB_TOKEN", PASSWORD)
          .withCopyFileToContainer(MountableFile.forHostPath("../db"), "/flyway/project")
          .withCommand(
              "-workingDirectory=/flyway/project",
              "-configFiles=/flyway/project/flyway.toml",
              "migrate")
          .withStartupCheckStrategy(new OneShotStartupCheckStrategy())
          .start();
    }
  }

  public static String host() {
    return CONTAINER.getHost();
  }

  public static int port() {
    return CONTAINER.getMappedPort(5432);
  }

  public static String name() {
    return NAME;
  }

  /** The account that applied the migrations. The app itself never uses it. */
  public static String user() {
    return USER;
  }

  public static String password() {
    return PASSWORD;
  }

  /** The limited account the app signs in with. */
  public static String appUser() {
    return APP_USER;
  }

  public static String appPassword() {
    return APP_PASSWORD;
  }

  /** An ordinary connection, without any of the app's own limits. */
  public static Connection ordinaryConnection() throws SQLException {
    return dataSource(CONTAINER, USER, PASSWORD).getConnection();
  }

  public static JdbcTemplate sql() {
    return sqlOn(CONTAINER);
  }

  /** What the app's account can do, without the read-only setting the app adds for now. */
  public static JdbcTemplate sqlAsApp() {
    return new JdbcTemplate(dataSource(CONTAINER, APP_USER, APP_PASSWORD));
  }

  private static JdbcTemplate sqlOn(PostgreSQLContainer postgres) {
    return new JdbcTemplate(dataSource(postgres, USER, PASSWORD));
  }

  private static PGSimpleDataSource dataSource(
      PostgreSQLContainer postgres, String user, String password) {
    PGSimpleDataSource source = new PGSimpleDataSource();
    source.setServerNames(new String[] {postgres.getHost()});
    source.setPortNumbers(new int[] {postgres.getMappedPort(5432)});
    source.setDatabaseName(NAME);
    source.setUser(user);
    source.setPassword(password);
    source.setApplicationName("test-helper");
    return source;
  }
}
