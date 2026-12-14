package bank.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.*;

@Configuration
@SecurityScheme(name = "jwt", type = SecuritySchemeType.HTTP, scheme = "bearer")
@OpenAPIDefinition(security = @SecurityRequirement(name = "jwt"))
public class Security {
  @Bean
  BCryptPasswordEncoder bcrypt() {
    return new BCryptPasswordEncoder(11);
  }

  @Bean
  SecretKeySpec key(@Value("${bank.secret}") String secret) {
    var bytes = secret.getBytes(StandardCharsets.UTF_8);
    if (bytes.length < 32) throw new IllegalStateException("JWT_SECRET requires 32+ bytes");
    return new SecretKeySpec(bytes, "HmacSHA256");
  }

  @Bean
  JwtEncoder encoder(SecretKeySpec key) {
    return new NimbusJwtEncoder(new ImmutableSecret<>(key));
  }

  @Bean
  JwtDecoder decoder(SecretKeySpec key) {
    var decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer("banksync"));
    return decoder;
  }

  @Bean
  SecurityFilterChain chain(HttpSecurity http, @Value("${bank.origin}") String origin)
      throws Exception {
    var cors = new CorsConfiguration();
    cors.setAllowedOrigins(List.of(origin));
    cors.setAllowedHeaders(List.of("Content-Type", "Authorization", "Idempotency-Key"));
    cors.setAllowedMethods(List.of("GET", "POST", "PUT", "OPTIONS"));
    return http.csrf(c -> c.disable())
        .cors(c -> c.configurationSource(r -> cors))
        .sessionManagement(c -> c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            c ->
                c.requestMatchers(
                        "/api/auth/**",
                        "/actuator/health",
                        "/swagger-ui/**",
                        "/swagger-ui.html",
                        "/v3/api-docs/**")
                    .permitAll()
                    .requestMatchers("/api/admin/**")
                    .hasAuthority("SCOPE_ADMIN")
                    .requestMatchers("/api/me")
                    .hasAnyAuthority("SCOPE_CUSTOMER", "SCOPE_ADMIN")
                    .requestMatchers("/api/**")
                    .hasAuthority("SCOPE_CUSTOMER")
                    .anyRequest()
                    .denyAll())
        .oauth2ResourceServer(c -> c.jwt(j -> {}))
        .exceptionHandling(
            c ->
                c.authenticationEntryPoint((r, s, e) -> Limit.error(s, 401, "Sign in required"))
                    .accessDeniedHandler((r, s, e) -> Limit.error(s, 403, "Access denied")))
        .build();
  }
}
