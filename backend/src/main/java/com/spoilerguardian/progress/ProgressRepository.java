package com.spoilerguardian.progress;

import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class ProgressRepository {
    private final JdbcTemplate jdbc;

    ProgressRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // Page the viewer's shows first, then count episodes only for those shows.
    private static final String COUNTS = """
            SELECT sh.id, sh.title,
                count(e.id) FILTER (WHERE e.episode_type = 'regular' AND e.aired_on <= ?) AS total,
                count(w.episode_id) FILTER (WHERE e.episode_type = 'regular' AND e.aired_on <= ?) AS watched,
                count(e.id) FILTER (WHERE e.episode_type IS NULL) AS unclassified
            FROM selected sh
            LEFT JOIN seasons s ON s.show_id = sh.id
            LEFT JOIN episodes e ON e.season_id = s.id
            LEFT JOIN watched_episodes w ON w.episode_id = e.id AND w.user_id = ?
            GROUP BY sh.id, sh.title
            ORDER BY lower(sh.title), sh.id
            """;

    record Counts(long id, String title, long total, long watched, long unclassified) {}

    private List<Counts> counts(String selection, Object... args) {
        return jdbc.query("WITH selected AS (" + selection + ") " + COUNTS,
                (rs, row) -> new Counts(rs.getLong("id"), rs.getString("title"), rs.getLong("total"),
                        rs.getLong("watched"), rs.getLong("unclassified")), args);
    }

    List<Counts> history(long viewer, LocalDate today, int limit, long offset) {
        return counts("""
                SELECT id, title FROM shows WHERE id IN (
                    SELECT s.show_id FROM watched_episodes w
                    JOIN episodes e ON e.id = w.episode_id JOIN seasons s ON s.id = e.season_id
                    WHERE w.user_id = ?
                ) ORDER BY lower(title), id LIMIT ? OFFSET ?
                """, viewer, limit, offset, today, today, viewer);
    }

    List<Counts> show(long viewer, long showId, LocalDate today) {
        return counts("SELECT id, title FROM shows WHERE id = ?", showId, today, today, viewer);
    }

    boolean saved(long viewer, long showId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM watchlist_entries WHERE user_id = ? AND show_id = ?)
                """, Boolean.class, viewer, showId));
    }

    List<Long> watchedIds(long viewer, long showId) {
        return jdbc.queryForList("""
                SELECT w.episode_id FROM watched_episodes w JOIN episodes e ON e.id = w.episode_id
                JOIN seasons s ON s.id = e.season_id
                WHERE w.user_id = ? AND s.show_id = ? ORDER BY w.episode_id
                """, Long.class, viewer, showId);
    }

    boolean mark(long viewer, long episodeId) {
        // A duplicate is successful. Only an absent catalog ID returns false.
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                WITH target AS (SELECT id FROM episodes WHERE id = ?),
                saved AS (
                    INSERT INTO watched_episodes (user_id, episode_id)
                    SELECT ?, id FROM target ON CONFLICT DO NOTHING
                )
                SELECT EXISTS(SELECT 1 FROM target)
                """, Boolean.class, episodeId, viewer));
    }

    void unmark(long viewer, long episodeId) {
        jdbc.update("DELETE FROM watched_episodes WHERE user_id = ? AND episode_id = ?", viewer, episodeId);
    }
}
