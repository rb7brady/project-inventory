package discinventory.discoverview;

import discinventory.web.InvalidRequestException;
import discinventory.web.Problem.FieldError;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class DiscListController {

  private static final int LARGEST_PAGE = 100;

  private final DiscListReader reader;

  DiscListController(DiscListReader reader) {
    this.reader = reader;
  }

  // Taken as text, so that both can be checked and reported together.
  @GetMapping("/api/discs")
  DiscPage discs(
      @RequestParam(defaultValue = "0") String page,
      @RequestParam(defaultValue = "50") String size) {
    OptionalInt pageNumber = wholeNumber(page, 0, Integer.MAX_VALUE);
    OptionalInt pageSize = wholeNumber(size, 1, LARGEST_PAGE);
    List<FieldError> errors = new ArrayList<>();
    if (pageNumber.isEmpty()) {
      errors.add(new FieldError("page", "The page must be a whole number, 0 or more."));
    }
    if (pageSize.isEmpty()) {
      errors.add(new FieldError("size", "The size must be a whole number from 1 to 100."));
    }
    if (!errors.isEmpty()) {
      throw new InvalidRequestException(errors);
    }
    return reader.read(pageNumber.getAsInt(), pageSize.getAsInt());
  }

  private static OptionalInt wholeNumber(String text, int smallest, int largest) {
    try {
      int number = Integer.parseInt(text);
      return number >= smallest && number <= largest ? OptionalInt.of(number) : OptionalInt.empty();
    } catch (NumberFormatException e) {
      return OptionalInt.empty();
    }
  }
}
