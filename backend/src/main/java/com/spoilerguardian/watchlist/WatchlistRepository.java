package com.spoilerguardian.watchlist;

import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class WatchlistRepository {
    private final JdbcTemplate jdbc;

    WatchlistRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<WatchlistItem> list(long viewer, int limit, long offset) {
        return jdbc.query("""
                SELECT s.id, s.title, s.premiered_on, s.source_url, w.added_at
                FROM watchlist_entries w JOIN shows s ON s.id = w.show_id
                WHERE w.user_id = ?
                ORDER BY w.added_at DESC, w.show_id DESC LIMIT ? OFFSET ?
                """, (rs, row) -> new WatchlistItem(rs.getLong("id"), rs.getString("title"),
                rs.getObject("premiered_on", LocalDate.class), rs.getString("source_url"),
                rs.getTimestamp("added_at").toInstant()), viewer, limit, offset);
    }

    boolean showExists(long showId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM shows WHERE id = ?)",
                Boolean.class, showId));
    }

    void save(long viewer, long showId) {
        jdbc.update("""
                INSERT INTO watchlist_entries (user_id, show_id) VALUES (?, ?)
                ON CONFLICT (user_id, show_id) DO NOTHING
                """, viewer, showId);
    }

    void remove(long viewer, long showId) {
        jdbc.update("DELETE FROM watchlist_entries WHERE user_id = ? AND show_id = ?", viewer, showId);
    }
}
