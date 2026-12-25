package discinventory.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import discinventory.AppProfile;
import discinventory.testing.MovableClock;
import discinventory.testing.TestSettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.oauth2.client.registration.ClientRegistration.ProviderDetails;

/** Looks at the live settings without running the app with them. */
class LiveProfileTest {

  private static final GoogleAddresses NOT_REPLACED = new GoogleAddresses(null, null, null, null);

  private final MovableClock clock = new MovableClock();

  @ParameterizedTest
  @EnumSource(names = {"LIVE", "AURORA"})
  void onlyTheRealGoogleIsAccepted(AppProfile profile) {
    for (int replaced = 0; replaced < 4; replaced++) {
      String[] values = new String[4];
      values[replaced] = "https://evil.example";
      GoogleAddresses addresses = new GoogleAddresses(values[0], values[1], values[2], values[3]);

      assertThatThrownBy(() -> googleFor(profile, addresses))
          .isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("Only a test may replace Google's addresses");
    }

    GoogleSignIn google = googleFor(profile, NOT_REPLACED);
    ProviderDetails provider = google.registration().getProviderDetails();
    assertThat(google.addressAtGoogle(google.newAttempt("/"), false))
        .startsWith("https://accounts.google.com/o/oauth2/v2/auth?");
    assertThat(provider.getIssuerUri()).isEqualTo("https://accounts.google.com");
    assertThat(provider.getTokenUri()).matches("https://[a-z0-9]+\\.googleapis\\.com/.*");
    assertThat(provider.getJwkSetUri()).matches("https://[a-z0-9]+\\.googleapis\\.com/.*");
  }

  @Test
  void aHalfReplacedGoogleIsRefusedEvenInATest() {
    assertThatThrownBy(() ->
            googleFor(
                AppProfile.LOCAL, new GoogleAddresses(null, "http://a", "http://b", "http://c")))
        .hasMessageContaining("needs all four");
  }

  private GoogleSignIn googleFor(AppProfile profile, GoogleAddresses addresses) {
    MockEnvironment environment = new MockEnvironment();
    environment.setActiveProfiles(profile.name().toLowerCase(java.util.Locale.ROOT));
    boolean online = profile == AppProfile.LIVE;
    return new GoogleSignIn(new TestSettings(online, clock).live(), addresses, environment, clock);
  }

  @Test
  void theLiveSettingsUseTheLimitedAccountAndServeNoPages() throws Exception {
    Properties live = read("application-live.properties");

    assertThat(live)
        .containsEntry("database.user", "inventory_app")
        .containsEntry("web.frontend-folder", "")
        .containsEntry("spring.web.resources.add-mappings", "false")
        .containsEntry("spring.web.resources.static-locations", "");
    assertThat(live.keySet()).map(Object::toString).noneMatch(name -> name.contains("sign-in"));
  }

  @Test
  void noBuiltInSettingReplacesGoogleOrHoldsAPrivateValue() throws Exception {
    try (Stream<Path> files = Files.list(Path.of("src", "main", "resources"))) {
      for (Path file : files.toList()) {
        assertThat(read(file.getFileName().toString()).stringPropertyNames())
            .as(file.toString())
            .noneMatch(name ->
                Stream.of("stand-in", "sign-in", "password", "secret", "database.host")
                    .anyMatch(name::contains));
      }
    }
  }

  @Test
  void theStandInForGoogleIsNotPartOfTheApp() throws Exception {
    List<String> classes;
    try (Stream<Path> files = Files.walk(Path.of("target", "classes"))) {
      classes = files.map(Path::toString).toList();
    }

    assertThat(classes)
        .anyMatch(name -> name.endsWith("GoogleSignIn.class"))
        .noneMatch(name -> name.contains("StandIn") || name.contains("testing"));
  }

  private static Properties read(String name) throws IOException {
    Properties properties = new Properties();
    try (var file = Files.newInputStream(Path.of("src", "main", "resources", name))) {
      properties.load(file);
    }
    return properties;
  }
}
