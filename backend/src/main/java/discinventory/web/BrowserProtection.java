package discinventory.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tells browsers to load nothing from other sites, never to show the app inside another site, and
 * never to keep an answer with data. The list is shared with CloudFront:
 * infra/browser-headers.json.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class BrowserProtection extends OncePerRequestFilter {

  private static final String LIST = "/browser-headers.json";

  private final Map<String, String> headers;
  private final PageFiles pages;

  BrowserProtection(JsonMapper json, PageFiles pages) throws IOException {
    try (InputStream list = BrowserProtection.class.getResourceAsStream(LIST)) {
      if (list == null) {
        throw new IllegalStateException("The list of browser headers was not built into the app.");
      }
      headers = json.readValue(list, new TypeReference<Map<String, String>>() {});
    }
    this.pages = pages;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    headers.forEach(response::setHeader);
    if (!pages.isPageFile(request)) {
      response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }
    chain.doFilter(request, response);
  }
}
