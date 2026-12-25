package discinventory.web;

import jakarta.servlet.ServletException;

/** The browser says that another website made this request. */
class OtherSiteException extends ServletException {

  private static final long serialVersionUID = 1L;

  OtherSiteException() {
    super("Another website made this request.");
  }
}
