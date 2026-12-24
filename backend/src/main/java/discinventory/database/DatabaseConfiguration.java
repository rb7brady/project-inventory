package discinventory.database;

import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import software.amazon.awssdk.auth.credentials.AwsCredentials;

/** Chooses how to sign in. The app does not start unless exactly one way is chosen. */
@Configuration
class DatabaseConfiguration {

  static final String AURORA = "aurora";
  static final String LOCAL = "local";

  // This computer, or a container's plain name. Aurora's address has dots, so it never matches.
  private static final Pattern THROWAWAY_ADDRESS =
      Pattern.compile("localhost|127\\.0\\.0\\.1|[A-Za-z0-9_-]+");

  private final boolean aurora;

  DatabaseConfiguration(Environment environment) {
    aurora = environment.acceptsProfiles(Profiles.of(AURORA));
    boolean local = environment.acceptsProfiles(Profiles.of(LOCAL));
    if (aurora == local) {
      throw new IllegalStateException(
          "Choose exactly one profile, aurora or local. Set spring.profiles.active.");
    }
  }

  @Bean
  LogCleaner logCleaner(DatabaseSettings settings) {
    return new LogCleaner(settings);
  }

  @Bean
  DatabaseConnector databaseConnector(DatabaseSettings settings, LogCleaner cleaner) {
    return aurora
        ? auroraConnector(settings, cleaner, TokenSource::signInOnThisComputer)
        : localConnector(settings, cleaner);
  }

  static DatabaseConnector auroraConnector(
      DatabaseSettings settings, LogCleaner cleaner, Supplier<AwsCredentials> signIn) {
    return new DatabaseConnector(
        new TokenSource(settings, signIn, cleaner), PostgresOpener.verified(settings), cleaner);
  }

  static DatabaseConnector localConnector(DatabaseSettings settings, LogCleaner cleaner) {
    String host = DatabaseSettings.required(settings.host(), "database.host");
    if (!THROWAWAY_ADDRESS.matcher(host).matches()) {
      throw new IllegalStateException(
          "The local profile only accepts a throwaway database: localhost, 127.0.0.1 or a name"
              + " without dots.");
    }
    String password = DatabaseSettings.required(settings.password(), "database.password");
    return new DatabaseConnector(limit -> password, PostgresOpener.unencrypted(settings), cleaner);
  }
}
