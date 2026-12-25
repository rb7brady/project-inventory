package discinventory.timing;

import java.time.Duration;

/**
 * The time one web request may take in all. It ends before Lambda and CloudFront give up, so the
 * owner gets the app's own message.
 */
public final class RequestDeadline {

  public static final Duration WHOLE_REQUEST = Duration.ofSeconds(27);

  private static final ThreadLocal<Long> ENDS_AT = new ThreadLocal<>();

  private RequestDeadline() {}

  public static void start() {
    start(WHOLE_REQUEST);
  }

  static void start(Duration time) {
    ENDS_AT.set(System.nanoTime() + time.toNanos());
  }

  public static void clear() {
    ENDS_AT.remove();
  }

  /**
   * The given limit, or less when the request has less time left than that.
   *
   * @param keptBack time to leave for what comes afterwards
   */
  public static Duration atMost(Duration limit, Duration keptBack) {
    Long endsAt = ENDS_AT.get();
    if (endsAt == null) {
      return limit;
    }
    Duration left = Duration.ofNanos(endsAt - System.nanoTime()).minus(keptBack);
    return left.compareTo(limit) < 0 ? left : limit;
  }
}
