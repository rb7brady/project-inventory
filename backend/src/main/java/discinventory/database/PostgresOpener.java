package discinventory.database;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Locale;
import java.util.Properties;
import org.postgresql.Driver;
import org.postgresql.PGProperty;

/** Opens a PostgreSQL connection that can only read, with a time limit on everything it does. */
final class PostgresOpener implements ConnectionOpener {

  static final String APPLICATION_NAME = "disc-inventory";
  private static final int SECONDS_TO_REACH = 5;
  private static final int MILLIS_PER_READ = 1500;
  private static final int MILLIS_OF_SILENCE = 3000;

  private final DatabaseSettings settings;
  private final boolean encrypted;
  private final String url;

  private PostgresOpener(DatabaseSettings settings, boolean encrypted) {
    this.settings = settings;
    this.encrypted = encrypted;
    this.url =
        "jdbc:postgresql://%s:%d/%s"
            .formatted(
                DatabaseSettings.required(settings.host(), "database.host"),
                settings.port(),
                URLEncoder.encode(
                    DatabaseSettings.required(settings.name(), "database.name"),
                    StandardCharsets.UTF_8));
    DatabaseSettings.required(settings.user(), "database.user");
  }

  /** Encrypted, with the server's certificate and name checked against Java's trusted list. */
  static PostgresOpener verified(DatabaseSettings settings) {
    return new PostgresOpener(settings, true);
  }

  /** For a throwaway test database only. */
  static PostgresOpener unencrypted(DatabaseSettings settings) {
    return new PostgresOpener(settings, false);
  }

  @Override
  public Connection open(String password, Duration limit) throws SQLException {
    Connection connection = new Driver().connect(url, properties(password, limit));
    try {
      connection.setNetworkTimeout(Runnable::run, MILLIS_OF_SILENCE);
      return connection;
    } catch (SQLException e) {
      connection.close();
      throw e;
    }
  }

  Properties properties(String password, Duration limit) {
    long millis = Math.max(1, limit.toMillis());
    Properties properties = new Properties();
    PGProperty.USER.set(properties, settings.user());
    PGProperty.PASSWORD.set(properties, password);
    PGProperty.APPLICATION_NAME.set(properties, APPLICATION_NAME);

    if (encrypted) {
      PGProperty.SSL_MODE.set(properties, "verify-full");
      // Without this the driver looks for its own certificate file instead of Java's list.
      PGProperty.SSL_FACTORY.set(properties, "org.postgresql.ssl.DefaultJavaSSLFactory");
    } else {
      PGProperty.SSL_MODE.set(properties, "disable");
    }

    // Set by the server when the session starts, so they cover every statement. The driver's own
    // read-only mode leaves out statements outside a transaction.
    PGProperty.OPTIONS.set(
        properties, "-c default_transaction_read_only=on -c statement_timeout=" + MILLIS_PER_READ);

    PGProperty.LOGIN_TIMEOUT.set(properties, String.format(Locale.ROOT, "%.3f", millis / 1000.0));
    PGProperty.CONNECT_TIMEOUT.set(properties, SECONDS_TO_REACH);
    // A waking Aurora may accept a connection and then stay silent, so silence is allowed for as
    // long as this try may take. The limits also make the driver drop a try that was given up.
    PGProperty.SSL_RESPONSE_TIMEOUT.set(properties, (int) millis);
    PGProperty.SOCKET_TIMEOUT.set(properties, (int) Math.ceilDiv(millis, 1000L));
    return properties;
  }
}
