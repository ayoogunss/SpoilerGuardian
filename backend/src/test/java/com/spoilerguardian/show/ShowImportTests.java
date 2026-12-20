package com.spoilerguardian.show;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class ShowImportTests {
    @Autowired
    private ShowRepository repository;
    @Autowired
    private JdbcTemplate jdbc;
    private final long source = ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE);
    private final String url = "https://www.tvmaze.com/shows/" + source + "/example";
    private final TvMazeClient client = mock(TvMazeClient.class);

    @Test
    void extractsTextAndStoresDateAndAttribution() {
        var date = LocalDate.of(2020, 2, 29);
        when(client.fetch(source)).thenReturn(new TvMazeShowResponse(source, "Example", url, date,
                "<p>A &amp; <b>B</b></p><script>hidden()</script>", null));
        long id = new ShowService(client, repository).importShow(source);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM shows WHERE id = ? AND summary = 'A & B'
                AND premiered_on = ? AND source_url = ?
                """, Integer.class, id, date, url)).isOne();
        assertThat(genres(id)).isEmpty();
    }

    @Test
    void reimportKeepsIdAndReplacesGenreLinks() {
        when(client.fetch(source)).thenReturn(
                new TvMazeShowResponse(source, "Original", url, null, null, List.of("Drama", " drama ", " ")),
                new TvMazeShowResponse(source, "Updated", url, null, null, List.of("Comedy")));
        var service = new ShowService(client, repository);
        long id = service.importShow(source);
        assertThat(genres(id)).containsExactly("drama");
        assertThat(service.importShow(source)).isEqualTo(id);
        assertThat(genres(id)).containsExactly("comedy");
        assertThat(jdbc.queryForObject("SELECT title FROM shows WHERE tvmaze_id = ?", String.class, source))
                .isEqualTo("Updated");
    }

    private List<String> genres(long id) {
        return jdbc.queryForList("""
                SELECT lower(g.name) FROM genres g JOIN show_genres sg ON sg.genre_id = g.id
                WHERE sg.show_id = ?
                """, String.class, id);
    }

    @Test
    void repeatImportPreservesLocalIdsAcrossSeasonsAndUnnumberedSpecials() {
        when(client.fetch(source)).thenReturn(new TvMazeShowResponse(source, "Test", url, null, null, null));
        when(client.seasons(source)).thenReturn(List.of(
                new TvMazeClient.Season(source, 1, null, null),
                new TvMazeClient.Season(source - 1, 2, "Return", null)));
        when(client.episodes(source)).thenReturn(List.of(
                new TvMazeClient.Episode(source, 1, 1, "Pilot", null, "regular"),
                new TvMazeClient.Episode(source - 1, 2, 1, "Return", LocalDate.of(2025, 1, 1), "regular"),
                new TvMazeClient.Episode(source - 2, 2, null, null, null, "insignificant_special"),
                new TvMazeClient.Episode(source - 3, 2, null, null, null, "insignificant_special")));
        var service = new ShowService(client, repository);
        long show = service.importShow(source);
        String sql = """
                SELECT s.id AS season_id, e.id AS episode_id, s.season_number, e.episode_number, e.title, e.aired_on, e.episode_type
                FROM seasons s JOIN episodes e ON e.season_id = s.id
                WHERE s.show_id = ? ORDER BY e.tvmaze_id DESC
                """;
        var rows = jdbc.queryForList(sql, show);
        assertThat(rows).hasSize(4);
        assertThat(rows.get(0)).containsEntry("season_number", 1).containsEntry("episode_number", 1);
        assertThat(rows.get(1)).containsEntry("season_number", 2).containsEntry("episode_number", 1);
        assertThat(rows.get(2)).containsEntry("episode_number", null).containsEntry("episode_type", "insignificant_special");
        service.importShow(source);
        assertThat(jdbc.queryForList(sql, show)).isEqualTo(rows);
    }

    @Test
    void refusesToOverwriteEpisodeUnderDifferentSeason() {
        when(client.fetch(source)).thenReturn(new TvMazeShowResponse(source, "Test", url, null, null, null));
        when(client.seasons(source)).thenReturn(List.of(
                new TvMazeClient.Season(source, 1, null, null),
                new TvMazeClient.Season(source - 1, 2, null, null)));
        when(client.episodes(source)).thenReturn(List.of(new TvMazeClient.Episode(source, 1, 1, "First", null, "regular")))
                .thenReturn(List.of(new TvMazeClient.Episode(source, 2, 1, "Wrong", null, "regular")));
        var service = new ShowService(client, repository);
        service.importShow(source);
        assertThatThrownBy(() -> service.importShow(source)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT title FROM episodes WHERE tvmaze_id = ?", String.class, source))
                .isEqualTo("First");
    }
}
