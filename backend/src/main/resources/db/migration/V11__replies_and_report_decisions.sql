-- One level of replies. A reference must target a root in this episode.
ALTER TABLE posts
    ADD COLUMN parent_id BIGINT,
    ADD COLUMN is_root BOOLEAN GENERATED ALWAYS AS (parent_id IS NULL) STORED,
    ADD COLUMN require_root BOOLEAN GENERATED ALWAYS AS (true) STORED,
    ADD UNIQUE (id, episode_id, is_root),
    ADD FOREIGN KEY (parent_id, episode_id, require_root) REFERENCES posts(id, episode_id, is_root);
GRANT INSERT (parent_id) ON posts TO guardian_app;
CREATE INDEX replies_idx ON posts(parent_id, id) WHERE parent_id IS NOT NULL;

-- Old reports lacked revision information. Preserve them without guessing their target.
ALTER TABLE post_reports
    ADD COLUMN id BIGINT GENERATED ALWAYS AS IDENTITY,
    ADD COLUMN revision INTEGER,
    DROP CONSTRAINT post_reports_pkey,
    ADD PRIMARY KEY (id),
    ADD UNIQUE (post_id, revision, reporter_id),
    ADD FOREIGN KEY (post_id, revision) REFERENCES post_revisions(post_id, revision);
ALTER TABLE post_reports ADD CONSTRAINT new_reports_have_revision CHECK (revision IS NOT NULL) NOT VALID;
GRANT INSERT (revision) ON post_reports TO guardian_app;

CREATE TABLE report_decisions (
    report_id BIGINT PRIMARY KEY REFERENCES post_reports(id),
    moderator_id BIGINT NOT NULL REFERENCES users(id),
    decision TEXT NOT NULL CHECK (decision IN ('HIDE','DISMISS')),
    decided_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
GRANT SELECT, INSERT (report_id, moderator_id, decision) ON report_decisions TO guardian_app;

-- Shared visibility predicate for feeds and interaction checks.
CREATE VIEW approved_posts WITH (security_invoker = true) AS
SELECT p.id, p.parent_id, p.episode_id, p.author_id, p.created_at, r.revision, r.body
FROM posts p
JOIN LATERAL (SELECT revision, body FROM post_revisions WHERE post_id=p.id
              ORDER BY revision DESC LIMIT 1) r ON true
JOIN post_reviews v ON v.post_id=p.id AND v.revision=r.revision
WHERE v.decision='EPISODE_ONLY' AND NOT EXISTS (
    SELECT 1 FROM post_reports f JOIN report_decisions d ON d.report_id=f.id
    WHERE f.post_id=p.id AND f.revision=r.revision AND d.decision='HIDE'
);
GRANT SELECT ON approved_posts TO guardian_app;
