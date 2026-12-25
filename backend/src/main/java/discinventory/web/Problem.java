package discinventory.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * What the screen receives when a request fails.
 *
 * @param code a fixed name the screens can rely on
 * @param title a plain sentence for the owner
 * @param errors what is wrong with each field, or nothing
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record Problem(int status, String code, String title, List<FieldError> errors) {

  /** What is wrong with one field. */
  public record FieldError(String field, String message) {}
}
