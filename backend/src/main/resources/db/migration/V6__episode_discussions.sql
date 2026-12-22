-- The local episode ID is also the thread key. Threads start with the first post.
CREATE TABLE discussions (
    episode_id BIGINT PRIMARY KEY REFERENCES episodes(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE posts (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    episode_id BIGINT NOT NULL REFERENCES discussions(episode_id),
    author_id BIGINT NOT NULL REFERENCES users(id),
    request_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (author_id, request_id)
);

CREATE INDEX posts_thread_newest_idx ON posts (episode_id, id DESC);

-- Append new revisions. The application cannot overwrite previously reviewed text.
CREATE TABLE post_revisions (
    post_id BIGINT NOT NULL REFERENCES posts(id),
    revision INTEGER NOT NULL CHECK (revision > 0),
    body TEXT NOT NULL CHECK (char_length(body) BETWEEN 1 AND 4000 AND body ~ '[^[:space:]]'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (post_id, revision)
);

-- Missing review means pending. Only content confined to the thread's episode
-- can use this approval. Later-episode or uncertain content must stay hidden.
CREATE TABLE post_reviews (
    post_id BIGINT NOT NULL,
    revision INTEGER NOT NULL,
    reviewer_id BIGINT NOT NULL REFERENCES users(id),
    decision TEXT NOT NULL CHECK (decision IN ('EPISODE_ONLY', 'BLOCKED')),
    reviewed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (post_id, revision),
    FOREIGN KEY (post_id, revision) REFERENCES post_revisions(post_id, revision)
);

GRANT SELECT, INSERT (episode_id) ON discussions TO guardian_app;
GRANT SELECT, INSERT (episode_id, author_id, request_id) ON posts TO guardian_app;
GRANT SELECT, INSERT (post_id, revision, body) ON post_revisions TO guardian_app;
GRANT SELECT, INSERT (post_id, revision, reviewer_id, decision) ON post_reviews TO guardian_app;
