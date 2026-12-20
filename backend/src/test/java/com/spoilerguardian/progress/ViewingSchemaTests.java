package com.spoilerguardian.progress;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class ViewingSchemaTests {
    @Autowired
    private JdbcTemplate jdbc;
    private long viewer;
    private long show;
    private long source = ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE - 10);

    @BeforeEach
    void setup() {
        viewer = newViewer();
        show = jdbc.queryForObject("""
                INSERT INTO shows (tvmaze_id, title, source_url)
                VALUES (?, 'Example', 'https://example.org/test') RETURNING id
                """, Long.class, source++);
    }

    private long newViewer() {
        String name = "viewer" + UUID.randomUUID().toString().substring(0, 12);
        return jdbc.queryForObject("""
                INSERT INTO users (username, email, password_hash)
                VALUES (?, ?, 'test-only-placeholder') RETURNING id
                """, Long.class, name, name + "@example.com");
    }

    private long season(int number) {
        return jdbc.queryForObject("""
                INSERT INTO seasons (show_id, tvmaze_id, season_number) VALUES (?, ?, ?) RETURNING id
                """, Long.class, show, source++, number);
    }

    private long episode(long season, int number) {
        return jdbc.queryForObject("""
                INSERT INTO episodes (season_id, tvmaze_id, episode_number) VALUES (?, ?, ?) RETURNING id
                """, Long.class, season, source++, number);
    }

    private void save(long userId, long showId) {
        jdbc.update("INSERT INTO watchlist_entries (user_id, show_id) VALUES (?, ?)", userId, showId);
    }

    private void watch(long userId, long episodeId) {
        jdbc.update("INSERT INTO watched_episodes (user_id, episode_id) VALUES (?, ?)", userId, episodeId);
    }

    @Test
    void aShowCanOnlyBeSavedOncePerViewer() {
        save(viewer, show);
        assertThatThrownBy(() -> save(viewer, show)).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void anEpisodeCanOnlyBeWatchedOncePerViewer() {
        long first = episode(season(1), 1);
        watch(viewer, first);
        assertThatThrownBy(() -> watch(viewer, first)).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void skippedEpisodesStayUnmarkedAcrossSeasons() {
        long seasonOne = season(1);
        long first = episode(seasonOne, 1);
        episode(seasonOne, 2);
        long third = episode(seasonOne, 3);
        long nextSeason = episode(season(2), 1);
        watch(viewer, third);
        watch(viewer, nextSeason);
        watch(viewer, first);
        assertThat(jdbc.queryForList("SELECT episode_id FROM watched_episodes WHERE user_id = ?",
                Long.class, viewer)).containsExactlyInAnyOrder(first, third, nextSeason);
    }

    @Test
    void removingAShowPreservesHistoryAndOtherViewersEntry() {
        long other = newViewer();
        long first = episode(season(1), 1);
        save(viewer, show);
        save(other, show);
        watch(viewer, first);
        watch(other, first);
        jdbc.update("DELETE FROM watchlist_entries WHERE user_id = ? AND show_id = ?", viewer, show);
        assertThat(jdbc.queryForList("SELECT user_id FROM watchlist_entries WHERE show_id = ?",
                Long.class, show)).containsExactly(other);
        assertThat(jdbc.queryForList("SELECT user_id FROM watched_episodes WHERE episode_id = ?",
                Long.class, first)).containsExactlyInAnyOrder(viewer, other);
    }

    @Test
    void rejectsUnknownShows() {
        assertThatThrownBy(() -> save(viewer, -1)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsUnknownEpisodes() {
        assertThatThrownBy(() -> watch(viewer, -1)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsUnknownOwners() {
        assertThatThrownBy(() -> save(-1, show)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void applicationCannotReassignRowsOrSupplyTimestamps() {
        assertThat(jdbc.queryForObject("""
                SELECT has_any_column_privilege('watchlist_entries', 'UPDATE')
                    OR has_any_column_privilege('watched_episodes', 'UPDATE')
                    OR has_column_privilege('watchlist_entries', 'added_at', 'INSERT')
                    OR has_column_privilege('watched_episodes', 'watched_at', 'INSERT')
                """, Boolean.class)).isFalse();
    }
}
