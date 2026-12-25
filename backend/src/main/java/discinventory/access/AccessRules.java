package discinventory.access;

import discinventory.AppProfile;
import discinventory.settings.LiveSettings;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.firewall.RequestRejectedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;
import tools.jackson.databind.json.JsonMapper;

/**
 * Refuses everything unless the owner is signed in, except the few open addresses. No setting or
 * profile turns this off.
 */
@Configuration
class AccessRules {

  @Bean
  AccessCookies accessCookies(
      LiveSettings settings, Environment environment, Clock clock, JsonMapper json) {
    boolean online = AppProfile.of(environment) == AppProfile.LIVE;
    return new AccessCookies(settings, online, clock, json);
  }

  /** The token that proves a change came from the app's own pages, which can read this cookie. */
  @Bean
  CookieCsrfTokenRepository pageTokens(AccessCookies cookies) {
    CookieCsrfTokenRepository tokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
    tokens.setCookiePath("/");
    tokens.setCookieCustomizer(cookie -> cookie.secure(cookies.isOnline()).sameSite("Lax"));
    return tokens;
  }

  @Bean
  SecurityFilterChain access(
      HttpSecurity http,
      AccessCookies cookies,
      LiveSettings settings,
      OpenAddresses open,
      CookieCsrfTokenRepository pageTokens,
      Clock clock,
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors)
      throws Exception {
    return http.authorizeHttpRequests(requests ->
            requests
                .requestMatchers(open::isOpen)
                .permitAll()
                .anyRequest()
                .hasAuthority(OwnerFilter.OWNER.getAuthority()))
        .addFilterBefore(new OwnerFilter(cookies, settings, open, clock, errors), CsrfFilter.class)
        .csrf(changes ->
            changes
                .csrfTokenRepository(pageTokens)
                .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                // Reading the cookie looks like a new sign-in to Spring on every request, and it
                // would remove the page token each time. /api/session gives a new one instead.
                .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy()))
        .exceptionHandling(refusals ->
            refusals
                .authenticationEntryPoint((request, response, refusal) ->
                    errors.resolveException(request, response, null, refusal))
                .accessDeniedHandler((request, response, refusal) ->
                    errors.resolveException(request, response, null, refusal)))
        // Who is signed in is only ever in the cookie.
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // BrowserProtection adds the headers, from the list shared with CloudFront.
        .headers(AbstractHttpConfigurer::disable)
        .requestCache(AbstractHttpConfigurer::disable)
        .formLogin(AbstractHttpConfigurer::disable)
        .httpBasic(AbstractHttpConfigurer::disable)
        .logout(AbstractHttpConfigurer::disable)
        .build();
  }

  /** Oddly written addresses are refused before the rules above, in the same shape. */
  @Bean
  RequestRejectedHandler oddAddresses(
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors) {
    return (request, response, refusal) ->
        errors.resolveException(request, response, null, refusal);
  }
}
