package discinventory.access;

import static org.assertj.core.api.Assertions.assertThat;

import discinventory.testing.AppTest;
import discinventory.testing.Browser;
import discinventory.testing.MovableClock;
import discinventory.testing.StandInGoogle;
import discinventory.testing.StandInGoogle.Flaw;
import discinventory.testing.TestSettings;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

@AppTest
@ExtendWith(OutputCaptureExtension.class)
class GoogleSignInTest {

  private static final String FAILED = "/sign-in?problem=failed";

  @LocalServerPort private int port;
  @Autowired private MovableClock clock;
  private Browser browser;

  @BeforeEach
  void openBrowser() {
    browser = new Browser(port);
  }

  @AfterEach
  void putBackTheTime() {
    clock.reset();
  }

  @Test
  void theOwnerSignsInAndIsSentToTheFirstPage(CapturedOutput log) throws Exception {
    HttpResponse<String> back = browser.signIn("OWNER@Example.com", Flaw.NONE);

    assertThat(back.statusCode()).isEqualTo(302);
    assertThat(back.headers().firstValue("Location")).hasValue("/");
    assertThat(browser.cookies()).containsKey("session").doesNotContainKeys("attempt", "refused");
    assertThat(browser.get("/api/session").body())
        .contains("\"name\":\"Sam Example\"", "\"email\":\"OWNER@Example.com\"");
    assertThat(browser.get("/api/discs").statusCode()).isEqualTo(200);
    assertThat(log.toString())
        .contains("Signed in")
        .doesNotContainIgnoringCase(TestSettings.OWNER)
        .doesNotContain("Sam Example", browser.cookies().get("session"));
  }

  @Test
  void googleIsAskedOnlyForWhoThisIsWithNothingSecretInTheAddress() throws Exception {
    String sentTo = browser.startSignIn("/api/sign-in");

    Map<String, String> asked = StandInGoogle.parse(URI.create(sentTo).getRawQuery());
    assertThat(asked)
        .containsEntry("response_type", "code")
        .containsEntry("client_id", TestSettings.CLIENT_ID)
        .containsEntry("scope", "openid email profile")
        .containsEntry("redirect_uri", "http://localhost:8080/api/sign-in/return")
        .containsEntry("code_challenge_method", "S256")
        .containsKeys("state", "nonce", "code_challenge")
        .doesNotContainKeys("client_secret", "code_verifier", "prompt");
    // Never the same twice.
    assertThat(StandInGoogle.parse(URI.create(browser.startSignIn("/api/sign-in")).getRawQuery()))
        .doesNotContainEntry("state", asked.get("state"))
        .doesNotContainEntry("nonce", asked.get("nonce"))
        .doesNotContainEntry("code_challenge", asked.get("code_challenge"));
  }

  @Test
  void anotherAccountCanBeChosen() throws Exception {
    assertThat(browser.startSignIn("/api/sign-in?chooseAccount=true"))
        .contains("prompt=select_account");
  }

