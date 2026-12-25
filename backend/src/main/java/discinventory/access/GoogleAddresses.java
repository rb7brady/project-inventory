package discinventory.access;

import discinventory.AppProfile;
import java.util.Objects;
import java.util.stream.Stream;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where a test's stand-in for Google is. Left empty, which is the only way outside a test with a
 * throwaway database, the real addresses built into Spring Security are used.
 */
@ConfigurationProperties("stand-in")
record GoogleAddresses(String issuer, String authorizationUri, String tokenUri, String jwkSetUri) {

  /** Whether any of them is replaced. The app does not start if that is not allowed. */
  boolean areReplaced(AppProfile profile) {
    long replaced =
        Stream.of(issuer, authorizationUri, tokenUri, jwkSetUri).filter(Objects::nonNull).count();
    if (replaced > 0 && profile != AppProfile.LOCAL) {
      throw new IllegalStateException(
          "Only a test may replace Google's addresses. Remove every stand-in setting.");
    }
    if (replaced != 0 && replaced != 4) {
      throw new IllegalStateException("A stand-in for Google needs all four of its addresses.");
    }
    return replaced == 4;
  }
}
