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

    Optional<Long> insert(long episodeId, long authorId, UUID requestId, String body) {
        jdbc.update("INSERT INTO discussions (episode_id) VALUES (?) ON CONFLICT DO NOTHING", episodeId);
        var ids = jdbc.queryForList("""
                INSERT INTO posts (episode_id, author_id, request_id) VALUES (?, ?, ?)
                ON CONFLICT (author_id, request_id) DO NOTHING RETURNING id
                """, Long.class, episodeId, authorId, requestId);
        ids.forEach(id -> jdbc.update("INSERT INTO post_revisions (post_id,revision,body) VALUES (?,1,?)", id, body));
        return ids.stream().findFirst();
    }

    Optional<Long> original(long episodeId, long authorId, UUID requestId, String body) {
        return jdbc.queryForList("""
                SELECT p.id FROM posts p JOIN post_revisions r ON r.post_id=p.id AND r.revision=1
                WHERE p.author_id=? AND p.request_id=? AND p.episode_id=? AND r.body=?
                """, Long.class, authorId, requestId, episodeId, body).stream().findFirst();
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
                SELECT p.id,r.revision,r.body FROM posts p
                JOIN LATERAL (SELECT revision,body FROM post_revisions WHERE post_id=p.id
                    ORDER BY revision DESC LIMIT 1) r ON true
                WHERE p.episode_id=? AND p.author_id<>? AND p.id<?
                  AND NOT EXISTS (SELECT 1 FROM post_reviews v WHERE v.post_id=p.id AND v.revision=r.revision)
                ORDER BY p.id DESC LIMIT ?
                """, (rs, row) -> new DiscussionService.Pending(rs.getLong(1), rs.getInt(2), rs.getString(3)),
                episode, reviewer, before, limit);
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
        if (changed != 0) return true;
        return jdbc.queryForList("""
                SELECT reviewer_id FROM post_reviews WHERE post_id=? AND revision=? AND reviewer_id=? AND decision=?
                """, Long.class, postId, revision, reviewer, decision).size() == 1;
    }

    List<DiscussionService.Post> visible(long episodeId, long before, int limit) {
        return jdbc.query("""
                SELECT p.id,u.username,r.body,p.created_at FROM posts p JOIN users u ON u.id=p.author_id
                JOIN LATERAL (SELECT revision,body FROM post_revisions WHERE post_id=p.id
                    ORDER BY revision DESC LIMIT 1) r ON true
                JOIN post_reviews v ON v.post_id=p.id AND v.revision=r.revision
                WHERE p.episode_id=? AND p.id<? AND v.decision='EPISODE_ONLY'
                ORDER BY p.id DESC LIMIT ?
                """, (rs, row) -> new DiscussionService.Post(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getTimestamp(4).toInstant()), episodeId, before, limit);
    }

    List<DiscussionService.Report> reports(long episode, long before, int limit) {
        return jdbc.query("""
                SELECT DISTINCT ON (r.post_id) r.post_id,r.reporter_id,r.reason,r.details,r.created_at
                FROM post_reports r JOIN posts p ON p.id=r.post_id WHERE p.episode_id=? AND r.post_id<?
                ORDER BY r.post_id DESC,r.created_at DESC,r.reporter_id LIMIT ?
                """, (rs, row) -> new DiscussionService.Report(rs.getLong(1), rs.getLong(2), rs.getString(3),
                rs.getString(4), rs.getTimestamp(5).toInstant()), episode, before, limit);
    }

    boolean visibleInEpisode(long postId, long episodeId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(
                    SELECT 1 FROM posts p JOIN post_reviews v ON v.post_id=p.id AND v.decision='EPISODE_ONLY'
                    JOIN post_revisions r ON r.post_id=p.id AND r.revision=v.revision
                    WHERE p.id=? AND p.episode_id=?
                      AND r.revision=(SELECT max(revision) FROM post_revisions WHERE post_id=p.id))
                """, Boolean.class, postId, episodeId));
    }

    void report(long postId, long reporter, String reason, String details) {
        jdbc.update("""
                INSERT INTO post_reports(post_id,reporter_id,reason,details) VALUES (?,?,?,?)
                ON CONFLICT (post_id,reporter_id) DO NOTHING
                """, postId, reporter, reason, details);
    }

    boolean react(long postId, long userId, String reaction) {
        jdbc.update("""
                INSERT INTO post_reactions(post_id,user_id,reaction)
                SELECT ?,?,? WHERE EXISTS (
                    SELECT 1 FROM post_reviews v JOIN post_revisions r USING(post_id,revision)
                    WHERE v.post_id=? AND v.decision='EPISODE_ONLY'
                    AND r.revision=(SELECT max(revision) FROM post_revisions WHERE post_id=?))
                ON CONFLICT(post_id,user_id) DO UPDATE SET reaction=excluded.reaction
                """, postId, userId, reaction, postId, postId);
        return true;
    }

    void removeReaction(long postId, long userId) {
        jdbc.update("DELETE FROM post_reactions WHERE post_id=? AND user_id=?", postId, userId);
    }
}
