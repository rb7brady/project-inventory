package discinventory.testing;

import org.springframework.jdbc.core.JdbcTemplate;

/** Adds made-up rows through an ordinary connection, and removes them again. */
public final class SampleDiscs {

  private static final JdbcTemplate SQL = TestDatabase.sql();

  private SampleDiscs() {}

  public static int manufacturer(String name) {
    return SQL.queryForObject(
        "insert into manufacturer (name) values (?) returning id", Integer.class, name);
  }

  public static int mold(String name, Integer manufacturerId) {
    return SQL.queryForObject(
        "insert into mold (name, manufacturer_id) values (?, ?) returning id",
        Integer.class,
        name,
        manufacturerId);
  }

  public static int disc(Integer moldId, String plastic, Integer weight, String key) {
    return SQL.queryForObject(
        "insert into disc (mold_id, plastic, weight, disc_key) values (?, ?, ?, ?) returning id",
        Integer.class,
        moldId,
        plastic,
        weight,
        key);
  }

  /** Discs with the same mold, and keys K-001, K-002 and so on. */
  public static void many(int moldId, int count) {
    SQL.update(
        "insert into disc (mold_id, plastic, weight, disc_key)"
            + " select ?, 'Sample', 170, 'K-' || lpad(n::text, 3, '0')"
            + " from generate_series(1, ?) n",
        moldId,
        count);
  }

  public static void removeAll() {
    SQL.update("delete from disc");
    SQL.update("delete from mold");
    SQL.update("delete from manufacturer");
  }
}
