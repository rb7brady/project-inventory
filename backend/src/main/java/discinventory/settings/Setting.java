package discinventory.settings;

/** The secrets and private settings. Without all of them nobody gets in. */
public enum Setting {
  ENCRYPTION_SECRET("encryption-secret"),
  OWNER_EMAIL("owner-email"),
  GOOGLE_CLIENT_ID("google-client-id"),
  GOOGLE_CLIENT_SECRET("google-client-secret"),
  PUBLIC_ADDRESS("public-address"),
  DATABASE_HOST("database-host");

  private final String label;

  Setting(String label) {
    this.label = label;
  }

  /** Its name in Parameter Store and in messages. */
  public String label() {
    return label;
  }
}
