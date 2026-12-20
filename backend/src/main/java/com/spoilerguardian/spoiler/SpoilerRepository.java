package com.spoilerguardian.spoiler;

import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class SpoilerRepository {
    private final JdbcTemplate jdbc;

    SpoilerRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<SequentialPolicy.Episode> throughSeason(long viewer, long targetId) {
        return jdbc.query("""
                SELECT e.id, s.season_number, e.episode_number, e.aired_on, e.episode_type,
                       w.episode_id IS NOT NULL AS watched
                FROM episodes target
                JOIN seasons current_season ON current_season.id = target.season_id
                JOIN seasons s ON s.show_id = current_season.show_id
                    AND s.season_number <= current_season.season_number
                JOIN episodes e ON e.season_id = s.id
                LEFT JOIN watched_episodes w ON w.episode_id = e.id AND w.user_id = ?
                WHERE target.id = ?
                """, (rs, row) -> new SequentialPolicy.Episode(
                rs.getLong("id"), rs.getInt("season_number"), rs.getObject("episode_number", Integer.class),
                rs.getObject("aired_on", LocalDate.class), rs.getString("episode_type"), rs.getBoolean("watched")),
                viewer, targetId);
    }

    String title(long episodeId) {
        return jdbc.queryForObject("SELECT title FROM episodes WHERE id = ?", String.class, episodeId);
    }
}
