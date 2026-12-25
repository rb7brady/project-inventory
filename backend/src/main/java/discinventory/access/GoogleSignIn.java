package discinventory.access;

import discinventory.AppProfile;
import discinventory.settings.LiveSettings;
import discinventory.settings.PrivateSettings;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import org.springframework.core.env.Environment;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.client.authentication.OAuth2LoginAuthenticationToken;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.oidc.authentication.OidcAuthorizationCodeAuthenticationProvider;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenValidator;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse;
import org.springframework.security.oauth2.core.endpoint.PkceParameterNames;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;

/**
 * Asks Google who someone is. Spring Security does the checking: the state, and in Google's proof
 * the signature, who issued it, that it is for this app, that it has not expired, and the nonce.
 */
@Component
class GoogleSignIn {

  private static final Duration TIME_TO_REACH = Duration.ofSeconds(2);
  private static final Duration TIME_TO_ANSWER = Duration.ofSeconds(3);
  private static final int RANDOM_BYTES = 32;

  private final LiveSettings settings;
  private final GoogleAddresses standIn;
  private final boolean usesStandIn;
  private final Clock clock;
  private final OidcAuthorizationCodeAuthenticationProvider checks;

  GoogleSignIn(
      LiveSettings settings, GoogleAddresses standIn, Environment environment, Clock clock) {
    this.settings = settings;
    this.standIn = standIn;
    this.usesStandIn = standIn.areReplaced(AppProfile.of(environment));
    this.clock = clock;

    SimpleClientHttpRequestFactory requests = new SimpleClientHttpRequestFactory();
    requests.setConnectTimeout(TIME_TO_REACH);
    requests.setReadTimeout(TIME_TO_ANSWER);
    // Everything needed is in Google's proof, so its user address is never asked.
    this.checks =
        new OidcAuthorizationCodeAuthenticationProvider(
            tokenClient(requests), request -> new DefaultOidcUser(null, request.getIdToken()));
    this.checks.setJwtDecoderFactory(
        registration -> proofDecoder(registration, new RestTemplate(requests)));
  }

  SignInAttempt newAttempt(String returnTo) {
    return new SignInAttempt(random(), random(), random(), returnTo, clock.instant());
  }

  /** Where to send the browser. */
  String addressAtGoogle(SignInAttempt attempt, boolean chooseAccount) {
    return requestFor(attempt, chooseAccount, registration()).getAuthorizationRequestUri();
  }

  /**
   * Who Google says it is, once everything is checked except whether they may come in.
   *
   * @param code what Google sent back, to be exchanged for its proof
   */
  OidcUser finish(SignInAttempt attempt, String code, String state) throws AuthenticationException {
    ClientRegistration registration = registration();
    OAuth2AuthorizationResponse answer =
        OAuth2AuthorizationResponse.success(code)
            .state(state)
            .redirectUri(registration.getRedirectUri())
            .build();
    OAuth2AuthorizationExchange exchange =
        new OAuth2AuthorizationExchange(requestFor(attempt, false, registration), answer);
    return (OidcUser)
        checks
            .authenticate(new OAuth2LoginAuthenticationToken(registration, exchange))
            .getPrincipal();
  }

  /** Made each time from the settings, which may have changed. */
  ClientRegistration registration() {
    PrivateSettings now = settings.current();
    ClientRegistration.Builder google =
        CommonOAuth2Provider.GOOGLE
            .getBuilder("google")
            .clientId(now.googleClientId())
            .clientSecret(now.googleClientSecret())
            .redirectUri(now.addressOf(OpenAddresses.RETURN))
            .scope("openid", "email", "profile");
    if (usesStandIn) {
      google
          .issuerUri(standIn.issuer())
          .authorizationUri(standIn.authorizationUri())
          .tokenUri(standIn.tokenUri())
          .jwkSetUri(standIn.jwkSetUri());
    }
    return google.build();
  }

  private static OAuth2AuthorizationRequest requestFor(
      SignInAttempt attempt, boolean chooseAccount, ClientRegistration registration) {
    return OAuth2AuthorizationRequest.authorizationCode()
        .authorizationUri(registration.getProviderDetails().getAuthorizationUri())
        .clientId(registration.getClientId())
        .redirectUri(registration.getRedirectUri())
        .scopes(registration.getScopes())
        .state(attempt.state())
        // Kept here to compare and to send later. Google gets only their hashes for now.
        .attributes(
            Map.of(
                OidcParameterNames.NONCE, attempt.nonce(),
                PkceParameterNames.CODE_VERIFIER, attempt.codeVerifier()))
        .additionalParameters(more -> {
          more.put(OidcParameterNames.NONCE, hash(attempt.nonce()));
          more.put(PkceParameterNames.CODE_CHALLENGE, hash(attempt.codeVerifier()));
          more.put(PkceParameterNames.CODE_CHALLENGE_METHOD, "S256");
          if (chooseAccount) {
            more.put("prompt", "select_account");
          }
        })
        .build();
  }

  private static RestClientAuthorizationCodeTokenResponseClient tokenClient(
      SimpleClientHttpRequestFactory requests) {
    RestClientAuthorizationCodeTokenResponseClient client =
        new RestClientAuthorizationCodeTokenResponseClient();
    // The library's own settings, with time limits added.
    client.setRestClient(
        RestClient.builder()
            .requestFactory(requests)
            .configureMessageConverters(converters -> {
              converters.addCustomConverter(new FormHttpMessageConverter());
              converters.addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter());
            })
            .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
            .build());
    return client;
  }

  private static JwtDecoder proofDecoder(ClientRegistration registration, RestTemplate requests) {
    NimbusJwtDecoder decoder =
        NimbusJwtDecoder.withJwkSetUri(registration.getProviderDetails().getJwkSetUri())
            .jwsAlgorithm(SignatureAlgorithm.RS256)
            .restOperations(requests)
            .build();
    decoder.setJwtValidator(
        new DelegatingOAuth2TokenValidator<>(
            new JwtTimestampValidator(), new OidcIdTokenValidator(registration)));
    return decoder;
  }

  private static String random() {
    byte[] bytes = new byte[RANDOM_BYTES];
    // Made when needed, never kept: copies of the app start from one saved memory.
    new SecureRandom().nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  private static String hash(String text) {
    try {
      byte[] hash =
          MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.US_ASCII));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("Every Java has SHA-256.", e);
    }
  }
}
