package discinventory;

import static org.assertj.core.api.Assertions.assertThat;

import discinventory.testing.TestDatabase;
import org.junit.jupiter.api.Test;

class SchemaTest {

  @Test
  void theProjectsMigrationsCreateTheTables() {
    assertThat(
            TestDatabase.sql()
                .queryForList(
                    "select table_name from information_schema.tables where table_schema = 'public'",
                    String.class))
        .contains("manufacturer", "mold", "disc");
  }
}
