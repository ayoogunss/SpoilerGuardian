CREATE TABLE auth_sessions (
    id UUID PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ
);

CREATE INDEX auth_sessions_user_idx ON auth_sessions (user_id);
CREATE INDEX auth_sessions_expiry_idx ON auth_sessions (expires_at);

-- Keep used digests until the session expires so reuse can revoke the entire session.
CREATE TABLE refresh_tokens (
    token_hash BYTEA PRIMARY KEY CHECK (octet_length(token_hash) = 32),
    session_id UUID NOT NULL REFERENCES auth_sessions(id) ON DELETE CASCADE,
    used_at TIMESTAMPTZ
);

CREATE INDEX refresh_tokens_session_idx ON refresh_tokens (session_id);
CREATE UNIQUE INDEX one_live_refresh_per_session ON refresh_tokens (session_id) WHERE used_at IS NULL;

GRANT SELECT, INSERT (id, user_id, expires_at), UPDATE (revoked_at) ON auth_sessions TO guardian_app;
GRANT SELECT, INSERT (token_hash, session_id), UPDATE (used_at) ON refresh_tokens TO guardian_app;
