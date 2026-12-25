package discinventory.web;

import static org.assertj.core.api.Assertions.assertThat;

import discinventory.testing.AppTest;
import discinventory.testing.Browser;
import discinventory.testing.WatchedReads;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.web.server.LocalServerPort;

@AppTest
class RequestGuardTest {

  @LocalServerPort private int port;
  private Browser browser;

  @BeforeEach
  void openBrowser() throws Exception {
    browser = Browser.signedIn(port);
    WatchedReads.restart();
  }

  @ParameterizedTest
  @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE", "OPTIONS"})
  void anythingButAReadIsRefused(String method) throws Exception {
    HttpResponse<String> answer = browser.send(method, "/api/discs", Browser.USUAL_HOST);

    assertThat(answer.statusCode()).isEqualTo(405);
    assertThat(answer.body()).contains("\"code\":\"method_not_allowed\"");
    assertThat(answer.headers().firstValue("Allow")).hasValue("GET,HEAD");
    assertThat(WatchedReads.statements()).isEmpty();
  }

  @Test
  void headIsARead() throws Exception {
    HttpResponse<String> answer = browser.send("HEAD", "/api/discs", Browser.USUAL_HOST);

    assertThat(answer.statusCode()).isEqualTo(200);
    assertThat(answer.body()).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "evil.example",
        "evil.example:8080",
        "localhost",
        "localhost:9999",
        "10.0.0.5:8080"
      })
  void anUnknownAddressIsRefused(String host) throws Exception {
    for (String path : new String[] {"/api/discs", "/"}) {
      HttpResponse<String> answer = browser.send("GET", path, host);

      assertThat(answer.statusCode()).isEqualTo(400);
      assertThat(answer.body()).contains("\"code\":\"invalid_request\"").doesNotContain(host);
    }
    assertThat(WatchedReads.statements()).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"localhost:8080", "127.0.0.1:8080", "localhost:4200", "LOCALHOST:8080"})
  void theAppsOwnAddressesAreAccepted(String host) throws Exception {
    assertThat(browser.send("GET", "/api/discs", host).statusCode()).isEqualTo(200);
  }

  @Test
  void otherSitesAreNotAllowedToReadTheAnswer() throws Exception {
    HttpResponse<String> answer =
        browser.send("GET", "/api/discs", Browser.USUAL_HOST, "Origin", "https://evil.example");

    assertThat(answer.headers().map().keySet())
        .noneMatch(name -> name.toLowerCase().startsWith("access-control-"));
  }
}
