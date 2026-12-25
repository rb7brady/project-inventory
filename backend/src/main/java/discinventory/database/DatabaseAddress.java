package discinventory.database;

/** Says where the database is. Online this is a private setting, known only while the app runs. */
@FunctionalInterface
public interface DatabaseAddress {

  String databaseHost();
}
