package discinventory.access;

import java.time.Duration;
import java.time.Instant;

/** The account that was turned away, to show once on the no access page. It lets nobody in. */
record RefusedAccount(String email, Instant refusedAt) {

  static final Duration LASTS = Duration.ofMinutes(5);

  boolean hasEnded(Instant now) {
    return !now.isBefore(refusedAt.plus(LASTS));
  }

  /** Leaves everything out, so that it never ends up in the log. */
  @Override
  public String toString() {
    return "RefusedAccount[hidden]";
  }
}
