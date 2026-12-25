package discinventory.settings;

import discinventory.database.DatabaseAddress;
import discinventory.database.LogCleaner;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Holds the secrets and private settings for a few minutes at a time, so that a replaced secret
 * works soon, on every version of the app.
 */
public final class LiveSettings implements DatabaseAddress {

  static final Duration FRESH = Duration.ofMinutes(5);
  static final Duration LONGEST_KEPT = Duration.ofMinutes(10);
  private static final Duration BETWEEN_TRIES = Duration.ofSeconds(30);

  private static final Logger log = LoggerFactory.getLogger(LiveSettings.class);

  private final SettingsSource source;
  private final boolean online;
  private final LogCleaner cleaner;
  private final Clock clock;

  private boolean mayRead;
  private PrivateSettings held;
  private Instant readAt;
  private Instant nextTry;

  /**
   * @param online whether this is the app on the internet. There, nothing is read until {@link
   *     #startReading} is called, because a copy of the app is saved first and used many times
   */
  LiveSettings(SettingsSource source, boolean online, LogCleaner cleaner, Clock clock) {
    this.source = source;
    this.online = online;
    this.cleaner = cleaner;
    this.clock = clock;
    this.mayRead = !online;
  }

  /** Called once a saved copy has started. Forgets anything it held. */
  public synchronized void startReading() {
    held = null;
    mayRead = true;
  }

  /** Whether any secret is in memory now. */
  public synchronized boolean areHeld() {
    return held != null;
  }

  /**
   * The settings, read again when they are over 5 minutes old.
   *
   * @throws SettingsUnavailableException if there are none to go by, so nobody may get in
   */
  public synchronized PrivateSettings current() {
    if (!mayRead) {
      throw new SettingsUnavailableException(
          "The settings are not read before the saved copy of the app has started.");
    }
    Instant now = clock.instant();
    if (held != null && now.isBefore(nextTry)) {
      return held;
    }
    Map<Setting, String> values;
    try {
      values = source.read();
    } catch (SettingsUnavailableException e) {
      return lastValues(now, e);
    }
    hideInLogs(values);
    // What was read replaces what was held, even when it is wrong: a removed owner is out at once.
    held = null;
    try {
      held = PrivateSettings.from(values, online);
    } catch (SettingsUnavailableException e) {
      log.error(e.getMessage());
      throw e;
    }
    readAt = now;
    nextTry = now.plus(FRESH);
    return held;
  }

  @Override
  public String databaseHost() {
    return current().databaseHost();
  }

  private PrivateSettings lastValues(Instant now, SettingsUnavailableException failure) {
    if (held == null || !now.isBefore(readAt.plus(LONGEST_KEPT))) {
      held = null;
      log.error("The settings could not be read, so nobody can get in: {}", failure.getMessage());
      throw failure;
    }
    log.warn(
        "The settings could not be read again. The last ones are kept until {}: {}",
        readAt.plus(LONGEST_KEPT),
        failure.getMessage());
    Instant end = readAt.plus(LONGEST_KEPT);
    Instant later = now.plus(BETWEEN_TRIES);
    nextTry = later.isBefore(end) ? later : end;
    return held;
  }

  private void hideInLogs(Map<Setting, String> values) {
    values.forEach((setting, value) -> cleaner.hide(value.strip(), "[" + setting.label() + "]"));
  }
}
