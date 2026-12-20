package com.spoilerguardian.auth;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class SessionService {
    private static final Duration ACCESS_LIFETIME = Duration.ofMinutes(10);
    private final SecureRandom random = new SecureRandom();
    private final JwtEncoder encoder;
    private final SessionRepository sessions;

    SessionService(JwtEncoder encoder, SessionRepository sessions) {
        this.encoder = encoder;
        this.sessions = sessions;
    }

    @Transactional
    public TokenResponse start(long userId) {
        return issue(sessions.create(userId));
    }

    @Transactional
    public Optional<TokenResponse> refresh(String token) {
        byte[] hash = digest(token);
        return sessions.lockByToken(hash).flatMap(session -> {
            if (!sessions.consume(hash)) {
                // Return normally so the revocation commits even though the response is 401.
                sessions.revoke(session.id());
                return Optional.empty();
            }
            return Optional.of(issue(session));
        });
    }

    public void logout(UUID sessionId) {
        sessions.revoke(sessionId);
    }

    private TokenResponse issue(SessionRepository.Session session) {
        var now = Instant.now();
        var claims = JwtClaimsSet.builder()
                .issuer(SecurityConfig.ISSUER).audience(List.of(SecurityConfig.AUDIENCE))
                .subject(Long.toString(session.userId())).claim("sid", session.id().toString())
                .id(UUID.randomUUID().toString()).issuedAt(now).expiresAt(now.plus(ACCESS_LIFETIME))
                .build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        String access = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();

        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String refresh = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessions.store(session.id(), digest(refresh));
        return new TokenResponse(access, refresh, ACCESS_LIFETIME.toSeconds());
    }

    private static byte[] digest(String token) {
        try {
            return java.security.MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
