package discinventory.web;

import discinventory.database.DatabaseFailures;
import discinventory.database.LogCleaner;
import discinventory.settings.SettingsUnavailableException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.util.DisconnectedClientHelper;

/** The one place that turns every failure into an answer, and logs it. */
@RestControllerAdvice
class ErrorAnswers {

  private static final Logger log = LoggerFactory.getLogger(ErrorAnswers.class);

  private final LogCleaner cleaner;

  ErrorAnswers(LogCleaner cleaner) {
    this.cleaner = cleaner;
  }

  @ExceptionHandler
  ResponseEntity<Problem> answer(Exception failure, HttpServletRequest request) {
    // A lost database connection can look like a browser that left, so it is ruled out first.
    if (!DatabaseFailures.isUnavailable(failure)
        && DisconnectedClientHelper.isClientDisconnectedException(failure)) {
      log.info("{} {} was given up by the browser", request.getMethod(), request.getRequestURI());
      return null;
    }
    Problem problem = problemFor(failure);
    if (problem.status() == HttpStatus.INTERNAL_SERVER_ERROR.value()) {
      log.error(
          "{} {} failed: {} {}: {}",
          request.getMethod(),
          request.getRequestURI(),
          problem.status(),
          problem.code(),
          cleaner.fullDetail(failure));
    } else {
      log.warn(
          "{} {} failed: {} {}: {}",
          request.getMethod(),
          request.getRequestURI(),
          problem.status(),
          problem.code(),
          // The library's own message repeats the token that was sent.
          failure instanceof CsrfException ? "missing or wrong token" : cleaner.summary(failure));
    }
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
    if (failure instanceof HttpRequestMethodNotSupportedException method) {
      headers.setAllow(method.getSupportedHttpMethods());
    }
    return new ResponseEntity<>(problem, headers, problem.status());
  }

  private static Problem problemFor(Exception failure) {
    if (failure instanceof InvalidRequestException invalid) {
      return invalidRequest(invalid.errors());
    }
    if (failure instanceof NoResourceFoundException) {
      return problem(HttpStatus.NOT_FOUND, "not_found", "There is nothing at this address.");
    }
    if (failure instanceof HttpRequestMethodNotSupportedException) {
      return problem(
          HttpStatus.METHOD_NOT_ALLOWED,
          "method_not_allowed",
          "The app can only show your discs for now, not change anything.");
    }
    if (failure instanceof AuthenticationException) {
      return problem(HttpStatus.UNAUTHORIZED, "not_signed_in", "Sign in to continue.");
    }
    if (failure instanceof CsrfException) {
      return problem(
          HttpStatus.FORBIDDEN,
          "page_token_invalid",
          "This page is out of date. Reload it, then try again.");
    }
    if (failure instanceof AccessDeniedException) {
      return problem(HttpStatus.FORBIDDEN, "not_owner", "This Google account doesn't have access.");
    }
    if (failure instanceof OtherSiteException) {
      return problem(HttpStatus.FORBIDDEN, "not_allowed", "That request isn't allowed.");
    }
    if (failure instanceof RequestRejectedException) {
      return invalidRequest(List.of());
    }
    if (hasCause(failure, SettingsUnavailableException.class)) {
      return problem(
          HttpStatus.SERVICE_UNAVAILABLE,
          "sign_in_unavailable",
          "Signing in isn't possible right now. Try again in a moment.");
    }
    if (DatabaseFailures.isUnavailable(failure)) {
      return problem(
          HttpStatus.SERVICE_UNAVAILABLE,
          "database_unavailable",
          "Your discs can't be reached right now. Try again in a moment.");
    }
    if (failure instanceof ErrorResponse refused && refused.getStatusCode().is4xxClientError()) {
      return invalidRequest(List.of());
    }
    return problem(
        HttpStatus.INTERNAL_SERVER_ERROR, "unexpected_error", "Something went wrong. Try again.");
  }

  private static boolean hasCause(Throwable failure, Class<? extends Throwable> kind) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (kind.isInstance(cause)) {
        return true;
      }
    }
    return false;
  }

  private static Problem invalidRequest(List<Problem.FieldError> errors) {
    return new Problem(
        HttpStatus.BAD_REQUEST.value(), "invalid_request", "That request isn't allowed.", errors);
  }

  private static Problem problem(HttpStatus status, String code, String title) {
    return new Problem(status.value(), code, title, List.of());
  }
}
