package discinventory.settings;

/** The settings are missing, wrong or out of reach. The message never holds a value. */
public class SettingsUnavailableException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public SettingsUnavailableException(String safeMessage) {
    super(safeMessage);
  }
}
