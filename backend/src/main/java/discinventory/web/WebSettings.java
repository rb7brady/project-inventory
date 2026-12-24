package discinventory.web;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Which addresses the app answers to.
 *
 * @param allowedHosts names and ports, such as localhost:8080
 * @param extraAllowedHosts more of the same, for a test that uses another name
 */
@ConfigurationProperties("web")
record WebSettings(
    @DefaultValue List<String> allowedHosts, @DefaultValue List<String> extraAllowedHosts) {

  Set<String> everyAllowedHost() {
    Set<String> hosts = new HashSet<>();
    allowedHosts.forEach(host -> hosts.add(host.toLowerCase(Locale.ROOT)));
    extraAllowedHosts.forEach(host -> hosts.add(host.toLowerCase(Locale.ROOT)));
    return hosts;
  }
}
