package discinventory.access;

import java.time.Duration;
import java.time.Instant;

/** Ties Google's answer to the browser that asked for it. */
record SignInAttempt(
    String state, String nonce, String codeVerifier, String returnTo, Instant startedAt) {

  static final Duration LASTS = Duration.ofMinutes(10);

  boolean hasEnded(Instant now) {
    return !now.isBefore(startedAt.plus(LASTS));
  }

  /** Leaves everything out, so that it never ends up in the log. */
  @Override
  public String toString() {
    return "SignInAttempt[hidden]";
  }
}
