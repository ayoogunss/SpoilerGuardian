package com.spoilerguardian.discussion;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class DiscussionRepository {
    private final JdbcTemplate jdbc;

    DiscussionRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    Optional<Long> insert(long episodeId, long authorId, UUID requestId, String body, Long parentId) {
        jdbc.update("INSERT INTO discussions (episode_id) VALUES (?) ON CONFLICT DO NOTHING", episodeId);
        var ids = jdbc.queryForList("""
                INSERT INTO posts (episode_id, author_id, request_id, parent_id) VALUES (?, ?, ?, ?)
                ON CONFLICT (author_id, request_id) DO NOTHING RETURNING id
                """, Long.class, episodeId, authorId, requestId, parentId);
        ids.forEach(id -> jdbc.update("INSERT INTO post_revisions (post_id,revision,body) VALUES (?,1,?)", id, body));
        return ids.stream().findFirst();
    }

    Optional<Long> original(long episodeId, long authorId, UUID requestId, String body, Long parentId) {
        return jdbc.queryForList("""
                SELECT p.id FROM posts p JOIN post_revisions r ON r.post_id=p.id AND r.revision=1
                WHERE p.author_id=? AND p.request_id=? AND p.episode_id=? AND r.body=? AND p.parent_id IS NOT DISTINCT FROM ?
                """, Long.class, authorId, requestId, episodeId, body, parentId).stream().findFirst();
    }

    record Current(long authorId, int revision) {}

    boolean lockPost(long postId, long episodeId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT lock_discussion_post(?,?)",
                Boolean.class, postId, episodeId));
    }

    Current current(long postId, long episodeId) {
        return jdbc.query("""
                SELECT p.author_id, max(r.revision) FROM posts p JOIN post_revisions r ON r.post_id=p.id
                WHERE p.id=? AND p.episode_id=? GROUP BY p.id
                """, rs -> rs.next() ? new Current(rs.getLong(1), rs.getInt(2)) : null, postId, episodeId);
    }

    void append(long postId, int revision, String body) {
        jdbc.update("INSERT INTO post_revisions(post_id,revision,body) VALUES (?,?,?)", postId, revision, body);
    }

    Optional<Long> episodeOf(long postId) {
        return jdbc.queryForList("SELECT episode_id FROM posts WHERE id=?", Long.class, postId)
                .stream().findFirst();
    }

    List<DiscussionService.Pending> pending(long episode, long reviewer, long before, int limit) {
        return jdbc.query("""
                SELECT p.id,r.revision,r.body,p.parent_id FROM posts p
                JOIN LATERAL (SELECT revision,body FROM post_revisions WHERE post_id=p.id
                    ORDER BY revision DESC LIMIT 1) r ON true
                WHERE p.episode_id=? AND p.author_id<>? AND p.id<?
                  AND (p.parent_id IS NULL OR EXISTS (SELECT 1 FROM approved_posts WHERE id=p.parent_id))
                  AND NOT EXISTS (SELECT 1 FROM post_reviews v WHERE v.post_id=p.id AND v.revision=r.revision)
                ORDER BY p.id DESC LIMIT ?
                """, (rs, row) -> new DiscussionService.Pending(rs.getLong(1), rs.getInt(2), rs.getString(3),
                rs.getObject(4, Long.class)), episode, reviewer, before, limit);
    }

    boolean isModerator(long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM users WHERE id=? AND role IN ('MODERATOR','ADMIN'))
                """, Boolean.class, userId));
    }

    boolean review(long reviewer, long postId, int revision, String decision) {
        int changed = jdbc.update("""
                INSERT INTO post_reviews(post_id,revision,reviewer_id,decision)
                VALUES (?, ?, ?, ?) ON CONFLICT (post_id,revision) DO NOTHING
                """, postId, revision, reviewer, decision);
        return changed == 1;
    }

    boolean sameReview(long reviewer, long postId, int revision, String decision) {
        return jdbc.queryForList("""
                SELECT reviewer_id FROM post_reviews WHERE post_id=? AND revision=? AND reviewer_id=? AND decision=?
                """, Long.class, postId, revision, reviewer, decision).size() == 1;
    }

    List<DiscussionService.Post> visible(long viewer, long episodeId, Long parent, long cursor,
                                         int limit, boolean oldest) {
        // Only fixed SQL fragments vary. All client values use bound parameters.
        String scope = parent == null ? "p.parent_id IS NULL" : "p.parent_id=?";
        String order = oldest ? "p.id>? ORDER BY p.id ASC" : "p.id<? ORDER BY p.id DESC";
        String sql = """
                SELECT p.id,u.username,p.body,p.created_at,p.revision,p.author_id=?,
                       (SELECT count(*) FROM post_reactions WHERE post_id=p.id),
                       (SELECT reaction FROM post_reactions WHERE post_id=p.id AND user_id=?)
                FROM approved_posts p JOIN users u ON u.id=p.author_id
                WHERE p.episode_id=? AND %s AND %s LIMIT ?
                """.formatted(scope, order);
        Object[] args = parent == null ? new Object[]{viewer, viewer, episodeId, cursor, limit}
                : new Object[]{viewer, viewer, episodeId, parent, cursor, limit};
        return jdbc.query(sql, (rs, row) -> new DiscussionService.Post(rs.getLong(1), rs.getString(2),
                rs.getString(3), rs.getTimestamp(4).toInstant(), rs.getInt(5), rs.getBoolean(6),
                rs.getLong(7), rs.getString(8)), args);
    }

    List<DiscussionService.Report> reports(long episode, long before, long moderator, int limit) {
        return jdbc.query("""
                SELECT r.id,r.post_id,r.revision,p.body,r.reason,r.details,r.created_at
                FROM post_reports r JOIN approved_posts p ON p.id=r.post_id AND p.revision=r.revision
                WHERE p.episode_id=? AND r.id<? AND p.author_id<>? AND r.reporter_id<>?
                  AND (p.parent_id IS NULL OR EXISTS (SELECT 1 FROM approved_posts WHERE id=p.parent_id))
                  AND NOT EXISTS (SELECT 1 FROM report_decisions WHERE report_id=r.id)
                ORDER BY r.id DESC LIMIT ?
                """, (rs, row) -> new DiscussionService.Report(rs.getLong(1), rs.getLong(2), rs.getInt(3),
                rs.getString(4), rs.getString(5), rs.getString(6), rs.getTimestamp(7).toInstant()),
                episode, before, moderator, moderator, limit);
    }

    boolean resolve(long report, long post, int revision, long moderator, String decision) {
        return jdbc.update("""
                INSERT INTO report_decisions(report_id, moderator_id, decision)
                SELECT id, ?, ? FROM post_reports
                WHERE id=? AND post_id=? AND revision=? AND reporter_id<>?
                ON CONFLICT DO NOTHING
                """, moderator, decision, report, post, revision, moderator) == 1;
    }

    boolean visibleInEpisode(long postId, long episodeId, boolean rootOnly) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM approved_posts p WHERE p.id=? AND p.episode_id=?
                    AND (p.parent_id IS NULL OR (NOT ? AND EXISTS (
                        SELECT 1 FROM approved_posts parent WHERE parent.id=p.parent_id))))
                """, Boolean.class, postId, episodeId, rootOnly));
    }

    void report(long postId, int revision, long reporter, String reason, String details) {
        jdbc.update("""
                INSERT INTO post_reports(post_id,revision,reporter_id,reason,details) VALUES (?,?,?,?,?)
                ON CONFLICT (post_id,revision,reporter_id) DO NOTHING
                """, postId, revision, reporter, reason, details);
    }

    boolean react(long postId, long userId, String reaction) {
        return jdbc.update("""
                INSERT INTO post_reactions(post_id,user_id,reaction) VALUES (?,?,?)
                ON CONFLICT(post_id,user_id) DO UPDATE SET reaction=excluded.reaction
                WHERE post_reactions.reaction IS DISTINCT FROM excluded.reaction
                """, postId, userId, reaction) == 1;
    }

    boolean removeReaction(long postId, long userId) {
        return jdbc.update("DELETE FROM post_reactions WHERE post_id=? AND user_id=?", postId, userId) == 1;
    }

    List<DiscussionService.Notification> unread(long viewer, long episode) {
        return jdbc.query("""
                SELECT parent_id, reply_id, revision FROM reply_notifications n
                WHERE recipient_id=? AND episode_id=? AND NOT EXISTS (
                    SELECT 1 FROM notification_reads r WHERE r.reply_id=n.reply_id AND r.revision=n.revision)
                ORDER BY reply_id DESC LIMIT 10
                """, (rs, row) -> new DiscussionService.Notification(
                    rs.getLong(1), rs.getLong(2), rs.getInt(3)), viewer, episode);
    }

    void markRead(long viewer, long episode, long reply, int revision) {
        // Do not disclose whether someone else's notification exists.
        jdbc.update("""
                INSERT INTO notification_reads(reply_id, revision)
                SELECT reply_id, revision FROM reply_notifications
                WHERE recipient_id=? AND episode_id=? AND reply_id=? AND revision=?
                ON CONFLICT DO NOTHING
                """, viewer, episode, reply, revision);
    }
}
