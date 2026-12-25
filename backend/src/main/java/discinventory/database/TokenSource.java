package discinventory.database;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import software.amazon.awssdk.auth.credentials.AwsCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProviderChain;
import software.amazon.awssdk.auth.credentials.EnvironmentVariableCredentialsProvider;
import software.amazon.awssdk.auth.credentials.ProfileCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.rds.RdsUtilities;

/** Makes a new short-lived AWS token for each try at signing in to Aurora. */
final class TokenSource implements PasswordSource {

  static final String SIGN_IN_EXPIRED = "AWS sign-in has expired. Sign in again, then retry.";
  static final Duration TIME_TO_REFRESH = Duration.ofSeconds(5);

  private final DatabaseSettings settings;
  private final Region region;
  private final Supplier<AwsCredentials> signIn;
  private final LogCleaner cleaner;

  TokenSource(DatabaseSettings settings, Supplier<AwsCredentials> signIn, LogCleaner cleaner) {
    this.settings = settings;
    this.region = Region.of(DatabaseSettings.required(settings.region(), "database.region"));
    this.signIn = signIn;
    this.cleaner = cleaner;
  }

  /**
   * The AWS sign-in on this computer. It is read afresh each time, so signing in again works
   * without a restart. The library's usual list also asks for a server's own identity, which takes
   * seconds to fail on a computer that has none.
   */
  static AwsCredentials signInOnThisComputer() {
    try (AwsCredentialsProviderChain chain =
        AwsCredentialsProviderChain.of(
            EnvironmentVariableCredentialsProvider.create(), ProfileCredentialsProvider.create())) {
      return chain.resolveCredentials();
    }
  }

  @Override
  public String next(Duration limit) throws DatabaseUnavailableException {
    AwsCredentials credentials = credentialsWithin(limit);
    return RdsUtilities.builder()
        .region(region)
        .credentialsProvider(StaticCredentialsProvider.create(credentials))
        .build()
        .generateAuthenticationToken(request ->
            request.hostname(settings.host()).port(settings.port()).username(settings.user()));
  }

  /**
   * The library may contact AWS to refresh the sign-in, and has no overall time limit of its own.
   */
  private AwsCredentials credentialsWithin(Duration limit) throws DatabaseUnavailableException {
    Duration wait = limit.compareTo(TIME_TO_REFRESH) < 0 ? limit : TIME_TO_REFRESH;
    FutureTask<AwsCredentials> refresh = new FutureTask<>(signIn::get);
    Thread.ofVirtual().name("aws-sign-in").start(refresh);
    try {
      return refresh.get(wait.toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException e) {
      refresh.cancel(true);
      throw new DatabaseUnavailableException(
          "AWS did not refresh the sign-in within " + wait.toMillis() + " ms.");
    } catch (InterruptedException e) {
      refresh.cancel(true);
      Thread.currentThread().interrupt();
      throw new DatabaseUnavailableException("Stopped while refreshing the AWS sign-in.");
    } catch (ExecutionException e) {
      if (e.getCause() instanceof SdkException) {
        throw new DatabaseUnavailableException(
            SIGN_IN_EXPIRED + " (" + cleaner.summary(e.getCause()) + ")");
      }
      throw new DatabaseUnavailableException(
          "The AWS sign-in could not be read: " + cleaner.summary(e.getCause()));
    }
  }
}
