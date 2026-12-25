package discinventory.discoverview;

import static org.assertj.core.api.Assertions.assertThat;

import discinventory.testing.AppTest;
import discinventory.testing.Browser;
import discinventory.testing.SampleDiscs;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

@AppTest
class DiscListPerformanceTest {

  private static final int DISCS = 500;
  private static final int REQUESTS = 100;

  @LocalServerPort private int port;

  @AfterEach
  void removeSamples() {
    SampleDiscs.removeAll();
  }

  @Test
  void nearlyEveryRequestWith500DiscsTakesUnderTwoSeconds() throws Exception {
    int maker = SampleDiscs.manufacturer("Example Discs");
    for (int mold = 0; mold < 10; mold++) {
      SampleDiscs.many(SampleDiscs.mold("Mold " + mold, maker), DISCS / 10);
    }

    Browser browser = Browser.signedIn(port);
    List<Duration> times = new ArrayList<>();
    for (int request = 0; request < REQUESTS; request++) {
      long started = System.nanoTime();
      String page = browser.get("/api/discs?page=" + request % 10).body();
      times.add(Duration.ofNanos(System.nanoTime() - started));
      assertThat(page).contains("\"total\":" + DISCS).contains("K-050");
    }

    Collections.sort(times);
    Duration slowestOf95Percent = times.get(REQUESTS * 95 / 100 - 1);
    assertThat(slowestOf95Percent).isLessThan(Duration.ofSeconds(2));
  }
}
