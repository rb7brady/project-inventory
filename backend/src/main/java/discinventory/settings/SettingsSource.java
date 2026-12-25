package discinventory.settings;

import java.util.Map;

/** Where the secrets and private settings are kept. */
@FunctionalInterface
public interface SettingsSource {

  /**
   * Reads them all. One that does not exist is left out.
   *
   * @throws SettingsUnavailableException if they cannot be read now
   */
  Map<Setting, String> read();
}
