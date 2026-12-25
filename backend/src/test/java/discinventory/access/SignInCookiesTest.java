package discinventory.access;

import static org.assertj.core.api.Assertions.assertThat;

import discinventory.settings.LiveSettings;
import discinventory.testing.MovableClock;
import discinventory.testing.TestSettings;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

class SignInCookiesTest {

  private final MovableClock clock = new MovableClock();
  private final TestSettings settings = new TestSettings(true, clock);
  private final AccessCookies online = cookies(settings.live(), true);

  private AccessCookies cookies(LiveSettings live, boolean isOnline) {
    return new AccessCookies(live, isOnline, clock, JsonMapper.shared());
  }

  private SignIn signInNow() {
    Instant now = clock.instant();
    return new SignIn("owner@example.com", "Sam Example", now, now);
  }

  private String sealedSignIn(SignIn signIn) {
    MockHttpServletResponse response = new MockHttpServletResponse();
    online.save(signIn, response);
    return valueIn(response);
  }

  private static String valueIn(MockHttpServletResponse response) {
    String header = response.getHeader(HttpHeaders.SET_COOKIE);
    return header.substring(header.indexOf('=') + 1, header.indexOf(';'));
  }

  private static MockHttpServletRequest requestWith(String name, String value) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setCookies(new Cookie(name, value));
    return request;
  }

  @Test
  void aSignInComesBackAsItWasAndCannotBeReadOnTheWay() {
    SignIn signIn = signInNow();

    String sealed = sealedSignIn(signIn);

    assertThat(online.signIn(requestWith("__Host-session", sealed))).contains(signIn);
    assertThat(new String(java.util.Base64.getUrlDecoder().decode(sealed)))
        .doesNotContain("owner@example.com", "Sam");
    // The same sign-in never looks the same twice.
    assertThat(sealedSignIn(signIn)).isNotEqualTo(sealed);
  }

  @Test
  void aChangedCookieIsRefusedWhereverItWasChanged() {
    String sealed = sealedSignIn(signInNow());

    // Not the last character, which may hold spare bits that mean nothing.
    for (int at = 0; at < sealed.length() - 1; at += 7) {
      char other = sealed.charAt(at) == 'A' ? 'B' : 'A';
      String changed = sealed.substring(0, at) + other + sealed.substring(at + 1);
      assertThat(online.signIn(requestWith("__Host-session", changed))).as("at %d", at).isEmpty();
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", "x", "not base64!", "AAAAAAAAAAAAAAAA", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"})
  void madeUpTextIsRefused(String text) {
    assertThat(online.signIn(requestWith("__Host-session", text))).isEmpty();
  }

  @Test
  void oneKindOfCookieNeverPassesForAnother() {
    MockHttpServletResponse refused = new MockHttpServletResponse();
    online.save(new RefusedAccount("owner@example.com", clock.instant()), refused);
    String signIn = sealedSignIn(signInNow());

    assertThat(online.signIn(requestWith("__Host-session", valueIn(refused)))).isEmpty();
    assertThat(online.attempt(requestWith("__Host-attempt", signIn))).isEmpty();
    assertThat(online.refused(requestWith("__Host-refused", signIn))).isEmpty();
    assertThat(online.refused(requestWith("__Host-refused", valueIn(refused)))).isPresent();
  }

  @Test
  void replacingTheSecretEndsEverySignIn() {
    MockHttpServletRequest request = requestWith("__Host-session", sealedSignIn(signInNow()));
    assertThat(online.signIn(request)).isPresent();

    settings.replaceSecret();
    clock.moveAhead(Duration.ofMinutes(5).plusSeconds(1));

    assertThat(online.signIn(request)).isEmpty();
  }

  @Test
  void aSignInEnds30DaysAfterItsLastUse() {
    MockHttpServletRequest request = requestWith("__Host-session", sealedSignIn(signInNow()));

    clock.moveAhead(Duration.ofDays(30).minusMinutes(1));
    assertThat(online.signIn(request)).isPresent();
    clock.moveAhead(Duration.ofMinutes(2));

    assertThat(online.signIn(request)).isEmpty();
  }

  @Test
  void aSignInEndsAfter180DaysHoweverOftenItIsUsed() {
    SignIn signIn = signInNow();
    for (int day = 0; day < 179; day += 20) {
      assertThat(signIn.hasEnded(clock.instant())).isFalse();
      signIn = signIn.renewed(clock.instant());
      clock.moveAhead(Duration.ofDays(20));
    }

    assertThat(signIn.hasEnded(clock.instant())).isTrue();
    // Shortly before the end, the browser is told to keep it only that long.
    Instant now = clock.instant();
    SignIn nearlyOver = new SignIn("a@example.com", "A", now.minus(Duration.ofDays(179)), now);
    assertThat(nearlyOver.timeLeft(now)).isEqualTo(Duration.ofDays(1));
  }

  @Test
  void aSignInIsRenewedAtMostOnceADay() {
    SignIn signIn = signInNow();

    assertThat(signIn.isDueForRenewal(signIn.lastUsedAt().plus(Duration.ofHours(24)))).isFalse();
    assertThat(signIn.isDueForRenewal(signIn.lastUsedAt().plus(Duration.ofHours(25)))).isTrue();
  }

  @Test
  void theOtherTwoEndAfterTheirMinutes() {
    MockHttpServletResponse attempt = new MockHttpServletResponse();
    online.save(new SignInAttempt("s", "n", "v", "/", clock.instant()), attempt);
    MockHttpServletResponse refused = new MockHttpServletResponse();
    online.save(new RefusedAccount("other@example.com", clock.instant()), refused);

    clock.moveAhead(Duration.ofMinutes(5).plusSeconds(1));
    assertThat(online.refused(requestWith("__Host-refused", valueIn(refused)))).isEmpty();
    assertThat(online.attempt(requestWith("__Host-attempt", valueIn(attempt)))).isPresent();
    clock.moveAhead(Duration.ofMinutes(5));

    assertThat(online.attempt(requestWith("__Host-attempt", valueIn(attempt)))).isEmpty();
  }

  @Test
  void everyCookieIsHiddenFromScriptsAndTiedToThisAddressOverHttps() {
    MockHttpServletResponse response = new MockHttpServletResponse();
    online.save(signInNow(), response);
    online.save(new SignInAttempt("s", "n", "v", "/", clock.instant()), response);
    online.save(new RefusedAccount("other@example.com", clock.instant()), response);
    online.removeSignIn(response);
    online.removeAttempt(response);
    online.removeRefused(response);

    List<String> cookies = response.getHeaders(HttpHeaders.SET_COOKIE);
    assertThat(cookies)
        .hasSize(6)
        .allSatisfy(cookie ->
            assertThat(cookie)
                .startsWith("__Host-")
                .contains("; Path=/;", "; Secure", "; HttpOnly", "; SameSite=Lax")
                .doesNotContain("Domain"));
    assertThat(cookies.get(0)).containsPattern("Max-Age=(2592000|2591999);");
    assertThat(cookies.get(1)).contains("Max-Age=600;");
    assertThat(cookies.get(2)).contains("Max-Age=300;");
    assertThat(cookies.subList(3, 6))
        .allSatisfy(cookie -> assertThat(cookie).contains("=;", "Max-Age=0;"));
  }

  @Test
  void onTheOwnersComputerTheyWorkWithoutHttps() {
    TestSettings here = new TestSettings(false, clock);
    MockHttpServletResponse response = new MockHttpServletResponse();

    cookies(here.live(), false).save(signInNow(), response);

    assertThat(response.getHeader(HttpHeaders.SET_COOKIE))
        .startsWith("session=")
        .contains("; HttpOnly", "; SameSite=Lax")
        .doesNotContain("Secure");
  }
}
