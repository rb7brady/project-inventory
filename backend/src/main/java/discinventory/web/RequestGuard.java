package discinventory.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Lets in only reads, and only for the app's own addresses. The address check stops a website that
 * points its own name at this computer from reading the owner's data through their browser.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class RequestGuard extends OncePerRequestFilter {

  private static final List<String> READS = List.of("GET", "HEAD");

  private final Set<String> allowedHosts;

  RequestGuard(WebSettings settings) {
    this.allowedHosts = settings.everyAllowedHost();
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String host = request.getHeader(HttpHeaders.HOST);
    if (host == null || !allowedHosts.contains(host.toLowerCase(Locale.ROOT))) {
      throw new InvalidRequestException("The request was for an address this app does not answer.");
    }
    if (!READS.contains(request.getMethod())) {
      throw new HttpRequestMethodNotSupportedException(request.getMethod(), READS);
    }
    chain.doFilter(request, response);
  }
}
