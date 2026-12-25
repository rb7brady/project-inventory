package discinventory.access;

import java.util.Locale;
import java.util.regex.Pattern;

/** The page to go back to after signing in. It can never lead to another site. */
final class ReturnAddress {

  static final String FIRST_PAGE = "/";

  private static final int LONGEST = 500;

  // One slash, then neither a slash nor a backslash: browsers take both as the start of a site's
  // name. After that, only ordinary visible characters.
  private static final Pattern PAGE = Pattern.compile("/([!-.0-\\[\\]-~][!-\\[\\]-~]*)?");
  // Browsers also understand dots that step up a folder, so /./api would lead to /api.
  private static final Pattern STEPS = Pattern.compile("/(\\.|%2e)", Pattern.CASE_INSENSITIVE);

  private ReturnAddress() {}

  /** The address if it is a page inside this app, otherwise the first page. */
  static String safe(String wanted) {
    if (wanted == null
        || wanted.length() > LONGEST
        || !PAGE.matcher(wanted).matches()
        || STEPS.matcher(wanted).find()
        || wanted.toLowerCase(Locale.ROOT).startsWith("/api")) {
      return FIRST_PAGE;
    }
    return wanted;
  }
}
