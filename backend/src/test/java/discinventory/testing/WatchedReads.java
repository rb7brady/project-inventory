package discinventory.testing;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.hibernate.resource.jdbc.spi.StatementInspector;

/** Sees each statement just before it goes to the database, and can do something first. */
public final class WatchedReads implements StatementInspector {

  private static final long serialVersionUID = 1L;
  private static final List<String> STATEMENTS = new CopyOnWriteArrayList<>();
  private static final Runnable NOTHING = () -> {};
  private static volatile Runnable beforeSecond = NOTHING;

  public static void restart() {
    STATEMENTS.clear();
    beforeSecond = NOTHING;
  }

  public static void beforeTheSecond(Runnable action) {
    beforeSecond = action;
  }

  public static List<String> statements() {
    return List.copyOf(STATEMENTS);
  }

  @Override
  public String inspect(String sql) {
    STATEMENTS.add(sql);
    if (STATEMENTS.size() == 2) {
      beforeSecond.run();
    }
    return sql;
  }
}
