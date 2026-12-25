package discinventory.database;

import java.security.GeneralSecurityException;
import java.sql.SQLException;
import java.util.Set;
import javax.net.ssl.SSLPeerUnverifiedException;
import org.postgresql.util.PSQLException;

/** Tells kinds of database failure apart, by PostgreSQL's five-character codes. */
public final class DatabaseFailures {

  private static final String CONNECTION_FAILURE = "08006";

  private static final Set<String> CONNECTION_LOST =
      Set.of(
          "08000", // connection problem
          "08001", // cannot connect
          "08003", // connection does not exist
          CONNECTION_FAILURE,
          "57P01", // the server is shutting down
          "57P02"); // the server crashed

  private static final Set<String> NOT_READY =
      Set.of(
          "57P03", // starting up
          "53300"); // too many connections

  private static final String STOPPED_BY_TIME_LIMIT = "57014";

  private DatabaseFailures() {}

  /** Whether trying to connect again could help. */
  static boolean isPassing(SQLException failure) {
    String code = failure.getSQLState();
    return code != null
        && (CONNECTION_LOST.contains(code) || NOT_READY.contains(code))
        && !isUntrustedServer(failure);
  }

  /** Whether the database could not be reached, was lost, or took too long. */
  public static boolean isUnavailable(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql
          && sql.getSQLState() != null
          && (CONNECTION_LOST.contains(sql.getSQLState())
              || NOT_READY.contains(sql.getSQLState())
              || STOPPED_BY_TIME_LIMIT.equals(sql.getSQLState()))) {
        return true;
      }
    }
    return false;
  }

  /** The driver reports a bad certificate with the same code as a dropped connection. */
  private static boolean isUntrustedServer(SQLException failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof GeneralSecurityException
          || cause instanceof SSLPeerUnverifiedException) {
        return true;
      }
    }
    // A wrong name on a good certificate has no cause, and does not come from the server.
    return CONNECTION_FAILURE.equals(failure.getSQLState())
        && failure.getCause() == null
        && failure instanceof PSQLException driver
        && driver.getServerErrorMessage() == null;
  }
}