  @ParameterizedTest
  @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "NONE")
  void anythingWrongWithGooglesProofLetsNobodyIn(Flaw flaw, CapturedOutput log) throws Exception {
    HttpResponse<String> back = browser.signIn(TestSettings.OWNER, flaw);

    refused(back);
    assertThat(log.toString())
        .contains("Sign-in failed: ")
        .doesNotContain("Signed in", TestSettings.OWNER, "eyJ");
  }

  @Test
  void anotherAccountIsTurnedAwayAndNamedOnce(CapturedOutput log) throws Exception {
    HttpResponse<String> back = browser.signIn("other@example.com", Flaw.NONE);

    assertThat(back.headers().firstValue("Location")).hasValue("/no-access");
    assertThat(browser.cookies()).containsKey("refused").doesNotContainKey("session");
    assertThat(browser.get("/api/discs").statusCode()).isEqualTo(401);

    HttpResponse<String> named = browser.get("/api/session");
    assertThat(named.statusCode()).isEqualTo(403);
    assertThat(named.body()).contains("\"code\":\"not_owner\"", "\"email\":\"other@example.com\"");
    assertThat(browser.get("/api/session").statusCode()).isEqualTo(401);
    assertThat(log.toString())
        .contains("Sign-in refused: another account")
        .doesNotContain("other@example.com");
  }

  @Test
  void tryingAnotherAccountEndsTheSignInThatWasThere() throws Exception {
    Browser signedIn = Browser.signedIn(port);

    signedIn.signIn("other@example.com", Flaw.NONE);

    assertThat(signedIn.get("/api/discs").statusCode()).isEqualTo(401);
  }

  @Test
  void cancellingLeadsBackToTheSignInPage(CapturedOutput log) throws Exception {
    String sentTo = browser.startSignIn("/api/sign-in");
    String state = StandInGoogle.parse(URI.create(sentTo).getRawQuery()).get("state");

    refused(browser.get("/api/sign-in/return?error=access_denied&state=" + state));

    assertThat(log.toString()).contains("Sign-in failed: access_denied");
  }

  @Test
  void madeUpErrorTextNeverReachesTheLog(CapturedOutput log) throws Exception {
    browser.startSignIn("/api/sign-in");

    refused(browser.get("/api/sign-in/return?error=Marked%0Atext&state=x"));

    assertThat(log.toString()).contains("Sign-in failed: unknown_error").doesNotContain("Marked");
  }

  @Test
  void anAnswerWithAnotherStateIsRefused() throws Exception {
    String back =
        StandInGoogle.approve(browser.startSignIn("/api/sign-in"), TestSettings.OWNER, Flaw.NONE);

    refused(browser.get(back.replaceFirst("state=[^&]+", "state=another")));
    refused(browser.get(back.replaceFirst("&state=[^&]+", "")));
  }

  @Test
  void anAnswerCountsOnlyInTheBrowserThatAsked() throws Exception {
    String back =
        StandInGoogle.approve(browser.startSignIn("/api/sign-in"), TestSettings.OWNER, Flaw.NONE);
    Browser another = new Browser(port);
    refusedIn(another, another.get(back));

    another.startSignIn("/api/sign-in");
    refusedIn(another, another.get(back));
  }

  @Test
  void anAnswerCountsOnce() throws Exception {
    String back =
        StandInGoogle.approve(browser.startSignIn("/api/sign-in"), TestSettings.OWNER, Flaw.NONE);
    assertThat(browser.get(back).headers().firstValue("Location")).hasValue("/");
    browser.cookies().remove("session");

    refused(browser.get(back));
  }

  @Test
  void anAnswerAfterTenMinutesIsTooLate() throws Exception {
    String back =
        StandInGoogle.approve(browser.startSignIn("/api/sign-in"), TestSettings.OWNER, Flaw.NONE);
    clock.moveAhead(Duration.ofMinutes(10).plusSeconds(1));

    refused(browser.get(back));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/", "/discs/12", "/discs?search=trail&page=2", "/more#colors"})
  void theOwnerReturnsToThePageTheyWanted(String page) throws Exception {
    assertThat(returnedTo(page)).isEqualTo(page);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "https://evil.example",
        "//evil.example",
        "/\\evil.example",
        "\\\\evil.example",
        "/\t/evil.example",
        "/\n/evil.example",
        "/ok\\..\\evil",
        "javascript:alert(1)",
        "discs",
        "/api/discs",
        "/API/sign-in",
        "/./api/sign-in",
        "/x/%2e%2e/api/sign-in",
        "/caf\u00e9"
      })
  void anythingElseLeadsToTheFirstPage(String page) throws Exception {
    assertThat(returnedTo(page)).isEqualTo("/");
  }

  private String returnedTo(String page) throws Exception {
    String wanted = URLEncoder.encode(page, StandardCharsets.UTF_8);
    String sentTo = browser.startSignIn("/api/sign-in?returnTo=" + wanted);
    return browser
        .get(StandInGoogle.approve(sentTo, TestSettings.OWNER, Flaw.NONE))
        .headers()
        .firstValue("Location")
        .orElseThrow();
  }

  private void refused(HttpResponse<String> back) throws Exception {
    refusedIn(browser, back);
  }

  private static void refusedIn(Browser browser, HttpResponse<String> back) throws Exception {
    assertThat(back.statusCode()).isEqualTo(302);
    assertThat(back.headers().firstValue("Location")).hasValue(FAILED);
    assertThat(browser.cookies()).doesNotContainKeys("session", "attempt");
    assertThat(browser.get("/api/discs").statusCode()).isEqualTo(401);
  }
}
