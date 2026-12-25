package discinventory;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/** The three ways of running the app. Every one of them needs a sign-in with Google. */
public enum AppProfile {
  /** On the owner's computer, with the real database. */
  AURORA,
  /** In a test, with a throwaway database. */
  LOCAL,
  /** Online, in AWS Lambda. */
  LIVE;

  /** The app does not start unless exactly one is chosen. */
  public static AppProfile of(Environment environment) {
    List<AppProfile> chosen =
        Stream.of(values())
            .filter(profile -> environment.acceptsProfiles(Profiles.of(profile.label())))
            .toList();
    if (chosen.size() != 1) {
      throw new IllegalStateException(
          "Choose exactly one profile: aurora, local or live. Set spring.profiles.active.");
    }
    return chosen.getFirst();
  }

  private String label() {
    return name().toLowerCase(Locale.ROOT);
  }
}
