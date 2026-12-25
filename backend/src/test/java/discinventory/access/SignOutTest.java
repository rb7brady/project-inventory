package discinventory.access;

import static org.assertj.core.api.Assertions.assertThat;

import discinventory.testing.AppTest;
import discinventory.testing.Browser;
import discinventory.testing.MovableClock;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

@AppTest
@ExtendWith(OutputCaptureExtension.class)
class SignOutTest {

  private static final String SIGN_OUT = "/api/sign-out";

  @LocalServerPort private int port;
  @Autowired private MovableClock clock;
  private Browser owner;

  @BeforeEach
  void signIn() throws Exception {
    owner = Browser.signedIn(port);
  }

  @AfterEach
  void putBackTheTime() {
    clock.reset();
  }

  @Test
  void signingOutRemovesTheSignInFromThisBrowser(CapturedOutput log) throws Exception {
    HttpResponse<String> answer = owner.change("POST", SIGN_OUT);

    assertThat(answer.statusCode()).isEqualTo(204);
    assertThat(owner.cookies()).doesNotContainKey("session");
    assertThat(owner.get("/api/session").statusCode()).isEqualTo(401);
    assertThat(owner.get("/api/discs").statusCode()).isEqualTo(401);
    assertThat(log.toString()).contains("Signed out");
  }

  @Test
  void aSignInDueForRenewalIsNotRenewedBySigningOut() throws Exception {
    clock.moveAhead(Duration.ofHours(25));

    HttpResponse<String> answer = owner.change("POST", SIGN_OUT);

    assertThat(answer.headers().allValues("Set-Cookie"))
        .filteredOn(cookie -> cookie.startsWith("session="))
        .singleElement()
        .asString()
        .contains("Max-Age=0");
  }

  @Test
  void aMissingOrWrongPageTokenIsRefusedAndTheOwnerStaysSignedIn(CapturedOutput log)
      throws Exception {
    owner.get("/api/session");

    for (HttpResponse<String> refused :
        new HttpResponse[] {
          owner.send("POST", SIGN_OUT, Browser.USUAL_HOST),
          owner.send("POST", SIGN_OUT, Browser.USUAL_HOST, "X-XSRF-TOKEN", "made-up")
        }) {
      assertThat(refused.statusCode()).isEqualTo(403);
      assertThat(refused.body()).contains("\"code\":\"page_token_invalid\"");
    }

    assertThat(owner.get("/api/discs").statusCode()).isEqualTo(200);
    assertThat(log.toString()).contains("missing or wrong token").doesNotContain("made-up");
  }

  @Test
  void thePageTokenIsNewEachTimeAndReadableByThePages() throws Exception {
    HttpResponse<String> answer = owner.get("/api/session");
    String first = owner.cookies().get("XSRF-TOKEN");
    owner.get("/api/session");

    assertThat(owner.cookies().get("XSRF-TOKEN")).isNotEqualTo(first);
    assertThat(answer.headers().allValues("Set-Cookie"))
        .singleElement()
        .asString()
        .startsWith("XSRF-TOKEN=")
        .contains("Path=/", "SameSite=Lax")
        .doesNotContain("HttpOnly");
  }

  @Test
  void readingDataKeepsThePageToken() throws Exception {
    owner.get("/api/session");
    String token = owner.cookies().get("XSRF-TOKEN");

    HttpResponse<String> discs = owner.get("/api/discs");

    assertThat(discs.headers().allValues("Set-Cookie")).isEmpty();
    assertThat(owner.send("POST", SIGN_OUT, Browser.USUAL_HOST, "X-XSRF-TOKEN", token).statusCode())
        .isEqualTo(204);
  }

  @Test
  void anotherSiteCannotSignTheOwnerOut() throws Exception {
    owner.get("/api/session");
    String token = owner.cookies().get("XSRF-TOKEN");

    HttpResponse<String> answer =
        owner.send(
            "POST",
            SIGN_OUT,
            Browser.USUAL_HOST,
            "Sec-Fetch-Site",
            "cross-site",
            "X-XSRF-TOKEN",
            token);

    assertThat(answer.statusCode()).isEqualTo(403);
    assertThat(owner.get("/api/session").statusCode()).isEqualTo(200);
  }
}
