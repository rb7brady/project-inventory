package discinventory.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentials;
import software.amazon.awssdk.auth.credentials.ProfileCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.profiles.ProfileFile;

/** Uses made-up AWS keys only. Making a token needs no network. */
class TokenSourceTest {

  private static final Duration PLENTY = Duration.ofSeconds(20);
  private static final AwsCredentials MADE_UP =
      AwsBasicCredentials.create("EXAMPLEKEYID", "example-secret");
  private static final DatabaseSettings SETTINGS =
      new DatabaseSettings(
          "db.example.com", 5432, "example_database", "example_user", "us-east-1", null);

  @Test
  void aTokenIsMadeForThisDatabaseAndAccount() throws Exception {
    String token = tokensFrom(() -> MADE_UP).next(PLENTY);

    assertThat(token)
        .startsWith("db.example.com:5432/?")
        .contains("Action=connect", "DBUser=example_user", "us-east-1", "X-Amz-Signature=")
        .doesNotContain("example-secret");
  }

  @Test
  void theSignInIsReadAgainForEveryToken() throws Exception {
    AtomicInteger reads = new AtomicInteger();
    TokenSource tokens =
        tokensFrom(() -> {
          reads.incrementAndGet();
          return MADE_UP;
        });

    tokens.next(PLENTY);
    tokens.next(PLENTY);

    assertThat(reads).hasValue(2);
  }

  @Test
  void anExpiredSignInSaysWhatToDoWithoutNamingTheAccount() {
    TokenSource tokens =
        tokensFrom(() -> {
          throw SdkClientException.create(
              "No session for `arn:aws:iam::123456789012:user/someone`");
        });

    assertThatThrownBy(() -> tokens.next(PLENTY))
        .isInstanceOf(DatabaseUnavailableException.class)
        .hasMessageContaining("AWS sign-in has expired. Sign in again, then retry.")
        .hasMessageNotContainingAny("123456789012", "someone");
  }

  @Test
  void anUnreadableSignInIsNotCalledExpired() {
    TokenSource tokens =
        tokensFrom(() -> {
          throw new IllegalStateException("broken settings file");
        });

    assertThatThrownBy(() -> tokens.next(PLENTY))
        .isInstanceOf(DatabaseUnavailableException.class)
        .hasMessageContaining("broken settings file")
        .hasMessageNotContaining("expired");
  }

  @Test
  void aSlowSignInIsGivenUp() {
    CountDownLatch never = new CountDownLatch(1);
    TokenSource tokens =
        tokensFrom(() -> {
          try {
            never.await();
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          return MADE_UP;
        });

    assertThatThrownBy(() -> tokens.next(Duration.ofMillis(100)))
        .isInstanceOf(DatabaseUnavailableException.class)
        .hasMessageContaining("within 100 ms");
    assertThat(TokenSource.TIME_TO_REFRESH).isEqualTo(Duration.ofSeconds(5));
  }

  @Test
  void theLibraryUnderstandsAnAwsLoginSession() {
    ProfileFile madeUpProfile =
        ProfileFile.builder()
            .type(ProfileFile.Type.CONFIGURATION)
            .content(
                new java.io.ByteArrayInputStream(
                    """
                    [profile made-up]
                    login_session = arn:aws:iam::000000000000:user/made-up-for-a-test
                    region = us-east-1
                    """
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)))
            .build();

    try (ProfileCredentialsProvider provider =
        ProfileCredentialsProvider.builder()
            .profileFile(madeUpProfile)
            .profileName("made-up")
            .build()) {
      // Without the library's sign-in part, this would complain about a missing module instead.
      assertThatThrownBy(provider::resolveCredentials).hasMessageContaining("re-authenticate");
    }
  }

  private static TokenSource tokensFrom(Supplier<AwsCredentials> signIn) {
    return new TokenSource(SETTINGS, signIn, new LogCleaner(SETTINGS));
  }
}
