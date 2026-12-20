package com.spoilerguardian.show;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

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
class CatalogSchemaTests {
    @Autowired
    private JdbcTemplate jdbc;

    private long sourceId() {
        return ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE);
    }

    private long show(long sourceId) {
        return jdbc.queryForObject("""
                INSERT INTO shows (tvmaze_id, title, source_url)
                VALUES (?, 'Test series', 'https://example.org/test') RETURNING id
                """, Long.class, sourceId);
    }

    private long season(long showId, int number) {
        return jdbc.queryForObject("""
                INSERT INTO seasons (show_id, tvmaze_id, season_number)
                VALUES (?, ?, ?) RETURNING id
                """, Long.class, showId, sourceId(), number);
    }

    private long episode(long seasonId, long sourceId, Integer number) {
        return jdbc.queryForObject("""
                INSERT INTO episodes (season_id, tvmaze_id, episode_number)
                VALUES (?, ?, ?) RETURNING id
                """, Long.class, seasonId, sourceId, number);
    }

    @Test
    void episodeNumbersRestartEachSeasonButCannotRepeatWithinOneSeason() {
        long show = show(sourceId());
        long first = season(show, 1);
        long second = season(show, 2);
        long premiere = episode(first, sourceId(), 1);
        assertThat(episode(second, sourceId(), 1)).isNotEqualTo(premiere);
        assertThatThrownBy(() -> episode(first, sourceId(), 1)).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void seasonNumbersAreUniqueWithinEachShow() {
        long first = show(sourceId());
        long second = show(sourceId());
        assertThat(season(first, 1)).isNotEqualTo(season(second, 1));
        assertThatThrownBy(() -> season(first, 1)).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void duplicateImportsAreIdentifiedByProviderIdRatherThanTitle() {
        long providerId = sourceId();
        assertThat(show(providerId)).isNotEqualTo(show(sourceId()));
        assertThatThrownBy(() -> show(providerId)).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void unnumberedEpisodesStillHaveUniqueProviderIdentities() {
        long season = season(show(sourceId()), 1);
        long special = sourceId();
        assertThat(episode(season, special, null)).isNotEqualTo(episode(season, sourceId(), null));
        assertThatThrownBy(() -> episode(season, special, null)).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void missingSeasonCannotReceiveEpisodes() {
        assertThatThrownBy(() -> episode(-1, sourceId(), 1))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasRootCauseInstanceOf(java.sql.SQLException.class);
    }

    @Test
    void showsCanShareGenresWithoutDuplicateLinks() {
        long first = show(sourceId());
        long second = show(sourceId());
        long genre = jdbc.queryForObject("INSERT INTO genres (name) VALUES (?) RETURNING id",
                Long.class, UUID.randomUUID().toString());
        String insert = "INSERT INTO show_genres (show_id, genre_id) VALUES (?, ?)";
        jdbc.update(insert, first, genre);
        jdbc.update(insert, second, genre);
        assertThatThrownBy(() -> jdbc.update(insert, first, genre)).isInstanceOf(DuplicateKeyException.class);
    }
}
