-- A reply has exactly one potential recipient, the immutable root author.
CREATE INDEX posts_recipient_idx ON posts(author_id, episode_id, id) WHERE parent_id IS NULL;
CREATE VIEW reply_notifications WITH (security_invoker = true) AS
SELECT root.author_id AS recipient_id, root.episode_id, root.id AS parent_id,
       reply.id AS reply_id, reply.revision
FROM approved_posts root
JOIN approved_posts reply ON reply.parent_id = root.id
WHERE root.parent_id IS NULL AND reply.author_id <> root.author_id;

CREATE TABLE notification_reads (
    reply_id BIGINT NOT NULL,
    revision INTEGER NOT NULL,
    read_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (reply_id, revision),
    FOREIGN KEY (reply_id, revision) REFERENCES post_reviews(post_id, revision)
);
GRANT SELECT ON reply_notifications, notification_reads TO guardian_app;
GRANT INSERT (reply_id, revision) ON notification_reads TO guardian_app;
