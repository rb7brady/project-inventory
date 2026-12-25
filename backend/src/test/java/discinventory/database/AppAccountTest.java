package discinventory.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import discinventory.testing.SampleDiscs;
import discinventory.testing.TestDatabase;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/** What migration V6 lets the app's own database account do. */
class AppAccountTest {

  // PostgreSQL's code for "not allowed".
  private static final String NOT_ALLOWED = "42501";
  private static final Path MIGRATION =
      Path.of("..", "db", "migrations", "V6__create_app_account.sql");

  private final JdbcTemplate app = TestDatabase.sqlAsApp();

  @AfterEach
  void removeSamples() {
    TestDatabase.sql().execute("delete from throw");
    SampleDiscs.removeAll();
    TestDatabase.sql().execute("drop table if exists added_later");
  }

  @Test
  void itReadsAddsChangesAndDeletesRowsInEveryTable() {
    app.update("insert into manufacturer (name) values ('Example Discs')");
    app.update("insert into mold (name) values ('Trail')");
    app.update("insert into disc (disc_key) values ('F-175-Bu')");
    app.update(
        "insert into throw (recorded_name, recorded_datetime, hand, feet)"
            + " values ('Sam Example', now(), 'right', 300)");
    app.update(
        "insert into disc_image (disc_id, s3_key, content_type)"
            + " select id, 'example.jpg', 'image/jpeg' from disc");

    for (String change :
        new String[] {
          "disc_image set sort_order = 1",
          "throw set feet = 310",
          "disc set weight = 175",
          "mold set speed = 9",
          "manufacturer set mnemonic = 'EX'"
        }) {
      String table = change.substring(0, change.indexOf(' '));
      assertThat(app.queryForObject("select count(*) from " + table, Integer.class)).isEqualTo(1);
      assertThat(app.update("update " + change)).as(change).isEqualTo(1);
      assertThat(app.update("delete from " + table)).as(table).isEqualTo(1);
    }
  }

  @Test
  void itCanUseATableAddedByALaterMigration() {
    TestDatabase.sql().execute("create table added_later (id serial primary key, name varchar)");

    app.update("insert into added_later (name) values ('new')");
    app.update("update added_later set name = 'changed'");

    assertThat(app.queryForObject("select name from added_later", String.class))
        .isEqualTo("changed");
    assertThat(app.update("delete from added_later")).isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "select * from flyway_schema_history",
        "delete from flyway_schema_history",
        "alter table disc add column extra varchar",
        "drop table disc",
        "truncate disc",
        "create table mine (id integer)",
        "create role another_account",
        "create database another_database",
        "alter role inventory_app superuser",
        "select * from pg_authid"
      })
  void itIsRefusedEverythingElse(String statement) {
    assertThatThrownBy(() -> app.execute(statement))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .isInstanceOfSatisfying(
            SQLException.class,
            refused -> assertThat(refused.getSQLState()).isEqualTo(NOT_ALLOWED));
  }

  @Test
  void theMigrationWorksWithoutAwsSignIn() {
    assertThat(
            TestDatabase.sql()
                .queryForObject(
                    "select count(*) from pg_auth_members"
                        + " where member = 'inventory_app'::regrole",
                    Integer.class))
        .isZero();
  }

  @Test
  void theMigrationTurnsOnAwsSignInWhereThereIsSuchAThing() throws Exception {
    // Everything here is undone at the end, so the other tests keep their account.
    try (Connection connection = TestDatabase.ordinaryConnection();
        Statement sql = connection.createStatement()) {
      connection.setAutoCommit(false);
      sql.execute("drop owned by inventory_app");
      sql.execute("drop role inventory_app");
      sql.execute("create role rds_iam");

      sql.execute(Files.readString(MIGRATION));

      try (ResultSet granted =
          sql.executeQuery("select pg_has_role('inventory_app', 'rds_iam', 'member')")) {
        granted.next();
        assertThat(granted.getBoolean(1)).isTrue();
      }
      connection.rollback();
    }
  }
}
