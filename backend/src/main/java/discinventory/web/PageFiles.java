package discinventory.web;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * The built front end, which holds no data. The app gives it out only on the owner's computer and
 * in tests; online CloudFront does.
 */
@Configuration
public class PageFiles implements WebMvcConfigurer {

  /** The screens' own addresses. Each one opens the same page. */
  private static final Set<String> SCREENS = Set.of("/", "/sign-in", "/no-access");

  private static final List<String> READS = List.of("GET", "HEAD");
  private static final Pattern FILE = Pattern.compile("/[A-Za-z0-9_-]+(\\.[A-Za-z0-9_-]+)+");

  private final Path folder;

  PageFiles(WebSettings settings) {
    String name = settings.frontendFolder();
    folder = name == null || name.isBlank() ? null : Path.of(name);
  }

  /** Whether this asks for a screen, or for a file that is really there. */
  public boolean isPageFile(HttpServletRequest request) {
    String address = request.getRequestURI();
    return folder != null
        && READS.contains(request.getMethod())
        && (SCREENS.contains(address)
            || FILE.matcher(address).matches()
                && Files.isRegularFile(folder.resolve(address.substring(1))));
  }

  @Override
  public void addViewControllers(ViewControllerRegistry registry) {
    if (folder != null) {
      SCREENS.forEach(
          screen -> registry.addViewController(screen).setViewName("forward:/index.html"));
    }
  }
}
