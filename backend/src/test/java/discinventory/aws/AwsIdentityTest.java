package discinventory.aws;

import static org.assertj.core.api.Assertions.assertThat;

import discinventory.testing.StubWebServer;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.exception.SdkException;

/** Uses made-up AWS keys only, handed out by a server on this computer as Lambda would. */
class AwsIdentityTest {

  private static final String KEYS =
      """
      {"AccessKeyId": "FROMLAMBDA", "SecretAccessKey": "example-secret", "Token": "example-token",
       "Expiration": "2099-01-01T00:00:00Z"}
      """;

  private final Map<String, String> usual = new HashMap<>();

  private void set(String property, String value) {
    usual.put(property, System.getProperty(property));
    System.setProperty(property, value);
  }

  @AfterEach
  void putBack() {
    usual.forEach((property, value) -> {
      if (value == null) {
        System.clearProperty(property);
      } else {
        System.setProperty(property, value);
      }
    });
  }

  @Test
  void onlineItComesFromTheAddressLambdaGivesACopyStartedBySnapStart() throws Exception {
    try (StubWebServer lambda = new StubWebServer(200, "application/json", KEYS)) {
      set("aws.containerCredentialsFullUri", lambda.address() + "/credentials");

      assertThat(AwsIdentity.inLambda().resolveCredentials().accessKeyId()).isEqualTo("FROMLAMBDA");
      // Asked again each time, so nothing from before a copy was saved can be used after it.
      AwsIdentity.inLambda().resolveCredentials();
      assertThat(lambda.bodies()).hasSize(2);
    }
  }

  @Test
  void onTheOwnersComputerThatAddressIsNeverAsked() throws Exception {
    try (StubWebServer lambda = new StubWebServer(200, "application/json", KEYS)) {
      set("aws.containerCredentialsFullUri", lambda.address() + "/credentials");
      // Files that do not exist, so that the owner's own sign-in is not touched.
      set("aws.configFile", "target/no-such-file");
      set("aws.sharedCredentialsFile", "target/no-such-file");

      try {
        AwsIdentity.onThisComputer().resolveCredentials();
      } catch (SdkException e) {
        assertThat(e).hasMessageContaining("Unable to load credentials");
      }

      assertThat(lambda.bodies()).isEmpty();
    }
  }
}
