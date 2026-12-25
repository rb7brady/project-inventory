package discinventory.testing;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

/**
 * Runs the whole app on a free port, against the throwaway database, with a stand-in for Google and
 * nothing else.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
@ContextConfiguration(initializers = AppTest.Settings.class)
@Import(AppTest.Time.class)
public @interface AppTest {

  /** Put ahead of every other source, so nothing set on this computer can take their place. */
  class Settings implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext context) {
      List<String> values =
          new ArrayList<>(
              List.of(
                  "database.host=" + TestDatabase.host(),
                  "database.port=" + TestDatabase.port(),
                  "database.name=" + TestDatabase.name(),
                  "database.user=" + TestDatabase.appUser(),
                  "database.password=" + TestDatabase.appPassword(),
                  "web.frontend-folder=src/test/frontend",
                  "spring.jpa.properties.hibernate.session_factory.statement_inspector="
                      + WatchedReads.class.getName()));
      values.addAll(signInSettings());
      TestPropertyValues.of(values).applyTo(context);
    }

    /** What signing in needs: a made-up owner, a new secret, and the stand-in for Google. */
    public static List<String> signInSettings() {
      List<String> values =
          new ArrayList<>(
              List.of(
                  "sign-in.owner-email=" + TestSettings.OWNER,
                  "sign-in.google-client-id=" + TestSettings.CLIENT_ID,
                  "sign-in.google-client-secret=" + TestSettings.newSecret(),
                  "sign-in.encryption-secret=" + TestSettings.newSecret(),
                  "sign-in.public-address=http://localhost:8080"));
      values.addAll(StandInGoogle.settings());
      return values;
    }
  }

  /** Lets a test move the time. */
  @TestConfiguration
  class Time {

    @Bean
    @Primary
    MovableClock movableClock() {
      return new MovableClock();
    }
  }
}
