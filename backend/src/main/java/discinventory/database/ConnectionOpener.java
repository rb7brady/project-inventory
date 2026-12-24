package discinventory.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;

/** Makes a single try at opening a connection. */
@FunctionalInterface
interface ConnectionOpener {

  Connection open(String password, Duration limit) throws SQLException;
}
