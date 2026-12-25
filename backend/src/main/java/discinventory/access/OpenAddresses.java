package discinventory.access;

import discinventory.web.PageFiles;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * The only addresses that need no sign-in. They must be spelled exactly like this; every other
 * address, whether it exists or not, needs the owner.
 */
@Component
public class OpenAddresses {

  static final String SIGN_IN = "/api/sign-in";
  static final String RETURN = "/api/sign-in/return";
  static final String SESSION = "/api/session";
  static final String HEALTH = "/api/health";

  private static final Set<String> OPEN = Set.of(SIGN_IN, RETURN, SESSION, HEALTH);

  private final PageFiles pages;

  OpenAddresses(PageFiles pages) {
    this.pages = pages;
  }

  boolean isOpen(HttpServletRequest request) {
    return request.getMethod().equals("GET") && OPEN.contains(request.getRequestURI())
        || pages.isPageFile(request);
  }
}
