package discinventory.testing;

import discinventory.settings.LiveSettings;
import discinventory.settings.Setting;
import discinventory.settings.SettingsForTests;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.EnumMap;
import java.util.Map;

/** Made-up settings, with a new secret each time, that a test can change. */
public final class TestSettings {

  public static final String OWNER = "owner@example.com";
  public static final String CLIENT_ID = "made-up-client-id";

  private final Map<Setting, String> values = new EnumMap<>(Setting.class);
  private final LiveSettings live;

  public TestSettings(boolean online, Clock clock) {
    values.put(Setting.OWNER_EMAIL, OWNER);
    values.put(Setting.GOOGLE_CLIENT_ID, CLIENT_ID);
    values.put(Setting.GOOGLE_CLIENT_SECRET, newSecret());
    values.put(
        Setting.PUBLIC_ADDRESS, online ? "https://app.example.com" : "http://localhost:8080");
    values.put(Setting.DATABASE_HOST, "db.example.com");
    replaceSecret();
    live = SettingsForTests.from(() -> new EnumMap<>(values), online, clock);
    live.startReading();
  }

  public LiveSettings live() {
    return live;
  }

  public void replaceSecret() {
    values.put(Setting.ENCRYPTION_SECRET, newSecret());
  }

  public void change(Setting setting, String value) {
    values.put(setting, value);
  }

  public static String newSecret() {
    byte[] bytes = new byte[32];
    new SecureRandom().nextBytes(bytes);
    return Base64.getEncoder().encodeToString(bytes);
  }
}
