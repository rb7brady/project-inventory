package discinventory.database;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Describes failures for the log without the account, the address or a token. The database driver
 * and the AWS library both put some of these in their messages.
 */
public final class LogCleaner {

  private static final int MOST_CAUSES = 10;

  private record Replacement(Pattern find, String with) {}

  private final List<Replacement> replacements = new CopyOnWriteArrayList<>();
  private final Set<String> hidden = ConcurrentHashMap.newKeySet();

  public LogCleaner(DatabaseSettings settings) {
    // A token starts with the address, so tokens go first.
    replacements.add(new Replacement(Pattern.compile("\\S*X-Amz-\\S*"), "[token]"));
    replacements.add(new Replacement(Pattern.compile("arn:[^\\s`'\",)]+"), "[AWS account]"));
    hide(settings.password(), "[password]");
    hide(settings.host(), "[address]");
    hide(settings.user(), "[account]");
    replacements.add(new Replacement(Pattern.compile("\\b\\d{12}\\b"), "[AWS account]"));
  }

  /** Keeps one more value out of the log from now on. */
  public void hide(String value, String with) {
    if (value != null && !value.isBlank() && hidden.add(value)) {
      // Whole words only: the account "postgres" must not change "org.postgresql".
      Pattern find =
          Pattern.compile(
              "(?<![\\w])" + Pattern.quote(value) + "(?![\\w])", Pattern.CASE_INSENSITIVE);
      replacements.add(new Replacement(find, with));
    }
  }

  public String clean(String text) {
    String cleaned = text;
    for (Replacement replacement : replacements) {
      cleaned =
          replacement
              .find()
              .matcher(cleaned)
              .replaceAll(Matcher.quoteReplacement(replacement.with()));
    }
    return cleaned;
  }

  /** One line: the failure and what caused it. */
  public String summary(Throwable failure) {
    List<String> parts = new ArrayList<>();
    Throwable current = clearestCause(failure);
    while (current != null && parts.size() < MOST_CAUSES) {
      String code =
          current instanceof SQLException sql && sql.getSQLState() != null
              ? " [" + sql.getSQLState() + "]"
              : "";
      parts.add(current.getClass().getSimpleName() + code + ": " + current.getMessage());
      current = current.getCause();
    }
    return clean(String.join(" <- ", parts)).replaceAll("\\s+", " ");
  }

  /** Our own description of a failed connection says it all, without what was wrapped around it. */
  private static Throwable clearestCause(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof DatabaseUnavailableException) {
        return cause;
      }
    }
    return failure;
  }

  /** Everything, including where it happened. */
  public String fullDetail(Throwable failure) {
    StringWriter text = new StringWriter();
    failure.printStackTrace(new PrintWriter(text));
    return clean(text.toString());
  }
}
