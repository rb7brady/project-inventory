package discinventory.database;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Where the database is and who signs in.
 *
 * @param region used only with Aurora, to make the sign-in token
 * @param password used only with a throwaway test database
 */
@ConfigurationProperties("database")
public record DatabaseSettings(
    String host,
    @DefaultValue("5432") int port,
    String name,
    String user,
    String region,
    String password) {

  static String required(String value, String setting) {
    if (value == null || value.isBlank()) {
      throw new IllegalStateException("The setting " + setting + " is missing.");
    }
    return value;
  }

  /** The same, for an address that is known only now. */
  DatabaseSettings at(String knownHost) {
    return new DatabaseSettings(knownHost, port, name, user, region, password);
  }

  /** Leaves everything out, so that printing the settings never gives away the account. */
  @Override
  public String toString() {
    return "DatabaseSettings[hidden]";
  }
}
