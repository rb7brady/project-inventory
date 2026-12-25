package discinventory.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.skyscreamer.jsonassert.JSONAssert.assertEquals;

import discinventory.testing.AppTest;
import discinventory.testing.Browser;
import discinventory.testing.TestDatabase;
import discinventory.testing.WatchedReads;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

@AppTest
@ExtendWith(OutputCaptureExtension.class)
class ErrorAnswersTest {

  private static final String UNAVAILABLE =
      """
      {
        "status": 503,
        "code": "database_unavailable",
        "title": "Your discs can't be reached right now. Try again in a moment."
      }
      """;

  @LocalServerPort private int port;
  private Browser browser;

  @BeforeEach
  void openBrowser() throws Exception {
    browser = Browser.signedIn(port);
    WatchedReads.restart();
  }

  @AfterEach
  void stopWatching() {
    WatchedReads.restart();
  }

  @Test
  void anUnknownAddressIsNotFound(CapturedOutput log) throws Exception {
    HttpResponse<String> answer = browser.get("/api/nothing-here");

    assertThat(answer.statusCode()).isEqualTo(404);
    assertThat(answer.headers().firstValue("Content-Type")).hasValue("application/problem+json");
    assertEquals(
        """
        {"status": 404, "code": "not_found", "title": "There is nothing at this address."}
        """,
        answer.body(),
        true);
    logged(log, answer, "GET /api/nothing-here failed: 404 not_found: NoResourceFoundException");
  }

  @Test
  void anUnexpectedFailureKeepsItsDetailsInTheLogWithoutTheAccount(CapturedOutput log)
      throws Exception {
    WatchedReads.beforeTheSecond(() -> {
      throw new IllegalStateException("broken for " + TestDatabase.appUser() + " in the test");
    });

    HttpResponse<String> answer = browser.get("/api/discs");

    assertThat(answer.statusCode()).isEqualTo(500);
    assertEquals(
        """
        {
          "status": 500,
          "code": "unexpected_error",
          "title": "Something went wrong. Try again."
        }
        """,
        answer.body(),
        true);
    logged(log, answer, "GET /api/discs failed: 500 unexpected_error");
    assertThat(log.toString())
        .contains("broken for [account] in the test", "at discinventory.discoverview")
        .doesNotContain(TestDatabase.appUser(), TestDatabase.appPassword());
  }

  @Test
  void aReadThatTakesTooLongMeansTheDatabaseIsUnavailable(CapturedOutput log) throws Exception {
    try (Connection other = TestDatabase.ordinaryConnection()) {
      other.setAutoCommit(false);
      other.createStatement().execute("lock table disc in access exclusive mode");

      HttpResponse<String> answer = browser.get("/api/discs");

      assertThat(answer.statusCode()).isEqualTo(503);
      assertEquals(UNAVAILABLE, answer.body(), true);
      logged(log, answer, "GET /api/discs failed: 503 database_unavailable: ");
      assertThat(log.toString()).contains("[57014]");
      other.rollback();
    }
  }

  @Test
  void repeatedReadsThatTakeTooLongGiveTheirPlacesBack() throws Exception {
    try (Connection other = TestDatabase.ordinaryConnection()) {
      other.setAutoCommit(false);
      other.createStatement().execute("lock table disc in access exclusive mode");
      // One more than there are places, so a place that was kept would show.
      for (int failure = 1; failure <= 3; failure++) {
        assertThat(browser.get("/api/discs").statusCode()).isEqualTo(503);
      }
      other.rollback();
    }

    everyPlaceIsFree();
  }

  @Test
  void repeatedLostConnectionsGiveTheirPlacesBack() throws Exception {
    for (int failure = 1; failure <= 3; failure++) {
      WatchedReads.restart();
      WatchedReads.beforeTheSecond(ErrorAnswersTest::endTheAppsConnections);
      assertThat(browser.get("/api/discs").statusCode()).isEqualTo(503);
    }
    WatchedReads.restart();

    everyPlaceIsFree();
  }

  private void everyPlaceIsFree() throws Exception {
    assertThat(browser.get("/api/discs").statusCode()).isEqualTo(200);
    await()
        .atMost(Duration.ofSeconds(5))
        .untilAsserted(() ->
            assertThat(
                    TestDatabase.sql()
                        .queryForObject(
                            "select count(*) from pg_stat_activity"
                                + " where application_name = 'disc-inventory'",
                            Integer.class))
                .isZero());
  }

  private static void endTheAppsConnections() {
    TestDatabase.sql()
        .queryForList(
            "select pg_terminate_backend(pid) from pg_stat_activity"
                + " where application_name = 'disc-inventory'");
  }

  @Test
  void aConnectionLostDuringAReadMeansTheDatabaseIsUnavailable(CapturedOutput log)
      throws Exception {
    WatchedReads.beforeTheSecond(ErrorAnswersTest::endTheAppsConnections);

    HttpResponse<String> answer = browser.get("/api/discs");

    assertThat(answer.statusCode()).isEqualTo(503);
    assertEquals(UNAVAILABLE, answer.body(), true);
    logged(log, answer, "GET /api/discs failed: 503 database_unavailable: ");
    // A stack trace here would come from a library's own logging, which nothing has cleaned.
    assertThat(log.toString()).doesNotContain("\tat ");
    // Nothing is kept between requests, so the next one simply works.
    assertThat(browser.get("/api/discs").statusCode()).isEqualTo(200);
  }

  @Test
  void aRequestForAnotherFormatIsRefusedInTheAgreedShape() throws Exception {
    HttpResponse<String> answer =
        browser.send("GET", "/api/discs", Browser.USUAL_HOST, "Accept", "text/csv");

    assertThat(answer.statusCode()).isEqualTo(400);
    assertEquals(
        """
        {"status": 400, "code": "invalid_request", "title": "That request isn't allowed."}
        """,
        answer.body(),
        true);
  }

  /** The line carries the same ID as the answer. */
  private static void logged(CapturedOutput log, HttpResponse<String> answer, String expected) {
    String id = answer.headers().firstValue("X-Request-Id").orElseThrow();
    await()
        .atMost(Duration.ofSeconds(5))
        .until(() ->
            log.toString()
                .lines()
                .anyMatch(line -> line.contains("[" + id + "]") && line.contains(expected)));
  }
}
