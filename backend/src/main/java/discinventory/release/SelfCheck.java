package discinventory.release;

import discinventory.AppProfile;
import discinventory.database.DatabaseConnector;
import discinventory.database.LogCleaner;
import discinventory.settings.LiveSettings;
import discinventory.settings.SettingsUnavailableException;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Finds out whether a new version could really work, before anyone uses it. */
@Component
class SelfCheck {

  private static final String APP_ACCOUNT = "inventory_app";

  private final Environment environment;
  private final LiveSettings settings;
  private final DatabaseConnector database;
  private final LogCleaner cleaner;

  SelfCheck(
      Environment environment,
      LiveSettings settings,
      DatabaseConnector database,
      LogCleaner cleaner) {
    this.environment = environment;
    this.settings = settings;
    this.database = database;
    this.cleaner = cleaner;
  }

  /** What is wrong, without naming any private value, or nothing if all is well. */
  Optional<String> problem() {
    if (AppProfile.of(environment) != AppProfile.LIVE) {
      return Optional.of("The app is not running with its live settings.");
    }
    try {
      if (!settings.current().publicAddress().startsWith("https://")) {
        return Optional.of("The public address is not a secure one.");
      }
      return databaseProblem();
    } catch (SettingsUnavailableException e) {
      return Optional.of(e.getMessage());
    }
  }

  private Optional<String> databaseProblem() {
    try (Connection connection = database.getConnection();
        Statement sql = connection.createStatement()) {
      try (ResultSet account = sql.executeQuery("select current_user")) {
        account.next();
        if (!APP_ACCOUNT.equals(account.getString(1))) {
          return Optional.of("The app signs in to the database with the wrong account.");
        }
      }
      sql.executeQuery("select id from disc limit 1").close();
      return Optional.empty();
    } catch (SQLException e) {
      return Optional.of("The database did not work: " + cleaner.summary(e));
    }
  }
}
