package discinventory.testing;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

/** Runs the whole app on a free port, against the throwaway database and nothing else. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
@ContextConfiguration(initializers = AppTest.Settings.class)
public @interface AppTest {

  /** Put ahead of every other source, so nothing set on this computer can take their place. */
  class Settings implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext context) {
      TestPropertyValues.of(
              "database.host=" + TestDatabase.host(),
              "database.port=" + TestDatabase.port(),
              "database.name=" + TestDatabase.name(),
              "database.user=" + TestDatabase.user(),
              "database.password=" + TestDatabase.password(),
              "web.frontend-folder=src/test/frontend",
              "spring.jpa.properties.hibernate.session_factory.statement_inspector="
                  + WatchedReads.class.getName())
          .applyTo(context);
    }
  }
}
