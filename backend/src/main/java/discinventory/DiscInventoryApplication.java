package discinventory;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.error.ErrorMvcAutoConfiguration;

// Spring's own error page has another shape than the one the screens expect; see ErrorAnswers.
// Spring would also make up an account with a password, but Google is the only way in.
@SpringBootApplication(
    exclude = {ErrorMvcAutoConfiguration.class, UserDetailsServiceAutoConfiguration.class})
@ConfigurationPropertiesScan
public class DiscInventoryApplication {

  public static void main(String[] args) {
    SpringApplication.run(DiscInventoryApplication.class, args);
  }
}
