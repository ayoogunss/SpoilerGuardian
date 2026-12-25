package com.spoilerguardian.show;

import java.sql.Statement;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
class ShowRepository {
    private final JdbcTemplate jdbc;

    private final ApplicationEventPublisher events;

    ShowRepository(JdbcTemplate jdbc, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    @Transactional
    public long save(Show show, List<TvMazeClient.Season> seasons, List<TvMazeClient.Episode> episodes) {
        // The upsert locks this show until its genre links are refreshed.
        long id = jdbc.queryForObject("""
                INSERT INTO shows (tvmaze_id, title, summary, premiered_on, source_url)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (tvmaze_id) DO UPDATE SET
                    title = excluded.title, summary = excluded.summary,
                    premiered_on = excluded.premiered_on, source_url = excluded.source_url
                RETURNING id
                """, Long.class, show.tvmazeId(), show.title(), show.summary(),
                show.premieredOn(), show.sourceUrl());
        jdbc.update("DELETE FROM show_genres WHERE show_id = ?", id);
        for (String name : show.genres()) {
            jdbc.update("INSERT INTO genres (name) VALUES (?) ON CONFLICT DO NOTHING", name);
            jdbc.update("""
                    INSERT INTO show_genres (show_id, genre_id)
                    SELECT ?, id FROM genres WHERE lower(name) = lower(?)
                    ON CONFLICT DO NOTHING
                    """, id, name);
        }
        var seasonIds = new HashMap<Integer, Long>();
        for (var season : seasons) {
            var ids = jdbc.queryForList("""
                    INSERT INTO seasons (show_id, tvmaze_id, season_number, title, premiered_on)
                    VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT (tvmaze_id) DO UPDATE SET
                        season_number = excluded.season_number, title = excluded.title,
                        premiered_on = excluded.premiered_on
                    WHERE seasons.show_id = excluded.show_id
                    RETURNING id
                    """, Long.class, id, season.id(), season.number(), season.name(), season.premiereDate());
            if (ids.isEmpty()) {
                throw new DataIntegrityViolationException("Season belongs to another show");
            }
            seasonIds.put(season.number(), ids.getFirst());
        }

        // Episode numbers repeat across seasons. Use the local season ID for the foreign key.
        int[] counts = jdbc.batchUpdate("""
                INSERT INTO episodes (season_id, tvmaze_id, episode_number, title, aired_on, episode_type)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (tvmaze_id) DO UPDATE SET
                    episode_number = excluded.episode_number, title = excluded.title, aired_on = excluded.aired_on,
                    episode_type = excluded.episode_type
                WHERE episodes.season_id = excluded.season_id
                """, episodes.stream().map(episode -> new Object[]{
                        seasonIds.get(episode.season()), episode.id(), episode.number(),
                        episode.name(), episode.airdate(), episode.type()
                }).toList());
        if (Arrays.stream(counts).anyMatch(count -> count != 1 && count != Statement.SUCCESS_NO_INFO)) {
            throw new DataIntegrityViolationException("Episode belongs to another season");
        }
        events.publishEvent(new ShowCache.Imported(id));
        return id;
    }
}
