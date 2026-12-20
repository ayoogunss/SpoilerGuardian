package com.spoilerguardian.show;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.spoilerguardian.show.CatalogViews.*;

@Repository
class CatalogRepository {
    private final JdbcTemplate jdbc;

    CatalogRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<Listing> search(String query, int limit, long offset) {
        // strpos treats % and _ as ordinary characters, even in user input.
        return jdbc.query("""
                SELECT id, title, premiered_on, source_url FROM shows
                WHERE strpos(lower(title), lower(?)) > 0
                ORDER BY lower(title), id LIMIT ? OFFSET ?
                """, (rs, row) -> new Listing(rs.getLong("id"), rs.getString("title"),
                rs.getObject("premiered_on", LocalDate.class), rs.getString("source_url")), query, limit, offset);
    }

    Optional<Details> details(long id) {
        return jdbc.query("""
                SELECT id, title, premiered_on, source_url, summary,
                    ARRAY(SELECT g.name FROM show_genres sg JOIN genres g ON g.id = sg.genre_id
                          WHERE sg.show_id = shows.id ORDER BY lower(g.name)) AS genres
                FROM shows WHERE id = ?
                """, (rs, row) -> new Details(rs.getLong("id"), rs.getString("title"),
                rs.getObject("premiered_on", LocalDate.class), rs.getString("source_url"),
                rs.getString("summary"), List.of((String[]) rs.getArray("genres").getArray())), id)
                .stream().findFirst();
    }

    boolean exists(long id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM shows WHERE id = ?)",
                Boolean.class, id));
    }

    List<Season> seasons(long showId, int limit, long offset) {
        return jdbc.query("""
                SELECT id, season_number, premiered_on FROM seasons WHERE show_id = ?
                ORDER BY season_number LIMIT ? OFFSET ?
                """, (rs, row) -> new Season(rs.getLong("id"), rs.getInt("season_number"),
                rs.getObject("premiered_on", LocalDate.class)), showId, limit, offset);
    }

    Optional<Long> seasonId(long showId, int number) {
        return jdbc.queryForList("SELECT id FROM seasons WHERE show_id = ? AND season_number = ?",
                Long.class, showId, number).stream().findFirst();
    }

    List<Episode> episodes(long seasonId, int limit, long offset) {
        return jdbc.query("""
                SELECT id, episode_number, aired_on FROM episodes WHERE season_id = ?
                ORDER BY episode_number NULLS LAST, aired_on NULLS LAST, id LIMIT ? OFFSET ?
                """, (rs, row) -> new Episode(rs.getLong("id"), rs.getObject("episode_number", Integer.class),
                rs.getObject("aired_on", LocalDate.class)), seasonId, limit, offset);
    }
}
