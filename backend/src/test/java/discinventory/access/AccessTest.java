package discinventory.access;

import static org.assertj.core.api.Assertions.assertThat;

import discinventory.testing.AppTest;
import discinventory.testing.Browser;
import discinventory.testing.MovableClock;
import discinventory.testing.TestSettings;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@AppTest
@ExtendWith(OutputCaptureExtension.class)
class AccessTest {

  private static final Set<String> OPEN =
      Set.of("/api/session", "/api/sign-in", "/api/sign-in/return", "/api/health");
  private static final String CONNECTED = "Database connection opened";

  @LocalServerPort private int port;
  @Autowired private MovableClock clock;
  @Autowired private ConfigurableEnvironment environment;

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping addresses;

  private Browser stranger;

  @BeforeEach
  void openBrowser() {
    stranger = new Browser(port);
  }

  @AfterEach
  void putBack() {
    change("sign-in.owner-email", TestSettings.OWNER);
    change("sign-in.public-address", "http://localhost:8080");
    // Moves on, never back, so that the settings are always read again.
    clock.moveAhead(Duration.ofMinutes(11));
  }

  private void change(String setting, String value) {
    TestPropertyValues.of(setting + "=" + value).applyTo(environment);
  }

  @Test
  void everyAddressTheAppHasNeedsASignInExceptFour(CapturedOutput log) throws Exception {
    Set<String> all =
        addresses.getHandlerMethods().keySet().stream()
            .flatMap(mapping -> mapping.getPatternValues().stream())
            .collect(Collectors.toSet());
    assertThat(all).containsAll(OPEN).contains("/api/discs", "/api/sign-out");

    for (String address : all) {
      if (!OPEN.contains(address)) {
        String real = address.replaceAll("\\{[^}]+}", "1");
        assertThat(stranger.get(real).statusCode()).as(address).isEqualTo(401);
        for (String method : List.of("POST", "PUT", "PATCH", "DELETE")) {
          assertThat(stranger.send(method, real, Browser.USUAL_HOST).statusCode())
              .as(method + " " + address)
              .isIn(403, 405);
        }
      }
    }
    assertThat(log.toString()).doesNotContain(CONNECTED);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/api",
        "/api/",
        "/api/discs/",
        "/api//discs",
        "//api/discs",
        "/api/./discs",
        "/API/discs",
        "/%61pi/discs",
        "/api/%64iscs",
        "/api/discs;x=1",
        "/api/discs%20",
        "/api/discs.json",
        "/api/health/",
        "/api/health/../discs",
        "/api/health/%2e%2e/discs",
        "/api/health%2F..%2Fdiscs",
        "/api/health;/../discs",
        "/api/%68ealth",
        "/index.html/../api/discs",
        "/api/nothing-here",
        "/nothing-here",
        "/error",
        "/actuator",
        "/login",
        "/logout",
        "/internal/self-check",
        "/internal/before-copy",
        "/internal/after-copy",
        "/application.properties"
      })
  void everyOtherSpellingAndAddressIsRefusedToo(String address, CapturedOutput log)
      throws Exception {
    for (String method : List.of("GET", "HEAD", "POST", "OPTIONS")) {
      HttpResponse<String> answer = stranger.send(method, address, Browser.USUAL_HOST);

      assertThat(answer.statusCode()).as(method).isIn(400, 401, 405);
      assertThat(answer.body()).doesNotContain("items");
      if (answer.headers().firstValue("X-Request-Id").isPresent()) {
        assertThat(answer.headers().firstValue("Cache-Control")).hasValue("no-store");
      } else {
        // The web server itself refused it, before the app saw it.
        assertThat(answer.statusCode()).isEqualTo(400);
      }
    }
    assertThat(log.toString()).doesNotContain(CONNECTED);
  }

  @Test
  void theHealthCheckAndThePagesAreOpenAndHoldNoData(CapturedOutput log) throws Exception {
    assertThat(stranger.get("/api/health").body()).isEqualTo("{\"status\":\"ok\"}");
    for (String page : List.of("/", "/index.html", "/sign-in", "/no-access?x=1")) {
      assertThat(stranger.get(page).body()).as(page).contains("Stand-in front end");
    }
    assertThat(log.toString()).doesNotContain(CONNECTED);
  }

  @Test
  void aRefusalHasTheAgreedShapeAndIsLoggedByItsId(CapturedOutput log) throws Exception {
    HttpResponse<String> answer = stranger.get("/api/discs");

    assertThat(answer.headers().firstValue("Content-Type")).hasValue("application/problem+json");
    assertThat(answer.body())
        .isEqualTo(
            "{\"status\":401,\"code\":\"not_signed_in\",\"title\":\"Sign in to continue.\"}");
    String id = answer.headers().firstValue("X-Request-Id").orElseThrow();
    org.awaitility.Awaitility.await()
        .untilAsserted(() ->
            assertThat(log.toString())
                .containsPattern("\\[" + id + "\\].*GET /api/discs answered 401 in \\d+ ms"));
  }

  @Test
  void aSignInIsRenewedOnceADayWhileItIsUsed() throws Exception {
    Browser owner = Browser.signedIn(port);
    String first = owner.cookies().get("session");
    owner.get("/api/discs");
    assertThat(owner.cookies().get("session")).isEqualTo(first);

    clock.moveAhead(Duration.ofHours(25));
    owner.get("/api/discs");
    String renewed = owner.cookies().get("session");
    assertThat(renewed).isNotEqualTo(first);
    owner.get("/api/discs");
    assertThat(owner.cookies().get("session")).isEqualTo(renewed);

    // The renewed one outlives the first.
    clock.moveAhead(Duration.ofDays(29).plusHours(12));
    assertThat(owner.get("/api/discs").statusCode()).isEqualTo(200);
    owner.cookies().put("session", first);
    assertThat(owner.get("/api/discs").statusCode()).isEqualTo(401);
  }

  @Test
  void aSignInStopsCountingWhenTheOwnerSettingChanges(CapturedOutput log) throws Exception {
    Browser former = Browser.signedIn(port);
    change("sign-in.owner-email", "new-owner@example.com");
    clock.moveAhead(Duration.ofMinutes(6));

    HttpResponse<String> answer = former.get("/api/discs");

    assertThat(answer.statusCode()).isEqualTo(403);
    assertThat(answer.body()).contains("\"code\":\"not_owner\"");
    assertThat(former.get("/api/session").body()).contains("not_owner", TestSettings.OWNER);
    assertThat(former.change("POST", "/api/sign-out").statusCode()).isEqualTo(403);
    assertThat(log.toString()).doesNotContain(CONNECTED);
  }

  @Test
  void aMissingSettingLetsNobodyIn(CapturedOutput log) throws Exception {
    Browser owner = Browser.signedIn(port);
    change("sign-in.public-address", "");
    clock.moveAhead(Duration.ofMinutes(6));

    HttpResponse<String> answer = owner.get("/api/discs");

    assertThat(answer.statusCode()).isEqualTo(503);
    assertThat(answer.body()).contains("\"code\":\"sign_in_unavailable\"");
    assertThat(owner.get("/api/session").statusCode()).isEqualTo(503);
    assertThat(stranger.startSignIn("/api/sign-in")).isEqualTo("/sign-in?problem=failed");
    assertThat(stranger.get("/api/session").statusCode()).isEqualTo(401);
    assertThat(stranger.get("/api/health").statusCode()).isEqualTo(200);
    assertThat(log.toString()).contains("public-address is missing").doesNotContain(CONNECTED);
  }

  @ParameterizedTest
  @CsvSource({"cross-site, 403", "same-site, 403", "same-origin, 200", "none, 200"})
  void anotherSiteCannotMakeTheAppDoAnything(String who, int status) throws Exception {
    Browser owner = Browser.signedIn(port);

    HttpResponse<String> answer =
        owner.send("GET", "/api/discs", Browser.USUAL_HOST, "Sec-Fetch-Site", who);

    assertThat(answer.statusCode()).isEqualTo(status);
    if (status == 403) {
      assertThat(answer.body()).contains("\"code\":\"not_allowed\"");
      for (String address : List.of("/api/session", "/api/health", "/api/sign-out")) {
        assertThat(
                owner.send("GET", address, Browser.USUAL_HOST, "Sec-Fetch-Site", who).statusCode())
            .as(address)
            .isEqualTo(403);
      }
      for (String address : List.of("/api/sign-in", "/api/sign-in/return", "/")) {
        assertThat(
                owner.send("GET", address, Browser.USUAL_HOST, "Sec-Fetch-Site", who).statusCode())
            .as(address)
            .isIn(200, 302);
      }
    }
  }

  @Test
  void everyAnswerProtectsTheBrowserAndDataIsNeverStored() throws Exception {
    Map<String, List<String>> data = Browser.signedIn(port).get("/api/discs").headers().map();
    Map<String, List<String>> page = stranger.get("/").headers().map();

    for (Map<String, List<String>> headers : List.of(data, page)) {
      assertThat(headers)
          .containsEntry("x-frame-options", List.of("DENY"))
          .containsEntry("x-content-type-options", List.of("nosniff"))
          .containsKeys("content-security-policy", "strict-transport-security");
      assertThat(headers.get("content-security-policy").getFirst())
          .contains("default-src 'self'", "script-src 'self'", "frame-ancestors 'none'");
    }
    assertThat(data).containsEntry("cache-control", List.of("no-store"));
  }
}
