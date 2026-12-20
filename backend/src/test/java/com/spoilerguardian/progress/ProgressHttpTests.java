package com.spoilerguardian.progress;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.ThreadLocalRandom;

import com.spoilerguardian.TestViewer;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.skyscreamer.jsonassert.JSONAssert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class ProgressHttpTests {
    private static final String SHOWS = "/api/progress/shows";
    private static final String EPISODES = "/api/progress/episodes/";
    private final LocalDate today = LocalDate.now(ZoneOffset.UTC);
    private long source = ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE - 100);
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    private MockMvc mvc;
    private long show;
    private long season;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        show = jdbc.queryForObject("""
                INSERT INTO shows(tvmaze_id,title,source_url) VALUES (?, 'Test show', 'https://example.org')
                RETURNING id
                """, Long.class, source++);
        season = addSeason(1);
    }

    private long addSeason(int number) {
        return jdbc.queryForObject("""
                INSERT INTO seasons(tvmaze_id,show_id,season_number) VALUES (?,?,?) RETURNING id
                """, Long.class, source++, show, number);
    }

    private long episode(Integer number, String type, LocalDate aired) {
        return jdbc.queryForObject("""
                INSERT INTO episodes(tvmaze_id,season_id,episode_number,episode_type,aired_on,title)
                VALUES (?,?,?,?,?,'Hidden title') RETURNING id
                """, Long.class, source++, season, number, type, aired);
    }

    private void mark(String auth, long id) throws Exception {
        mvc.perform(put(EPISODES + id).header("Authorization", auth)).andExpect(status().isNoContent());
    }

    private String read(String auth, String suffix) throws Exception {
        return mvc.perform(get(SHOWS + suffix).header("Authorization", auth)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
    }

    private void check(String auth, String state, int watched, int total, Long... ids) throws Exception {
        assertEquals("""
                {"summary":{"showId":%d,"title":"Test show","status":"%s","watchedRegular":%d,"totalRegular":%d},
                 "watchedEpisodeIds":%s,"saved":false}
                """.formatted(show, state, watched, total, json.writeValueAsString(ids)), read(auth, "/" + show), true);
    }

    @Test
    void bothSpecialTypesAreTrackableButOptionalEvenWithNumbers() throws Exception {
        String auth = TestViewer.login(mvc, json);
        long regular = episode(1, "regular", today);
        long special = episode(2, "significant_special", today);
        long extra = episode(null, "insignificant_special", today);
        mark(auth, special);
        check(auth, "NOT_STARTED", 0, 1, special);
        mark(auth, regular);
        check(auth, "COMPLETED", 1, 1, regular, special);
        mark(auth, extra);
        check(auth, "COMPLETED", 1, 1, regular, special, extra);
        assertThat(read(auth, "")).contains("COMPLETED").doesNotContain("Hidden title", "watchedEpisodeIds");
    }

    @Test
    void gapsAcrossSeasonsAndRepeatedToggles() throws Exception {
        String auth = TestViewer.login(mvc, json);
        long first = episode(1, "regular", today.minusDays(3));
        long skipped = episode(2, "regular", today.minusDays(2));
        season = addSeason(2);
        long latest = episode(1, "regular", today);
        mark(auth, latest);
        mark(auth, latest);
        mark(auth, first);
        check(auth, "IN_PROGRESS", 2, 3, first, latest);
        mark(auth, skipped);
        check(auth, "COMPLETED", 3, 3, first, skipped, latest);
        for (int i = 0; i < 2; i++) {
            mvc.perform(delete(EPISODES + skipped).header("Authorization", auth)).andExpect(status().isNoContent());
        }
        check(auth, "IN_PROGRESS", 2, 3, first, latest);
    }

    @Test
    void noCompletionForZeroEligibleEpisodesOrUnknownTypes() throws Exception {
        String auth = TestViewer.login(mvc, json);
        check(auth, "NOT_STARTED", 0, 0);
        long extra = episode(null, "significant_special", today);
        mark(auth, extra);
        check(auth, "NOT_STARTED", 0, 0, extra);
        episode(1, null, today);
        check(auth, "UNKNOWN", 0, 0, extra);
    }

    @Test
    void onlyAiredRegularEpisodesCount() throws Exception {
        String auth = TestViewer.login(mvc, json);
        long aired = episode(1, "regular", today);
        long future = episode(2, "regular", today.plusDays(1));
        episode(3, "regular", null);
        mark(auth, aired);
        check(auth, "COMPLETED", 1, 1, aired);
        jdbc.update("UPDATE episodes SET aired_on = ? WHERE id = ?", today, future);
        check(auth, "IN_PROGRESS", 1, 2, aired);
    }

    @Test
    void anotherViewerCannotReadOrClearProgress() throws Exception {
        String viewer = TestViewer.login(mvc, json);
        String other = TestViewer.login(mvc, json);
        long first = episode(1, "regular", today);
        mark(viewer, first);
        long userId = jdbc.queryForObject("SELECT user_id FROM watched_episodes WHERE episode_id = ?", Long.class, first);
        assertEquals("""
                {"items":[],"page":0,"size":20,"hasNext":false}
                """, read(other, "?userId=" + userId), true);
        check(other, "NOT_STARTED", 0, 1);
        mvc.perform(delete(EPISODES + first + "?userId=" + userId).header("Authorization", other))
                .andExpect(status().isNoContent());
        check(viewer, "COMPLETED", 1, 1, first);
    }

    @Test
    void savedFlagBelongsToCurrentViewer() throws Exception {
        String viewer = TestViewer.login(mvc, json);
        mvc.perform(put("/api/watchlist/" + show).header("Authorization", viewer)).andExpect(status().isNoContent());
        assertThat(json.readTree(read(viewer, "/" + show)).get("saved").asBoolean()).isTrue();
        check(TestViewer.login(mvc, json), "NOT_STARTED", 0, 0);
    }

    @Test
    void requiresSessionAndValidCatalogIds() throws Exception {
        mvc.perform(get(SHOWS)).andExpect(status().isUnauthorized());
        mvc.perform(get(SHOWS + "/" + show)).andExpect(status().isUnauthorized());
        mvc.perform(put(EPISODES + "1")).andExpect(status().isUnauthorized());
        mvc.perform(delete(EPISODES + "1")).andExpect(status().isUnauthorized());
        String auth = TestViewer.login(mvc, json);
        mvc.perform(get(SHOWS + "?size=101").header("Authorization", auth)).andExpect(status().isBadRequest());
        mvc.perform(get(SHOWS + "/" + Long.MAX_VALUE).header("Authorization", auth)).andExpect(status().isNotFound());
        mvc.perform(put(EPISODES + Long.MAX_VALUE).header("Authorization", auth)).andExpect(status().isNotFound());
        mvc.perform(delete(EPISODES + "-1").header("Authorization", auth)).andExpect(status().isBadRequest());
    }
}
