package discinventory.database;

import java.time.Duration;

/** Supplies what to sign in to the database with. */
@FunctionalInterface
interface PasswordSource {

  /** Called again for every try. Gives up when the limit is reached. */
  String next(Duration limit) throws DatabaseUnavailableException;
}
