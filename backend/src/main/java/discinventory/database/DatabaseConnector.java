package discinventory.database;

import discinventory.timing.RequestDeadline;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.datasource.AbstractDataSource;

/**
 * Opens a connection when one is asked for and really closes it afterwards. Nothing is kept for
 * reuse, because Aurora only pauses, and stops costing money, when no connection is open.
 */
public final class DatabaseConnector extends AbstractDataSource {

  static final int MOST_OPEN = 2;
  static final Duration TIME_TO_CONNECT = Duration.ofSeconds(22);
  // Left over from the request's own limit for what is read once connected.
  static final Duration TIME_TO_READ = Duration.ofMillis(3500);
  private static final List<Duration> PAUSES =
      List.of(Duration.ofMillis(500), Duration.ofSeconds(1), Duration.ofSeconds(2));

  private static final Logger log = LoggerFactory.getLogger(DatabaseConnector.class);

  private final PasswordSource passwords;
  private final ConnectionOpener opener;
  private final LogCleaner cleaner;
  private final Duration limit;
  private final Stopwatch stopwatch;
  private final Semaphore free = new Semaphore(MOST_OPEN, true);

  DatabaseConnector(PasswordSource passwords, ConnectionOpener opener, LogCleaner cleaner) {
    this(passwords, opener, cleaner, TIME_TO_CONNECT, Stopwatch.REAL);
  }

  DatabaseConnector(
      PasswordSource passwords,
      ConnectionOpener opener,
      LogCleaner cleaner,
      Duration limit,
      Stopwatch stopwatch) {
    this.passwords = passwords;
    this.opener = opener;
    this.cleaner = cleaner;
    this.limit = limit;
    this.stopwatch = stopwatch;
  }

  @Override
  public Connection getConnection() throws SQLException {
    long started = stopwatch.nanos();
    Duration allowed = RequestDeadline.atMost(limit, TIME_TO_READ);
    if (allowed.toMillis() <= 0) {
      throw new DatabaseUnavailableException("The request has no time left for the database.");
    }
    try {
      if (!free.tryAcquire(allowed.toMillis(), TimeUnit.MILLISECONDS)) {
        throw new DatabaseUnavailableException(
            "All "
                + MOST_OPEN
                + " database connections stayed in use for "
                + allowed.toMillis()
                + " ms.");
      }
    } catch (InterruptedException e) {
      throw interrupted();
    }
    boolean opened = false;
    try {
      Connection connection = closingForReal(open(started, allowed));
      opened = true;
      return connection;
    } catch (InterruptedException e) {
      throw interrupted();
    } finally {
      if (!opened) {
        free.release();
      }
    }
  }

  @Override
  public Connection getConnection(String username, String password) throws SQLException {
    throw new SQLFeatureNotSupportedException("The account comes from the settings.");
  }

  /** Whether a connection is open, or being opened, now. */
  public boolean isAnyOpen() {
    return free.availablePermits() < MOST_OPEN;
  }

  private Connection open(long started, Duration allowed)
      throws SQLException, InterruptedException {
    for (int tries = 1; ; tries++) {
      try {
        String password = passwords.next(timeLeft(started, allowed));
        Connection connection = opener.open(password, timeLeft(started, allowed));
        log.info(
            "Database connection opened in {} ms after {} {}",
            timeSince(started).toMillis(),
            tries,
            tries == 1 ? "try" : "tries");
        return connection;
      } catch (DatabaseUnavailableException e) {
        throw e;
      } catch (SQLException e) {
        String reason = cleaner.summary(e);
        if (!DatabaseFailures.isPassing(e)) {
          throw new DatabaseUnavailableException("The database refused the connection: " + reason);
        }
        Duration pause = PAUSES.get(Math.min(tries, PAUSES.size()) - 1);
        if (timeLeft(started, allowed).compareTo(pause) <= 0) {
          throw new DatabaseUnavailableException(
              "The database could not be reached in %d ms and %d tries: %s"
                  .formatted(timeSince(started).toMillis(), tries, reason));
        }
        log.info("Database not ready, trying again in {} ms: {}", pause.toMillis(), reason);
        stopwatch.pause(pause);
      }
    }
  }

  private Duration timeSince(long started) {
    return Duration.ofNanos(stopwatch.nanos() - started);
  }

  private Duration timeLeft(long started, Duration allowed) throws DatabaseUnavailableException {
    Duration left = allowed.minus(timeSince(started));
    if (left.toMillis() <= 0) {
      throw new DatabaseUnavailableException(
          "The database could not be reached in " + allowed.toMillis() + " ms.");
    }
    return left;
  }

  private static DatabaseUnavailableException interrupted() {
    Thread.currentThread().interrupt();
    return new DatabaseUnavailableException("Stopped while waiting for the database.");
  }

  /** Lets the next request have its turn once this connection has closed. */
  private Connection closingForReal(Connection connection) {
    AtomicBoolean closed = new AtomicBoolean();
    return (Connection)
        Proxy.newProxyInstance(
            DatabaseConnector.class.getClassLoader(),
            new Class<?>[] {Connection.class},
            (proxy, method, arguments) -> {
              if (method.getName().equals("close")) {
                if (closed.compareAndSet(false, true)) {
                  close(connection);
                }
                return null;
              }
              try {
                return method.invoke(connection, arguments);
              } catch (InvocationTargetException e) {
                throw e.getCause();
              }
            });
  }

  private void close(Connection connection) throws SQLException {
    try {
      connection.close();
      log.info("Database connection closed");
    } finally {
      free.release();
    }
  }
}
