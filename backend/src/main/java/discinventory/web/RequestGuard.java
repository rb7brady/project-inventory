package discinventory.web;

import discinventory.AppProfile;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Turns away what can never be right, before anything else looks at it: requests for another
 * address, requests that another website makes, and changes, except signing out.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 3)
class RequestGuard extends OncePerRequestFilter {

  private static final List<String> READS = List.of("GET", "HEAD");
  private static final String SIGN_OUT = "/api/sign-out";

  /** Browsers add this to every request, and pages cannot change it. */
  private static final String WHO_ASKS = "Sec-Fetch-Site";

  private static final Set<String> THIS_APP_OR_A_PERSON = Set.of("same-origin", "none");

  /** Another site may lead here: to start signing in, and back from Google. */
  private static final Set<String> REACHED_FROM_OTHER_SITES =
      Set.of("/api/sign-in", "/api/sign-in/return");

  private final Set<String> allowedHosts;
  private final boolean online;
  private final PageFiles pages;

  RequestGuard(WebSettings settings, Environment environment, PageFiles pages) {
    this.allowedHosts =
        settings.allowedHosts().stream()
            .map(host -> host.toLowerCase(Locale.ROOT))
            .collect(Collectors.toUnmodifiableSet());
    this.online = AppProfile.of(environment) == AppProfile.LIVE;
    this.pages = pages;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    if (!online && !isForThisApp(request)) {
      throw new InvalidRequestException("The request was for an address this app does not answer.");
    }
    if (isMadeByAnotherSite(request)) {
      throw new OtherSiteException();
    }
    if (!READS.contains(request.getMethod()) && !isSignOut(request)) {
      throw new HttpRequestMethodNotSupportedException(request.getMethod(), READS);
    }
    chain.doFilter(request, response);
  }

  /**
   * Stops a website that points its own name at this computer from reading the owner's data through
   * their browser. Online the app never sees the real address, and only CloudFront can reach it.
   */
  private boolean isForThisApp(HttpServletRequest request) {
    String host = request.getHeader(HttpHeaders.HOST);
    return host != null && allowedHosts.contains(host.toLowerCase(Locale.ROOT));
  }

  private boolean isMadeByAnotherSite(HttpServletRequest request) {
    String who = request.getHeader(WHO_ASKS);
    boolean mayComeFromAnywhere =
        request.getMethod().equals("GET")
                && REACHED_FROM_OTHER_SITES.contains(request.getRequestURI())
            || pages.isPageFile(request);
    return who != null && !THIS_APP_OR_A_PERSON.contains(who) && !mayComeFromAnywhere;
  }

  private static boolean isSignOut(HttpServletRequest request) {
    return request.getMethod().equals("POST") && request.getRequestURI().equals(SIGN_OUT);
  }
}
