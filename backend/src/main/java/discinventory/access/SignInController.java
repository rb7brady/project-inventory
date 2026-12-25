package discinventory.access;

import discinventory.settings.LiveSettings;
import discinventory.settings.SettingsUnavailableException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Sends the browser to Google, and lets the owner in when it comes back. */
@RestController
class SignInController {

  private static final String FAILED = "/sign-in?problem=failed";
  private static final String NO_ACCESS = "/no-access";
  private static final int LONGEST_NAME = 200;
  private static final Pattern PLAIN_CODE = Pattern.compile("[a-z_]{1,40}");

  private static final Logger log = LoggerFactory.getLogger(SignInController.class);

  private final GoogleSignIn google;
  private final AccessCookies cookies;
  private final LiveSettings settings;
  private final Clock clock;

  SignInController(GoogleSignIn google, AccessCookies cookies, LiveSettings settings, Clock clock) {
    this.google = google;
    this.cookies = cookies;
    this.settings = settings;
    this.clock = clock;
  }

  @GetMapping(OpenAddresses.SIGN_IN)
  ResponseEntity<Void> start(
      @RequestParam(required = false) String returnTo,
      @RequestParam(required = false) String chooseAccount,
      HttpServletResponse response) {
    try {
      SignInAttempt attempt = google.newAttempt(ReturnAddress.safe(returnTo));
      String address = google.addressAtGoogle(attempt, "true".equals(chooseAccount));
      cookies.save(attempt, response);
      return goTo(address);
    } catch (SettingsUnavailableException e) {
      return failed("settings_unavailable");
    }
  }

  @GetMapping(OpenAddresses.RETURN)
  ResponseEntity<Void> finish(
      @RequestParam(required = false) String code,
      @RequestParam(required = false) String state,
      @RequestParam(required = false) String error,
      HttpServletRequest request,
      HttpServletResponse response) {
    // Used once, whatever comes of it.
    cookies.removeAttempt(response);
    try {
      Optional<SignInAttempt> attempt = cookies.attempt(request);
      if (attempt.isEmpty()) {
        return failed("no_attempt");
      }
      if (error != null) {
        return failed(PLAIN_CODE.matcher(error).matches() ? error : "unknown_error");
      }
      if (code == null || code.isBlank() || state == null) {
        return failed("incomplete_answer");
      }
      return letIn(google.finish(attempt.get(), code, state), attempt.get(), response);
    } catch (OAuth2AuthenticationException e) {
      // Only the code: the full message can hold parts of Google's proof.
      return failed(e.getError().getErrorCode());
    } catch (SettingsUnavailableException e) {
      return failed("settings_unavailable");
    } catch (RuntimeException e) {
      // Whatever Google sent, the owner gets the sign-in page and not an error.
      return failed(e.getClass().getSimpleName());
    }
  }

  private ResponseEntity<Void> letIn(
      OidcUser account, SignInAttempt attempt, HttpServletResponse response) {
    String email = account.getEmail();
    if (email == null || !Boolean.TRUE.equals(account.getEmailVerified())) {
      return failed("email_not_verified");
    }
    Instant now = clock.instant();
    if (!settings.current().isOwner(email)) {
      cookies.removeSignIn(response);
      cookies.save(new RefusedAccount(email, now), response);
      log.info("Sign-in refused: another account");
      return goTo(NO_ACCESS);
    }
    cookies.save(new SignIn(email, nameOf(account), now, now), response);
    cookies.removeRefused(response);
    log.info("Signed in");
    return goTo(attempt.returnTo());
  }

  private static String nameOf(OidcUser account) {
    String name = account.getFullName();
    if (name == null || name.isBlank()) {
      return account.getEmail();
    }
    return name.length() > LONGEST_NAME ? name.substring(0, LONGEST_NAME) : name;
  }

  private static ResponseEntity<Void> failed(String reason) {
    log.warn("Sign-in failed: {}", reason);
    return goTo(FAILED);
  }

  /** Addresses in this app stay without the site's name, which the app does not see online. */
  private static ResponseEntity<Void> goTo(String address) {
    return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, address).build();
  }
}
