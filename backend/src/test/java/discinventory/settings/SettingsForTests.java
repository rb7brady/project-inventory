package discinventory.settings;

import discinventory.database.DatabaseSettings;
import discinventory.database.LogCleaner;
import java.time.Clock;

/** Lets tests in other packages make settings of their own. */
public final class SettingsForTests {

  private SettingsForTests() {}

  public static LiveSettings from(SettingsSource source, boolean online, Clock clock) {
    LogCleaner cleaner =
        new LogCleaner(new DatabaseSettings(null, 5432, "example", "example_user", null, null));
    return new LiveSettings(source, online, cleaner, clock);
  }
}
