package discinventory.database;

import java.sql.SQLException;

/**
 * No connection could be opened. The message is safe to log. The original failure is described in
 * it and not attached, because its own message can name the account or the address.
 */
public class DatabaseUnavailableException extends SQLException {

  private static final long serialVersionUID = 1L;

  // The standard code for "unable to connect".
  private static final String UNABLE_TO_CONNECT = "08001";

  public DatabaseUnavailableException(String safeMessage) {
    super(safeMessage, UNABLE_TO_CONNECT);
  }
}
