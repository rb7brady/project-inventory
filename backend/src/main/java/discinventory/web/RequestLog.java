package discinventory.web;

import discinventory.timing.RequestDeadline;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.HandlerMapping;

/** Gives each request a short ID, found in its log lines and in its answer, and logs its time. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class RequestLog extends OncePerRequestFilter {

  static final String HEADER = "X-Request-Id";
  // Named in logging.pattern.correlation.
  private static final String LOG_FIELD = "requestId";
  private static final int ID_LENGTH = 8;

  private static final Logger log = LoggerFactory.getLogger(RequestLog.class);

  private final HandlerExceptionResolver errors;

  RequestLog(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors) {
    this.errors = errors;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    long started = System.nanoTime();
    String id = UUID.randomUUID().toString().substring(0, ID_LENGTH);
    MDC.put(LOG_FIELD, id);
    response.setHeader(HEADER, id);
    RequestDeadline.start();
    try {
      try {
        chain.doFilter(request, response);
      } catch (InvalidRequestException | IOException | ServletException e) {
        // Refused before reaching a controller. ErrorAnswers handles these too.
        if (response.isCommitted() || errors.resolveException(request, response, null, e) == null) {
          throw e;
        }
      }
      if (response.getStatus() >= HttpStatus.BAD_REQUEST.value()
          || request.getRequestURI().startsWith("/api/")) {
        long millis = Duration.ofNanos(System.nanoTime() - started).toMillis();
        String address = addressPattern(request);
        // The last three are fields of their own in the live app's log.
        log.atInfo()
            .addKeyValue("address", address)
            .addKeyValue("status", response.getStatus())
            .addKeyValue("millis", millis)
            .log(
                "{} {} answered {} in {} ms",
                request.getMethod(),
                address,
                response.getStatus(),
                millis);
      }
    } finally {
      RequestDeadline.clear();
      MDC.remove(LOG_FIELD);
    }
  }

  /** Such as /api/discs/{id}, or the address itself if nothing answers there. */
  private static String addressPattern(HttpServletRequest request) {
    Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    return pattern == null || pattern.equals("/**") ? request.getRequestURI() : pattern.toString();
  }
}
