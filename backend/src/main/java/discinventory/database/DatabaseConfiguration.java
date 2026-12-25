package discinventory.database;

import discinventory.AppProfile;
import discinventory.aws.AwsIdentity;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import software.amazon.awssdk.auth.credentials.AwsCredentials;

/** Chooses how to sign in to the database. */
@Configuration
class DatabaseConfiguration {

  /** The only account the app uses with the real database. Migration V6 makes it. */
  static final String APP_ACCOUNT = "inventory_app";

  // This computer, or a container's plain name. Aurora's address has dots, so it never matches.
  private static final Pattern THROWAWAY_ADDRESS =
      Pattern.compile("localhost|127\\.0\\.0\\.1|[A-Za-z0-9_-]+");

  private final AppProfile profile;

  DatabaseConfiguration(Environment environment) {
    profile = AppProfile.of(environment);
  }

  @Bean
  static LogCleaner logCleaner(DatabaseSettings settings) {
    return new LogCleaner(settings);
  }

  @Bean
  DatabaseConnector databaseConnector(
      DatabaseSettings settings, LogCleaner cleaner, DatabaseAddress address) {
    if (profile != AppProfile.LOCAL && !APP_ACCOUNT.equals(settings.user())) {
      throw new IllegalStateException("Set database.user to " + APP_ACCOUNT + ".");
    }
    return switch (profile) {
      case AURORA ->
          auroraConnector(
              settings, cleaner, () -> AwsIdentity.onThisComputer().resolveCredentials());
      case LOCAL -> localConnector(settings, cleaner);
      case LIVE ->
          liveConnector(
              settings, cleaner, () -> AwsIdentity.inLambda().resolveCredentials(), address);
    };
  }

  static DatabaseConnector auroraConnector(
      DatabaseSettings settings, LogCleaner cleaner, Supplier<AwsCredentials> signIn) {
    return new DatabaseConnector(
        new TokenSource(settings, signIn, cleaner), PostgresOpener.verified(settings), cleaner);
  }

  /** The same as on the owner's computer, but the address is asked for at each connection. */
  static DatabaseConnector liveConnector(
      DatabaseSettings settings,
      LogCleaner cleaner,
      Supplier<AwsCredentials> signIn,
      DatabaseAddress address) {
    return new DatabaseConnector(
        limit -> new TokenSource(settings.at(address.databaseHost()), signIn, cleaner).next(limit),
        (password, limit) ->
            PostgresOpener.verified(settings.at(address.databaseHost())).open(password, limit),
        cleaner);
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
