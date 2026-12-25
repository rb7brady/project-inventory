package discinventory.timing;

import java.time.Duration;

/** Lets tests in other packages give a request less time. */
public final class RequestDeadlineForTests {

  private RequestDeadlineForTests() {}

  public static void startWith(Duration time) {
    RequestDeadline.start(time);
  }
}
