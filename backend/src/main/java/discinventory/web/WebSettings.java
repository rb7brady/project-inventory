package discinventory.web;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Where the app is opened and what it shows.
 *
 * @param allowedHosts names and ports, such as localhost:8080
 * @param frontendFolder the built front end, or nothing online
 */
@ConfigurationProperties("web")
record WebSettings(@DefaultValue List<String> allowedHosts, String frontendFolder) {}
