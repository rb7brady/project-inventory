package discinventory.release;

import static org.assertj.core.api.Assertions.assertThat;

import discinventory.database.DatabaseConnector;
import discinventory.database.DatabaseConnectorForTests;
import discinventory.database.DatabaseSettings;
import discinventory.database.LogCleaner;
import discinventory.settings.LiveSettings;
import discinventory.settings.Setting;
import discinventory.settings.SettingsForTests;
import discinventory.settings.SettingsUnavailableException;
import discinventory.testing.MovableClock;
import discinventory.testing.TestDatabase;
import discinventory.testing.TestSettings;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/** The live-only steps, tried one by one. The app itself is never run with its live settings. */
class SelfCheckTest {

  private static final String A_WEB_REQUEST = "{\"http\":{\"method\":\"POST\"}}";

  private final MovableClock clock = new MovableClock();
  private final TestSettings values = new TestSettings(true, clock);
  private final DatabaseConnector database =
      DatabaseConnectorForTests.to(
          TestDatabase.port(), TestDatabase.appUser(), TestDatabase.appPassword());

  private DirectRuns runs(String profile, LiveSettings settings, DatabaseConnector connector) {
    MockEnvironment environment = new MockEnvironment();
    environment.setActiveProfiles(profile);
    LogCleaner cleaner =
        new LogCleaner(new DatabaseSettings("localhost", 1, "x", "inventory_app", null, null));
    return new DirectRuns(
        new SelfCheck(environment, settings, connector, cleaner),
        settings,
        connector,
        JsonMapper.shared());
  }

  /** The answer, or nothing if the request was passed on to the ordinary rules. */
  private static MockHttpServletResponse send(
      DirectRuns runs, String method, String address, String description) throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest(method, address);
    if (description != null) {
      request.addHeader(DirectRuns.WEB_REQUEST, description);
    }
    MockHttpServletResponse response = new MockHttpServletResponse();
    MockFilterChain ordinaryRules = new MockFilterChain();
    runs.doFilter(request, response, ordinaryRules);
    return ordinaryRules.getRequest() == null ? response : null;
  }

  private static String check(DirectRuns runs) throws Exception {
    return send(runs, "POST", DirectRuns.SELF_CHECK, "null").getContentAsString();
  }

  @Test
  void aDirectRunPassesWhenEverythingIsThere() throws Exception {
    assertThat(check(runs("live", values.live(), database))).isEqualTo("{\"status\":\"ok\"}");
  }

  @Test
  void aWebRequestIsNeverAnswered() throws Exception {
    DirectRuns runs = runs("live", values.live(), database);

    for (String address :
        new String[] {DirectRuns.SELF_CHECK, DirectRuns.BEFORE_COPY, DirectRuns.AFTER_COPY}) {
      assertThat(send(runs, "POST", address, A_WEB_REQUEST)).as(address).isNull();
      assertThat(send(runs, "GET", address, "null")).as(address).isNull();
    }
    assertThat(send(runs, "POST", DirectRuns.SELF_CHECK, null)).isNull();
    assertThat(send(runs, "POST", DirectRuns.SELF_CHECK + "/", "null")).isNull();
    // Nor can a direct run stand in for the adapter's own steps.
    assertThat(send(runs, "POST", DirectRuns.AFTER_COPY, "null")).isNull();
  }

  @ParameterizedTest
  @EnumSource(Setting.class)
  void itFailsOnAMissingSettingAndNamesIt(Setting setting) throws Exception {
    values.change(setting, "");
    clock.moveAhead(Duration.ofMinutes(6));

    assertThat(check(runs("live", values.live(), database)))
        .contains("\"status\":\"failed\"", setting.label() + " is missing");
  }

  @ParameterizedTest
  @ValueSource(strings = {"aurora", "local"})
  void itFailsWithTheWrongProfile(String profile) throws Exception {
    assertThat(check(runs(profile, values.live(), database)))
        .contains("\"status\":\"failed\"", "not running with its live settings");
  }

  @Test
  void itFailsWithTheAddressOfAComputer() throws Exception {
    LiveSettings notOnline = new TestSettings(false, clock).live();

    assertThat(check(runs("live", notOnline, database)))
        .contains("\"status\":\"failed\"", "public address is not a secure one");
  }

  @Test
  void itFailsWhenTheDatabaseCannotBeReachedWithoutNamingTheAccount() throws Exception {
    DatabaseConnector wrong =
        DatabaseConnectorForTests.to(TestDatabase.port(), "inventory_app", "not-the-password");

    assertThat(check(runs("live", values.live(), wrong)))
        .contains("\"status\":\"failed\"", "The database did not work", "28P01")
        .doesNotContain("inventory_app");
  }

  @Test
  void itFailsWithAnotherDatabaseAccount() throws Exception {
    DatabaseConnector asAnother =
        DatabaseConnectorForTests.to(
            TestDatabase.port(), TestDatabase.user(), TestDatabase.password());

    assertThat(check(runs("live", values.live(), asAnother)))
        .contains("\"status\":\"failed\"", "wrong account");
  }

  @Test
  void settingsAreReadOnlyAfterTheSavedCopyHasStarted() throws Exception {
    AtomicInteger reads = new AtomicInteger();
    LiveSettings fresh =
        SettingsForTests.from(
            () -> {
              reads.incrementAndGet();
              throw new SettingsUnavailableException("made up");
            },
            true,
            clock);
    DirectRuns runs = runs("live", fresh, database);

    assertThat(send(runs, "POST", DirectRuns.BEFORE_COPY, null).getStatus()).isEqualTo(204);
    assertThat(check(runs)).contains("not read before the saved copy");
    assertThat(reads).hasValue(0);

    assertThat(send(runs, "POST", DirectRuns.AFTER_COPY, null).getStatus()).isEqualTo(204);
    check(runs);
    assertThat(reads).hasValue(1);
  }

  @Test
  void noCopyIsSavedWhileASecretOrAConnectionIsHeld() throws Exception {
    DirectRuns withSecret = runs("live", values.live(), database);
    values.live().current();
    assertThat(send(withSecret, "POST", DirectRuns.BEFORE_COPY, null).getStatus()).isEqualTo(500);

    LiveSettings none = SettingsForTests.from(java.util.Map::of, true, clock);
    DirectRuns withConnection = runs("live", none, database);
    try (var open = database.getConnection()) {
      assertThat(open.isValid(1)).isTrue();
      assertThat(send(withConnection, "POST", DirectRuns.BEFORE_COPY, null).getStatus())
          .isEqualTo(500);
    }
    assertThat(send(withConnection, "POST", DirectRuns.BEFORE_COPY, null).getStatus())
        .isEqualTo(204);
  }
}
