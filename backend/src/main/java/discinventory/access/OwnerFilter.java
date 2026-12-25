package discinventory.access;

import discinventory.settings.LiveSettings;
import discinventory.settings.SettingsUnavailableException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Reads the sign-in cookie, and says who asks and whether that is the owner. It only finds out;
 * AccessRules decides what each may do. Nothing here touches the database.
 */
class OwnerFilter extends OncePerRequestFilter {

  static final GrantedAuthority OWNER = new SimpleGrantedAuthority("OWNER");

  private final AccessCookies cookies;
  private final LiveSettings settings;
  private final OpenAddresses open;
  private final Clock clock;
  private final HandlerExceptionResolver errors;

  OwnerFilter(
      AccessCookies cookies,
      LiveSettings settings,
      OpenAddresses open,
      Clock clock,
      HandlerExceptionResolver errors) {
    this.cookies = cookies;
    this.settings = settings;
    this.open = open;
    this.clock = clock;
    this.errors = errors;
  }

  /** The open addresses read the cookie themselves, if they need it. */
  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return open.isOpen(request);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    try {
      Optional<SignIn> signIn = cookies.signIn(request);
      if (signIn.isPresent()) {
        remember(signIn.get(), request, response);
      }
    } catch (SettingsUnavailableException e) {
      errors.resolveException(request, response, null, e);
      return;
    }
    chain.doFilter(request, response);
  }

  private void remember(SignIn signIn, HttpServletRequest request, HttpServletResponse response) {
    // The owner's address is compared each time, because the setting may have changed since.
    boolean isOwner = settings.current().isOwner(signIn.email());
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated(
            signIn, null, isOwner ? List.of(OWNER) : List.of()));
    SecurityContextHolder.setContext(context);

    Instant now = clock.instant();
    boolean isSigningOut = request.getRequestURI().equals(SessionController.SIGN_OUT);
    if (isOwner && !isSigningOut && signIn.isDueForRenewal(now)) {
      cookies.save(signIn.renewed(now), response);
    }
  }
}
