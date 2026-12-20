-- Saving a show and watching an episode are independent actions.
CREATE TABLE watchlist_entries (
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    show_id BIGINT NOT NULL REFERENCES shows(id),
    added_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, show_id)
);

CREATE INDEX watchlist_recent_idx ON watchlist_entries (user_id, added_at DESC, show_id DESC);

-- A row means this exact episode was watched. Gaps must stay visible.
CREATE TABLE watched_episodes (
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    episode_id BIGINT NOT NULL REFERENCES episodes(id),
    watched_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, episode_id)
);

GRANT SELECT, INSERT (user_id, show_id), DELETE ON watchlist_entries TO guardian_app;
GRANT SELECT, INSERT (user_id, episode_id), DELETE ON watched_episodes TO guardian_app;
