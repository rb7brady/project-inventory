package discinventory.settings;

import discinventory.AppProfile;
import discinventory.aws.AwsIdentity;
import discinventory.database.LogCleaner;
import java.time.Clock;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.ssm.SsmClient;

/** Online the settings come from Parameter Store, and elsewhere from the app's own properties. */
@Configuration
class SettingsConfiguration {

  static final Duration TIME_TO_READ = Duration.ofSeconds(3);

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  LiveSettings liveSettings(Environment environment, LogCleaner cleaner, Clock clock) {
    boolean online = AppProfile.of(environment) == AppProfile.LIVE;
    SettingsSource source =
        online ? parameterStore(environment, cleaner) : () -> fromProperties(environment);
    return new LiveSettings(source, online, cleaner, clock);
  }

  private static SettingsSource parameterStore(Environment environment, LogCleaner cleaner) {
    Region region = Region.of(environment.getRequiredProperty("settings.region"));
    String folder = environment.getRequiredProperty("settings.folder");
    return new ParameterStore(() -> clientFor(region, AwsIdentity.inLambda()), folder, cleaner);
  }

  static SsmClient clientFor(Region region, AwsCredentialsProvider identity) {
    return SsmClient.builder()
        .region(region)
        .credentialsProvider(identity)
        .httpClientBuilder(
            UrlConnectionHttpClient.builder()
                .connectionTimeout(TIME_TO_READ)
                .socketTimeout(TIME_TO_READ))
        .overrideConfiguration(options -> options.apiCallTimeout(TIME_TO_READ))
        .build();
  }

  static Map<Setting, String> fromProperties(Environment environment) {
    Map<Setting, String> values = new EnumMap<>(Setting.class);
    for (Setting setting : Setting.values()) {
      String property =
          setting == Setting.DATABASE_HOST ? "database.host" : "sign-in." + setting.label();
      String value = environment.getProperty(property);
      if (value != null) {
        values.put(setting, value);
      }
    }
    return values;
  }
}
