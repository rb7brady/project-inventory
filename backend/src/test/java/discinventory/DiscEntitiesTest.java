package discinventory;

import static org.assertj.core.api.Assertions.assertThat;

import discinventory.catalog.Manufacturer;
import discinventory.catalog.Mold;
import discinventory.inventory.Disc;
import discinventory.testing.SampleDiscs;
import discinventory.testing.TestDatabase;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceConfiguration;
import java.util.function.Function;
import org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class DiscEntitiesTest {

  private static EntityManagerFactory factory;

  @BeforeAll
  static void connect() {
    factory =
        new PersistenceConfiguration("entities")
            .managedClass(Manufacturer.class)
            .managedClass(Mold.class)
            .managedClass(Disc.class)
            .property(
                PersistenceConfiguration.JDBC_URL,
                "jdbc:postgresql://%s:%d/%s"
                    .formatted(TestDatabase.host(), TestDatabase.port(), TestDatabase.name()))
            .property(PersistenceConfiguration.JDBC_USER, TestDatabase.user())
            .property(PersistenceConfiguration.JDBC_PASSWORD, TestDatabase.password())
            .property(
                "hibernate.physical_naming_strategy",
                PhysicalNamingStrategySnakeCaseImpl.class.getName())
            // Fails at once if a table or column is missing or has another type.
            .property("hibernate.hbm2ddl.auto", "validate")
            .createEntityManagerFactory();
  }

  @AfterAll
  static void disconnect() {
    factory.close();
  }

  @AfterEach
  void removeSamples() {
    SampleDiscs.removeAll();
  }

  @Test
  void aDiscLoadsWithItsMoldAndManufacturer() {
    int maker = SampleDiscs.manufacturer("Example Discs");
    int id = SampleDiscs.disc(SampleDiscs.mold("Trail", maker), "Fission", 175, "F-175-Bu");

    String loaded =
        withDisc(
            id,
            disc ->
                String.join(
                    "/",
                    disc.getDiscKey(),
                    disc.getPlastic(),
                    disc.getWeight().toString(),
                    disc.getMold().getName(),
                    disc.getMold().getManufacturer().getName()));

    assertThat(loaded).isEqualTo("F-175-Bu/Fission/175/Trail/Example Discs");
  }

  @Test
  void aDiscWithNothingButAnIdLoads() {
    int id = SampleDiscs.disc(null, null, null, null);

    withDisc(
        id,
        disc -> {
          assertThat(disc.getMold()).isNull();
          assertThat(disc.getDiscKey()).isNull();
          assertThat(disc.getPlastic()).isNull();
          assertThat(disc.getWeight()).isNull();
          return null;
        });
  }

  @Test
  void aMoldWithNoManufacturerLoads() {
    int id = SampleDiscs.disc(SampleDiscs.mold("Crave", null), null, null, null);

    withDisc(
        id,
        disc -> {
          assertThat(disc.getMold().getName()).isEqualTo("Crave");
          assertThat(disc.getMold().getManufacturer()).isNull();
          return null;
        });
  }

  @Test
  void aChangedDiscIsNeverWrittenBack() {
    int id = SampleDiscs.disc(null, "Fission", 175, "F-175-Bu");

    withDisc(
        id,
        disc -> {
          ReflectionTestUtils.setField(disc, "weight", 1);
          return null;
        });

    assertThat(
            TestDatabase.sql()
                .queryForObject("select weight from disc where id = ?", Integer.class, id))
        .isEqualTo(175);
  }

  private static <T> T withDisc(int id, Function<Disc, T> use) {
    return factory.callInTransaction(entities -> use.apply(entities.find(Disc.class, id)));
  }
}
