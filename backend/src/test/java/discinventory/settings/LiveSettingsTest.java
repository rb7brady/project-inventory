package discinventory.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import discinventory.database.DatabaseSettings;
import discinventory.database.LogCleaner;
import discinventory.testing.MovableClock;
import discinventory.testing.StubWebServer;
import java.net.URI;
import java.time.Duration;
import java.util.Base64;
import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.ssm.SsmClient;

@ExtendWith(OutputCaptureExtension.class)
class LiveSettingsTest {

  private final MovableClock clock = new MovableClock();
  private final LogCleaner cleaner =
      new LogCleaner(new DatabaseSettings(null, 5432, "example", "inventory_app", null, null));
  private final Map<Setting, String> stored = new EnumMap<>(Setting.class);
  private boolean reachable = true;
  private int reads;

  private final LiveSettings settings = new LiveSettings(this::read, true, cleaner, clock);

  LiveSettingsTest() {
    stored.put(Setting.ENCRYPTION_SECRET, secretOf((byte) 1));
    stored.put(Setting.OWNER_EMAIL, "marked-owner@example.com");
    stored.put(Setting.GOOGLE_CLIENT_ID, "marked-client-id");
    stored.put(Setting.GOOGLE_CLIENT_SECRET, "marked-client-secret");
    stored.put(Setting.PUBLIC_ADDRESS, "https://app.example.com");
    stored.put(Setting.DATABASE_HOST, "marked-database.example.com");
  }

  private Map<Setting, String> read() {
    reads++;
    if (!reachable) {
      throw new SettingsUnavailableException("made up");
    }
    return new EnumMap<>(stored);
  }

  @Test
  void nothingIsReadBeforeTheSavedCopyHasStarted() {
    assertThatThrownBy(settings::current).isInstanceOf(SettingsUnavailableException.class);
    assertThat(reads).isZero();
    assertThat(settings.areHeld()).isFalse();

    settings.startReading();

    assertThat(settings.current().isOwner("MARKED-owner@example.com")).isTrue();
    assertThat(settings.databaseHost()).isEqualTo("marked-database.example.com");
    assertThat(reads).isEqualTo(1);
  }

  @Test
  void aReplacedSecretIsPickedUpAfterFiveMinutes() {
    settings.startReading();
    var before = settings.current().key();
    stored.put(Setting.ENCRYPTION_SECRET, secretOf((byte) 2));

    clock.moveAhead(Duration.ofSeconds(290));
    assertThat(settings.current().key()).isEqualTo(before);
    clock.moveAhead(Duration.ofSeconds(11));

    assertThat(settings.current().key()).isNotEqualTo(before);
    assertThat(reads).isEqualTo(2);
  }

  @Test
  void theLastValuesAreKeptFiveMoreMinutesWhenTheyCannotBeReadAgain() {
    settings.startReading();
    settings.current();
    reachable = false;

    clock.moveAhead(Duration.ofMinutes(9));
    assertThat(settings.current().ownerEmail()).isEqualTo("marked-owner@example.com");
    clock.moveAhead(Duration.ofSeconds(61));
    assertThatThrownBy(settings::current).isInstanceOf(SettingsUnavailableException.class);

    reachable = true;
    assertThat(settings.current()).isNotNull();
  }

  @Test
  void nobodyGetsInWhenTheyCannotBeReadTheFirstTime() {
    settings.startReading();
    reachable = false;

    assertThatThrownBy(settings::current).isInstanceOf(SettingsUnavailableException.class);
  }

  @ParameterizedTest
  @EnumSource(Setting.class)
  void aMissingOrEmptySettingLetsNobodyInAndIsNamed(Setting setting, CapturedOutput log) {
    settings.startReading();
    settings.current();
    for (String nothing : new String[] {null, " "}) {
      if (nothing == null) {
        stored.remove(setting);
      } else {
        stored.put(setting, nothing);
      }
      clock.moveAhead(Duration.ofMinutes(6));

      assertThatThrownBy(settings::current)
          .isInstanceOf(SettingsUnavailableException.class)
          .hasMessageContaining(setting.label() + " is missing");
    }
    assertThat(log.toString()).contains(setting.label() + " is missing").doesNotContain("marked-");
  }

