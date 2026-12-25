package discinventory.release;

import discinventory.database.DatabaseConnector;
import discinventory.settings.LiveSettings;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Answers Lambda itself, never the web: the steps around saving a copy of the started app, and the
 * self-check that a release runs. It exists only online. A web request for one of these addresses
 * goes on to the ordinary rules, which refuse it.
 *
 * <p>The Lambda Web Adapter tells them apart. It puts a description of every web request in a
 * header, replacing whatever the sender wrote there. For a direct run that description is empty,
 * and its own steps have no such header at all.
 */
@Component
@Profile("live")
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
class DirectRuns extends OncePerRequestFilter {

  // Named in infra/app.yaml, where the adapter is told about them.
  static final String BEFORE_COPY = "/internal/before-copy";
  static final String AFTER_COPY = "/internal/after-copy";
  static final String SELF_CHECK = "/internal/self-check";

  static final String WEB_REQUEST = "x-amzn-request-context";
  static final String NO_WEB_REQUEST = "null";

  private static final Logger log = LoggerFactory.getLogger(DirectRuns.class);

  private final SelfCheck selfCheck;
  private final LiveSettings settings;
  private final DatabaseConnector database;
  private final JsonMapper json;

  DirectRuns(
      SelfCheck selfCheck, LiveSettings settings, DatabaseConnector database, JsonMapper json) {
    this.selfCheck = selfCheck;
    this.settings = settings;
    this.database = database;
    this.json = json;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String address = request.getMethod().equals("POST") ? request.getRequestURI() : "";
    String description = request.getHeader(WEB_REQUEST);
    if (address.equals(SELF_CHECK) && NO_WEB_REQUEST.equals(description)) {
      runSelfCheck(response);
    } else if (address.equals(BEFORE_COPY) && description == null) {
      beforeCopy(response);
    } else if (address.equals(AFTER_COPY) && description == null) {
      settings.startReading();
      response.setStatus(HttpStatus.NO_CONTENT.value());
    } else {
      chain.doFilter(request, response);
    }
  }

  /** The copy is used many times, so it must hold no secret and no open connection. */
  private void beforeCopy(HttpServletResponse response) {
    boolean isClean = !settings.areHeld() && !database.isAnyOpen();
    if (!isClean) {
      log.error("No copy may be saved: a secret or a database connection is still held.");
    }
    response.setStatus(
        (isClean ? HttpStatus.NO_CONTENT : HttpStatus.INTERNAL_SERVER_ERROR).value());
  }

  /** The release sees only the text of the answer, so the text says how it went. */
  private void runSelfCheck(HttpServletResponse response) throws IOException {
    Optional<String> problem = selfCheck.problem();
    Map<String, String> answer = new LinkedHashMap<>();
    answer.put("status", problem.isEmpty() ? "ok" : "failed");
    problem.ifPresent(text -> {
      answer.put("problem", text);
      log.warn("The self-check failed: {}", text);
    });
    response.setStatus(
        (problem.isEmpty() ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).value());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.getOutputStream().write(json.writeValueAsBytes(answer));
  }
}
