package discinventory.discoverview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.skyscreamer.jsonassert.JSONAssert.assertEquals;

import discinventory.testing.AppTest;
import discinventory.testing.Browser;
import discinventory.testing.SampleDiscs;
import discinventory.testing.TestDatabase;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

@AppTest
@ExtendWith(OutputCaptureExtension.class)
class DiscListEndpointTest {

  @LocalServerPort private int port;
  private Browser browser;

  @BeforeEach
  void openBrowser() throws Exception {
    browser = Browser.signedIn(port);
  }

  @AfterEach
  void removeSamples() {
    SampleDiscs.removeAll();
  }

  @Test
  void theAnswerHoldsTheAgreedFieldsAndLeavesOutMissingOnes() throws Exception {
    int mold = SampleDiscs.mold("Trail", SampleDiscs.manufacturer("Example Discs"));
    int full = SampleDiscs.disc(mold, "Fission", 175, "F-175-Bu");
    int bare = SampleDiscs.disc(null, null, null, null);

    HttpResponse<String> answer = browser.get("/api/discs");

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(answer.headers().firstValue("Content-Type")).hasValue("application/json");
    assertEquals(
        """
        {
          "items": [
            {
              "id": %d,
              "mold": "Trail",
              "manufacturer": "Example Discs",
              "plastic": "Fission",
              "weight": 175,
              "discKey": "F-175-Bu"
            },
            {"id": %d}
          ],
          "page": 0,
          "size": 50,
          "total": 2
        }
        """
            .formatted(full, bare),
        answer.body(),
        true);
  }

  @Test
  void anEmptyInventoryIsAnEmptyListAndNotAnError() throws Exception {
    assertEquals(
        """
        {"items": [], "page": 0, "size": 50, "total": 0}
        """,
        browser.get("/api/discs").body(),
        true);
  }

  @Test
  void pageAndSizeAreFollowed() throws Exception {
    SampleDiscs.many(SampleDiscs.mold("Trail", null), 5);

    String body = browser.get("/api/discs?page=1&size=2").body();

    assertThat(body)
        .contains("K-003", "K-004", "\"page\":1", "\"size\":2", "\"total\":5")
        .doesNotContain("K-002", "K-005");
  }

  @ParameterizedTest
  @CsvSource({
    "page=-1, page",
    "page=x, page",
    "page=1.5, page",
    "page=99999999999, page",
    "size=0, size",
    "size=101, size",
    "size=ten, size",
  })
  void aBadPageOrSizeIsRefusedByName(String query, String field) throws Exception {
    HttpResponse<String> answer = browser.get("/api/discs?" + query);

    assertThat(answer.statusCode()).isEqualTo(400);
    assertThat(answer.body())
        .contains("\"code\":\"invalid_request\"", "\"field\":\"" + field + "\"")
        .containsOnlyOnce("\"field\"");
  }

  @Test
  void bothProblemsAreReportedTogether() throws Exception {
    assertEquals(
        """
        {
          "status": 400,
          "code": "invalid_request",
          "title": "That request isn't allowed.",
          "errors": [
            {"field": "page", "message": "The page must be a whole number, 0 or more."},
            {"field": "size", "message": "The size must be a whole number from 1 to 100."}
          ]
        }
        """,
        browser.get("/api/discs?page=-1&size=0").body(),
        true);
  }

  @Test
  void noConnectionIsLeftOpenAfterARequestAndItsTimeIsLogged(CapturedOutput log) throws Exception {
    String id = browser.get("/api/discs").headers().firstValue("X-Request-Id").orElseThrow();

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
    await()
        .atMost(Duration.ofSeconds(5))
        .untilAsserted(() ->
            assertThat(log.toString())
                .containsPattern("\\[" + id + "\\].*Database connection opened in \\d+ ms")
                .containsPattern("\\[" + id + "\\].*GET /api/discs answered 200 in \\d+ ms"));
  }
}
