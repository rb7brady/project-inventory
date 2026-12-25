package discinventory.access;

import java.time.Duration;
import java.time.Instant;

/** Proof that someone signed in, kept only in a cookie on their device. */
record SignIn(String email, String name, Instant startedAt, Instant lastUsedAt) {

  static final Duration LASTS_UNUSED = Duration.ofDays(30);
  static final Duration LASTS_AT_MOST = Duration.ofDays(180);
  private static final Duration RENEWED_AFTER = Duration.ofDays(1);

  boolean hasEnded(Instant now) {
    return timeLeft(now).isNegative() || timeLeft(now).isZero();
  }

  boolean isDueForRenewal(Instant now) {
    return now.isAfter(lastUsedAt.plus(RENEWED_AFTER));
  }

  SignIn renewed(Instant now) {
    return new SignIn(email, name, startedAt, now);
  }

  /** However often it is used, it never lasts past its longest life. */
  Duration timeLeft(Instant now) {
    Instant unusedEnd = lastUsedAt.plus(LASTS_UNUSED);
    Instant longestEnd = startedAt.plus(LASTS_AT_MOST);
    return Duration.between(now, unusedEnd.isBefore(longestEnd) ? unusedEnd : longestEnd);
  }

  /** Leaves everything out, so that it never ends up in the log. */
  @Override
  public String toString() {
    return "SignIn[hidden]";
  }
}