  @ParameterizedTest
  @CsvSource({
    "ENCRYPTION_SECRET, dG9vIHNob3J0",
    "ENCRYPTION_SECRET, not base64!",
    "OWNER_EMAIL, nobody",
    "PUBLIC_ADDRESS, http://app.example.com",
    "PUBLIC_ADDRESS, https://localhost",
    "PUBLIC_ADDRESS, http://localhost:8080",
    "PUBLIC_ADDRESS, https://127.0.0.1",
    "PUBLIC_ADDRESS, https://app.example.com/page",
    "DATABASE_HOST, a/b"
  })
  void anUnusableSettingLetsNobodyInAndItsValueIsNotLogged(
      Setting setting, String value, CapturedOutput log) {
    settings.startReading();
    stored.put(setting, value);

    assertThatThrownBy(settings::current)
        .hasMessageContaining(setting.label() + " is not valid")
        .hasMessageNotContaining(value);
    assertThat(log.toString()).contains(setting.label() + " is not valid").doesNotContain(value);
  }

  @Test
  void valuesAreHiddenFromLaterLogLines() {
    settings.startReading();
    settings.current();

    String cleaned =
        cleaner.clean(
            "marked-owner@example.com marked-client-secret marked-database.example.com "
                + secretOf((byte) 1));

    assertThat(cleaned)
        .isEqualTo("[owner-email] [google-client-secret] [database-host] [encryption-secret]");
    assertThat(settings.current().toString()).doesNotContain("marked-");
  }

  @Test
  void onTheOwnersComputerTheyComeFromTheAppsPropertiesAtOnce() {
    MockEnvironment file =
        new MockEnvironment()
            .withProperty("sign-in.encryption-secret", secretOf((byte) 1))
            .withProperty("sign-in.owner-email", "owner@example.com")
            .withProperty("sign-in.google-client-id", "id")
            .withProperty("sign-in.google-client-secret", "secret")
            .withProperty("sign-in.public-address", "http://localhost:8080")
            .withProperty("database.host", "db.example.com");
    LiveSettings here =
        new LiveSettings(() -> SettingsConfiguration.fromProperties(file), false, cleaner, clock);

    assertThat(here.current().addressOf("/api/sign-in/return"))
        .isEqualTo("http://localhost:8080/api/sign-in/return");
    // An address that others could open is refused here.
    file.setProperty("sign-in.public-address", "http://192.168.0.5:8080");
    clock.moveAhead(Duration.ofMinutes(6));
    assertThatThrownBy(here::current).hasMessageContaining("public-address is not valid");
  }

  @Test
  void parameterStoreIsAskedForExactlyTheseSettingsDecrypted() throws Exception {
    String answer =
        """
        {"Parameters": [{"Name": "/disc-inventory/owner-email", "Value": "owner@example.com"}],
         "InvalidParameters": ["/disc-inventory/encryption-secret"]}
        """;
    try (StubWebServer aws = new StubWebServer(200, "application/x-amz-json-1.1", answer)) {
      Map<Setting, String> values = storeAt(aws).read();

      assertThat(values).containsExactly(Map.entry(Setting.OWNER_EMAIL, "owner@example.com"));
      assertThat(aws.bodies()).hasSize(1);
      assertThat(aws.bodies().getFirst()).contains("\"WithDecryption\":true");
      for (Setting setting : Setting.values()) {
        assertThat(aws.bodies().getFirst()).contains("\"/disc-inventory/" + setting.label() + "\"");
      }
    }
  }

  @Test
  void aRefusalByParameterStoreMeansTheSettingsAreUnavailable() throws Exception {
    String refusal =
        """
        {"__type": "AccessDeniedException",
         "message": "arn:aws:sts::123456789012:assumed-role/x is not authorized"}
        """;
    try (StubWebServer aws = new StubWebServer(400, "application/x-amz-json-1.1", refusal)) {
      assertThatThrownBy(() -> storeAt(aws).read())
          .isInstanceOf(SettingsUnavailableException.class)
          .hasMessageNotContaining("123456789012");
    }
  }

  private ParameterStore storeAt(StubWebServer aws) {
    return new ParameterStore(
        () ->
            SsmClient.builder()
                .region(Region.US_EAST_1)
                .endpointOverride(URI.create(aws.address()))
                .credentialsProvider(
                    StaticCredentialsProvider.create(
                        AwsBasicCredentials.create("EXAMPLEKEYID", "example-secret")))
                .build(),
        "/disc-inventory",
        cleaner);
  }

  private static String secretOf(byte value) {
    byte[] bytes = new byte[32];
    java.util.Arrays.fill(bytes, value);
    return Base64.getEncoder().encodeToString(bytes);
  }
}
