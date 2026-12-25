package discinventory.web;

import java.util.List;

/** Something in the request is not allowed. The messages are shown to the owner. */
public class InvalidRequestException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final transient List<Problem.FieldError> errors;

  public InvalidRequestException(List<Problem.FieldError> errors) {
    super("Not allowed: " + errors.stream().map(Problem.FieldError::field).toList());
    this.errors = List.copyOf(errors);
  }

  /** For a request that is refused as a whole. The reason goes to the log only. */
  InvalidRequestException(String reason) {
    super(reason);
    this.errors = List.of();
  }

  public List<Problem.FieldError> errors() {
    return errors;
  }
}
