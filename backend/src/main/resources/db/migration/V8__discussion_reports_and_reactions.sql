CREATE TABLE post_reports (
    post_id BIGINT NOT NULL REFERENCES posts(id),
    reporter_id BIGINT NOT NULL REFERENCES users(id),
    reason TEXT NOT NULL CHECK (reason IN ('SPOILER', 'HARASSMENT', 'SPAM', 'OTHER')),
    details TEXT CHECK (details IS NULL OR char_length(details) <= 1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (post_id, reporter_id)
);

CREATE TABLE post_reactions (
    post_id BIGINT NOT NULL REFERENCES posts(id),
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reaction TEXT NOT NULL CHECK (reaction IN ('LIKE', 'LOVE', 'LAUGH', 'THOUGHTFUL')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (post_id, user_id)
);

CREATE INDEX post_reports_queue_idx ON post_reports (created_at DESC, post_id DESC);
GRANT SELECT, INSERT (post_id, reporter_id, reason, details) ON post_reports TO guardian_app;
GRANT SELECT, INSERT (post_id, user_id, reaction), DELETE ON post_reactions TO guardian_app;
