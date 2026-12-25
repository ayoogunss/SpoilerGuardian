package com.spoilerguardian.auth;

import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.UUID;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {
    static final String ISSUER = "https://spoilerguardian.local";
    static final String AUDIENCE = "spoilerguardian-api";

    @Bean
    SecurityFilterChain api(HttpSecurity http) {
        // No cookies or browser-managed credentials. Revisit CSRF before adding cookie auth.
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable())
                .logout(logout -> logout.disable())
                .authorizeHttpRequests(routes -> routes
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/about", "/actuator/health").permitAll()
                        // The upgrade alone grants no subscription. The first frame redeems a one-use ticket.
                        .requestMatchers(HttpMethod.GET, "/ws/discussions").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/discussions/{episodeId}/live").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/shows", "/api/shows/{id}",
                                "/api/shows/{id}/seasons", "/api/shows/{id}/seasons/{number}/episodes").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login",
                                "/api/auth/refresh").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/me", "/api/watchlist").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/watchlist/{showId}").authenticated()
                        .requestMatchers(HttpMethod.DELETE, "/api/watchlist/{showId}").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/auth/logout").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/progress/shows", "/api/progress/shows/{id}").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/progress/episodes/{id}").authenticated()
                        .requestMatchers(HttpMethod.DELETE, "/api/progress/episodes/{id}").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/spoilers/episodes/{id}",
                                "/api/spoilers/episodes/{id}/access").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/spoilers/episodes/{id}/reveal").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/discussions/{episodeId}/notifications").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/discussions/{episodeId}/notifications/{replyId}/{revision}/read")
                            .authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/discussions/{episodeId}/posts").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/discussions/{episodeId}/posts").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/discussions/{episodeId}/posts/{postId}").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/discussions/{episodeId}/posts/{postId}/report")
                                .authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/discussions/{episodeId}/posts/{postId}/reaction")
                                .authenticated()
                        .requestMatchers(HttpMethod.DELETE, "/api/discussions/{episodeId}/posts/{postId}/reaction")
                                .authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/moderation/posts/{postId}/review",
                                "/api/moderation/reports/{reportId}/resolve").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/moderation/reports", "/api/moderation/pending").authenticated()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(server -> server.jwt(jwt -> {}))
                .build();
    }

    @Bean
    SecretKey signingKey() throws NoSuchAlgorithmException {
        // Single-instance development key. Restarting invalidates existing access tokens.
        var generator = KeyGenerator.getInstance("HmacSHA256");
        generator.init(256);
        return generator.generateKey();
    }

    @Bean
    JwtEncoder encoder(SecretKey key) {
        return NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
    }

    @Bean
    JwtDecoder decoder(SecretKey key, SessionRepository sessions) {
        var decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        var timestamps = new JwtTimestampValidator(Duration.ZERO);
        var invalid = OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        decoder.setJwtValidator(jwt -> {
            if (jwt.getExpiresAt() == null || timestamps.validate(jwt).hasErrors()
                    || !ISSUER.equals(jwt.getClaimAsString("iss"))
                    || jwt.getAudience() == null || !jwt.getAudience().contains(AUDIENCE)
                    || jwt.getSubject() == null || jwt.getClaimAsString("sid") == null) {
                return invalid;
            }
            try {
                UUID sessionId = UUID.fromString(jwt.getClaimAsString("sid"));
                long userId = Long.parseLong(jwt.getSubject());
                return sessions.active(sessionId, userId) ? OAuth2TokenValidatorResult.success() : invalid;
            } catch (IllegalArgumentException badIdentity) {
                return invalid;
            }
        });
        return decoder;
    }
}
