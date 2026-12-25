package discinventory.settings;

import java.net.URI;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * The secrets and private settings, checked.
 *
 * @param key locks the sign-in cookies
 * @param ownerEmail the only account that may use the app
 * @param publicAddress where the app is opened, without a slash at the end
 */
public record PrivateSettings(
    SecretKey key,
    String ownerEmail,
    String googleClientId,
    String googleClientSecret,
    String publicAddress,
    String databaseHost) {

  private static final int KEY_BYTES = 32;
  private static final Pattern EMAIL = Pattern.compile("[^\\s@]+@[^\\s@]+");
  private static final Pattern HOST = Pattern.compile("[A-Za-z0-9._-]+");
  private static final Pattern THIS_COMPUTER = Pattern.compile("http://localhost(:\\d{1,5})?");
  // A real name on the internet: it has dots and does not end in a number.
  private static final Pattern ONLINE = Pattern.compile("https://([a-z0-9-]+\\.)+[a-z]{2,}");

  /**
   * Checks everything, and names all that is wrong at once.
   *
   * @param online whether the app is on the internet, where its address must be a secure one
   */
  static PrivateSettings from(Map<Setting, String> values, boolean online) {
    List<String> problems = new ArrayList<>();
    for (Setting setting : Setting.values()) {
      String value = values.get(setting);
      if (value == null || value.isBlank()) {
        problems.add(setting.label() + " is missing");
      } else if (!isValid(setting, value.strip(), online)) {
        problems.add(setting.label() + " is not valid");
      }
    }
    if (!problems.isEmpty()) {
      throw new SettingsUnavailableException(
          "Nobody can sign in, because of these settings: " + String.join(", ", problems) + ".");
    }
    return new PrivateSettings(
        new SecretKeySpec(keyBytes(values.get(Setting.ENCRYPTION_SECRET).strip()), "AES"),
        values.get(Setting.OWNER_EMAIL).strip(),
        values.get(Setting.GOOGLE_CLIENT_ID).strip(),
        values.get(Setting.GOOGLE_CLIENT_SECRET).strip(),
        values.get(Setting.PUBLIC_ADDRESS).strip(),
        values.get(Setting.DATABASE_HOST).strip());
  }

  private static boolean isValid(Setting setting, String value, boolean online) {
    return switch (setting) {
      case ENCRYPTION_SECRET -> keyBytes(value).length == KEY_BYTES;
      case OWNER_EMAIL -> EMAIL.matcher(value).matches();
      case GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET -> true;
      case PUBLIC_ADDRESS -> (online ? ONLINE : THIS_COMPUTER).matcher(value).matches();
      case DATABASE_HOST -> HOST.matcher(value).matches();
    };
  }

  private static byte[] keyBytes(String text) {
    try {
      return Base64.getDecoder().decode(text);
    } catch (IllegalArgumentException e) {
      return new byte[0];
    }
  }

  public boolean isOwner(String email) {
    return ownerEmail.equalsIgnoreCase(email);
  }

  /** A full address in this app, for Google to send the browser back to. */
  public String addressOf(String path) {
    return URI.create(publicAddress).resolve(path).toString();
  }

  /** Leaves everything out, so that printing the settings never gives them away. */
  @Override
  public String toString() {
    return "PrivateSettings[hidden]";
  }
}
