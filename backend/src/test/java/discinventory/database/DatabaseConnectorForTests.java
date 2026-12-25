package discinventory.database;

import discinventory.testing.TestDatabase;

/** Lets tests in other packages connect to the throwaway database as the app does. */
public final class DatabaseConnectorForTests {

  private DatabaseConnectorForTests() {}

  public static DatabaseConnector to(int port, String user, String password) {
    DatabaseSettings settings =
        new DatabaseSettings(TestDatabase.host(), port, TestDatabase.name(), user, null, password);
    return DatabaseConfiguration.localConnector(settings, new LogCleaner(settings));
  }
}
