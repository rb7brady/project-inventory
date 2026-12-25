package discinventory.access;

import discinventory.settings.LiveSettings;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Writes and reads the three locked cookies. */
class AccessCookies {

  private enum Kind {
    SESSION("session"),
    ATTEMPT("attempt"),
    REFUSED("refused");

    private final String label;

    Kind(String label) {
      this.label = label;
    }
  }

  private final LiveSettings settings;
  private final boolean online;
  private final Clock clock;
  private final JsonMapper json;

  /**
   * @param online whether the app is on the internet. There, browsers send these cookies only over
   *     HTTPS and only to this exact address. Elsewhere the app works only at localhost, which has
   *     no HTTPS
   */
  AccessCookies(LiveSettings settings, boolean online, Clock clock, JsonMapper json) {
    this.settings = settings;
    this.online = online;
    this.clock = clock;
    this.json = json;
  }

  boolean isOnline() {
    return online;
  }

  /** Whether there is anything to read, which needs no settings to know. */
  boolean hasSignInOrRefusal(HttpServletRequest request) {
    return find(request, Kind.SESSION).isPresent() || find(request, Kind.REFUSED).isPresent();
  }

  Optional<SignIn> signIn(HttpServletRequest request) {
    Instant now = clock.instant();
    return read(request, Kind.SESSION, SignIn.class).filter(signIn -> !signIn.hasEnded(now));
  }

  void save(SignIn signIn, HttpServletResponse response) {
    write(response, Kind.SESSION, signIn, signIn.timeLeft(clock.instant()));
  }

  void removeSignIn(HttpServletResponse response) {
    remove(response, Kind.SESSION);
  }

  Optional<SignInAttempt> attempt(HttpServletRequest request) {
    Instant now = clock.instant();
    return read(request, Kind.ATTEMPT, SignInAttempt.class)
        .filter(attempt -> !attempt.hasEnded(now));
  }

  void save(SignInAttempt attempt, HttpServletResponse response) {
    write(response, Kind.ATTEMPT, attempt, SignInAttempt.LASTS);
  }

  void removeAttempt(HttpServletResponse response) {
    remove(response, Kind.ATTEMPT);
  }

  Optional<RefusedAccount> refused(HttpServletRequest request) {
    Instant now = clock.instant();
    return read(request, Kind.REFUSED, RefusedAccount.class)
        .filter(refused -> !refused.hasEnded(now));
  }

  void save(RefusedAccount refused, HttpServletResponse response) {
    write(response, Kind.REFUSED, refused, RefusedAccount.LASTS);
  }

  void removeRefused(HttpServletResponse response) {
    remove(response, Kind.REFUSED);
  }

  private <T> Optional<T> read(HttpServletRequest request, Kind kind, Class<T> type) {
    return find(request, kind)
        .flatMap(sealed -> CookieSealer.open(sealed, kind.label, settings.current().key()))
        .flatMap(text -> parse(text, type));
  }

  /** What an older or newer version of the app wrote may no longer fit. */
  private <T> Optional<T> parse(String text, Class<T> type) {
    try {
      return Optional.of(json.readValue(text, type));
    } catch (JacksonException e) {
      return Optional.empty();
    }
  }

  private Optional<String> find(HttpServletRequest request, Kind kind) {
    Cookie[] cookies = request.getCookies();
    if (cookies != null) {
      for (Cookie cookie : cookies) {
        if (cookie.getName().equals(nameOf(kind))) {
          return Optional.of(cookie.getValue());
        }
      }
    }
    return Optional.empty();
  }

  private void write(HttpServletResponse response, Kind kind, Object content, Duration lasts) {
    String text = json.writeValueAsString(content);
    add(response, kind, CookieSealer.seal(text, kind.label, settings.current().key()), lasts);
  }

  private void remove(HttpServletResponse response, Kind kind) {
    add(response, kind, "", Duration.ZERO);
  }

  private void add(HttpServletResponse response, Kind kind, String value, Duration lasts) {
    ResponseCookie cookie =
        ResponseCookie.from(nameOf(kind), value)
            .httpOnly(true)
            .secure(online)
            // Sent when a person follows a link, which the return from Google is.
            .sameSite("Lax")
            .path("/")
            .maxAge(lasts)
            .build();
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
  }

  private String nameOf(Kind kind) {
    return online ? "__Host-" + kind.label : kind.label;
  }
}
