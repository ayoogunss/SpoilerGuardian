package com.spoilerguardian.auth;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class SessionRepository {
    record Session(UUID id, long userId) {}

    private final JdbcTemplate jdbc;

    SessionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Session create(long userId) {
        var session = new Session(UUID.randomUUID(), userId);
        jdbc.update("""
                INSERT INTO auth_sessions (id, user_id, expires_at)
                VALUES (?, ?, now() + interval '7 days')
                """, session.id(), userId);
        return session;
    }

    boolean active(UUID id, long userId) {
        return jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM auth_sessions
                    WHERE id = ? AND user_id = ? AND revoked_at IS NULL AND expires_at > now())
                """, Boolean.class, id, userId);
    }

    void store(UUID sessionId, byte[] hash) {
        jdbc.update("INSERT INTO refresh_tokens (token_hash, session_id) VALUES (?, ?)", hash, sessionId);
    }

    // Lock the session first so logout and competing refreshes serialize for this session only.
    Optional<Session> lockByToken(byte[] hash) {
        return jdbc.query("""
                SELECT s.id, s.user_id FROM auth_sessions s
                JOIN refresh_tokens t ON t.session_id = s.id
                WHERE t.token_hash = ? AND s.revoked_at IS NULL AND s.expires_at > now()
                FOR UPDATE OF s
                """, (rs, row) -> new Session(rs.getObject("id", UUID.class), rs.getLong("user_id")),
                hash).stream().findFirst();
    }

    boolean consume(byte[] hash) {
        return jdbc.update("""
                UPDATE refresh_tokens SET used_at = now()
                WHERE token_hash = ? AND used_at IS NULL
                """, hash) == 1;
    }

    void revoke(UUID id) {
        jdbc.update("UPDATE auth_sessions SET revoked_at = now() WHERE id = ? AND revoked_at IS NULL", id);
    }
}
