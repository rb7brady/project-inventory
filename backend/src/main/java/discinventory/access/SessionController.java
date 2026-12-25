package discinventory.access;

import discinventory.settings.LiveSettings;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Who is signed in, signing out, and whether the app is running. */
@RestController
class SessionController {

  static final String SIGN_OUT = "/api/sign-out";

  private static final Logger log = LoggerFactory.getLogger(SessionController.class);

  /** What the screens may know about the owner. */
  record SignedIn(String name, String email) {}

  /** The usual shape of a problem, and the account it is about. */
  record NoAccess(int status, String code, String title, String email) {}

  private final AccessCookies cookies;
  private final LiveSettings settings;
  private final CookieCsrfTokenRepository pageTokens;

  SessionController(
      AccessCookies cookies, LiveSettings settings, CookieCsrfTokenRepository pageTokens) {
    this.cookies = cookies;
    this.settings = settings;
    this.pageTokens = pageTokens;
  }

  /** Open to anyone, so it checks the cookie itself. Always gives a new page token. */
  @GetMapping(OpenAddresses.SESSION)
  ResponseEntity<Object> session(HttpServletRequest request, HttpServletResponse response) {
    pageTokens.saveToken(pageTokens.generateToken(request), request, response);
    if (!cookies.hasSignInOrRefusal(request)) {
      throw new InsufficientAuthenticationException("Nobody is signed in.");
    }
    Optional<SignIn> signIn = cookies.signIn(request);
    if (signIn.isPresent()) {
      return settings.current().isOwner(signIn.get().email())
          ? ResponseEntity.ok(new SignedIn(signIn.get().name(), signIn.get().email()))
          : noAccess(signIn.get().email());
    }
    Optional<RefusedAccount> refused = cookies.refused(request);
    cookies.removeRefused(response);
    if (refused.isPresent()) {
      return noAccess(refused.get().email());
    }
    throw new InsufficientAuthenticationException("The sign-in has ended.");
  }

  private static ResponseEntity<Object> noAccess(String email) {
    HttpStatus status = HttpStatus.FORBIDDEN;
    return ResponseEntity.status(status)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(
            new NoAccess(
                status.value(), "not_owner", "This Google account doesn't have access.", email));
  }

  /** Removes the sign-in from this device only. */
  @PostMapping(SIGN_OUT)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void signOut(HttpServletResponse response) {
    cookies.removeSignIn(response);
    log.info("Signed out");
  }

  /** Never contacts the database, which would wake it. */
  @GetMapping(OpenAddresses.HEALTH)
  Map<String, String> health() {
    return Map.of("status", "ok");
  }
}
