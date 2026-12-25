package discinventory.aws;

import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProviderChain;
import software.amazon.awssdk.auth.credentials.ContainerCredentialsProvider;
import software.amazon.awssdk.auth.credentials.EnvironmentVariableCredentialsProvider;
import software.amazon.awssdk.auth.credentials.ProfileCredentialsProvider;

/**
 * Who the app is to AWS. Each call reads it afresh, so nothing old is kept. The library's usual
 * list is not used, because it goes on to sources that take seconds to fail where they do not
 * exist.
 */
public final class AwsIdentity {

  private AwsIdentity() {}

  /** The AWS sign-in on this computer. Signing in again works without a restart. */
  public static AwsCredentialsProvider onThisComputer() {
    return AwsCredentialsProviderChain.of(
        EnvironmentVariableCredentialsProvider.create(), ProfileCredentialsProvider.create());
  }

  /**
   * The function's own role. Lambda gives it to a copy started by SnapStart at a local address, not
   * in the usual environment variables.
   */
  public static AwsCredentialsProvider inLambda() {
    return ContainerCredentialsProvider.create();
  }
}
