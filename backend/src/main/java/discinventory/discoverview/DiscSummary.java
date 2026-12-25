package discinventory.discoverview;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One row of the disc list. Anything missing is left out of the answer. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DiscSummary(
    Integer id, String mold, String manufacturer, String plastic, Integer weight, String discKey) {

  public DiscSummary {
    mold = blankAsMissing(mold);
    manufacturer = blankAsMissing(manufacturer);
    plastic = blankAsMissing(plastic);
    discKey = blankAsMissing(discKey);
  }

  private static String blankAsMissing(String value) {
    return value == null || value.isBlank() ? null : value;
  }
}
