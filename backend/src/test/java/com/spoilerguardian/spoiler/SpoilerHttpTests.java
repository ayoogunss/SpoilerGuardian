package com.spoilerguardian.spoiler;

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
class SpoilerHttpTests {
    private static final String TITLE = "/api/spoilers/episodes/";
    private static final String PROGRESS = "/api/progress/episodes/";
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    private MockMvc mvc;
    private long source = ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE - 100);
    private long show;
    private long season;
    private String viewer;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        viewer = TestViewer.login(mvc, json);
        show = newShow();
        season = newSeason(show, 1);
    }

    private long newShow() {
        return jdbc.queryForObject("""
                INSERT INTO shows(tvmaze_id,title,source_url) VALUES (?, 'Example', 'https://example.org')
                RETURNING id
                """, Long.class, source++);
    }

    private long newSeason(long showId, int number) {
        return jdbc.queryForObject("""
                INSERT INTO seasons(tvmaze_id,show_id,season_number) VALUES (?,?,?) RETURNING id
                """, Long.class, source++, showId, number);
    }

    private long episode(long seasonId, Integer number, String type) {
        return jdbc.queryForObject("""
                INSERT INTO episodes(tvmaze_id, season_id, episode_number, episode_type, title, summary)
                VALUES (?,?,?,?, 'Secret ending', 'Hidden plot') RETURNING id
                """, Long.class, source++, seasonId, number, type);
    }

    private void watch(long id) throws Exception {
        mvc.perform(put(PROGRESS + id).header("Authorization", viewer)).andExpect(status().isNoContent());
    }

    private void locked(long id, String auth) throws Exception {
        mvc.perform(get(TITLE + id + "?reveal=true").header("Authorization", auth))
                .andExpect(status().isForbidden()).andExpect(content().string(""));
    }

    private void unlocked(long id) throws Exception {
        String body = mvc.perform(get(TITLE + id).header("Authorization", viewer))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertEquals("{\"id\":" + id + ",\"title\":\"Secret ending\"}", body, true);
    }

    @Test
    void accessPageOmitsTitlesAndOtherShowsAndRechecksViewer() throws Exception {
        long first = episode(season, 1, "regular");
        long skipped = episode(season, 2, "regular");
        long third = episode(season, 3, "regular");
        long extra = episode(season, null, "significant_special");
        long unrelated = episode(newSeason(newShow(), 1), 1, "regular");
        watch(first);
        watch(third);
        String path = TITLE + first + "/access?ids=" + first + "," + third + "," + extra + "," + unrelated;
        String result = mvc.perform(get(path).header("Authorization", viewer)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertEquals("""
                [{"id":%d,"unlocked":true,"special":false},{"id":%d,"unlocked":false,"special":false},
                 {"id":%d,"unlocked":false,"special":true}]
                """.formatted(first, third, extra), result, org.skyscreamer.jsonassert.JSONCompareMode.NON_EXTENSIBLE);
        watch(skipped);
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        String other = TestViewer.login(mvc, json);
        String locked = mvc.perform(get(path).header("Authorization", other)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(locked).doesNotContain("Secret ending", "Hidden plot", "\"unlocked\":true");
        mvc.perform(get(TITLE + first + "/access?ids=" + "1,".repeat(20) + "1").header("Authorization", viewer))
                .andExpect(status().isBadRequest());
    }

    @Test
    void fillingAGapUnlocksLaterEpisodesAndUndoRelocksThem() throws Exception {
        long first = episode(season, 1, "regular");
        long second = episode(season, 2, "regular");
        long skipped = episode(season, 3, "regular");
        long fourth = episode(season, 4, "regular");
        long next = episode(newSeason(show, 2), 1, "regular");
        watch(first);
        watch(second);
        watch(fourth);
        watch(next);
        unlocked(second);
        locked(skipped, viewer);
        locked(fourth, viewer);
        locked(next, viewer);
        watch(skipped);
        unlocked(fourth);
        unlocked(next);
        mvc.perform(delete(PROGRESS + skipped).header("Authorization", viewer)).andExpect(status().isNoContent());
        locked(fourth, viewer);
        locked(next, viewer);
    }

    @Test
    void accessIsSpecificToViewerAndShowAndSkipsSpecials() throws Exception {
        episode(newSeason(newShow(), 1), 1, "regular");
        episode(season, null, "significant_special");
        long first = episode(season, 1, "regular");
        watch(first);
        unlocked(first);
        locked(first, TestViewer.login(mvc, json));
    }

    @Test
    void revealIsOneResponseAndNeverMarksProgress() throws Exception {
        long id = episode(season, 1, "regular");
        locked(id, viewer);
        String body = mvc.perform(post(TITLE + id + "/reveal").header("Authorization", viewer))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertEquals("{\"id\":" + id + ",\"title\":\"Secret ending\"}", body, true);
        locked(id, viewer);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM watched_episodes WHERE episode_id = ?",
                Long.class, id)).isZero();
    }

    @Test
    void unknownTypeStaysProtectedAndPublicCatalogNeverIncludesTitle() throws Exception {
        long id = episode(season, 1, null);
        watch(id);
        locked(id, viewer);
        mvc.perform(post(TITLE + id + "/reveal").header("Authorization", viewer))
                .andExpect(status().isForbidden()).andExpect(content().string(""));
        String listing = mvc.perform(get("/api/shows/" + show + "/seasons/1/episodes"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(listing).doesNotContain("Secret ending", "Hidden plot");
    }

    @Test
    void unauthenticatedAndMissingTargetsReturnNoContent() throws Exception {
        long id = episode(season, 1, "regular");
        mvc.perform(get(TITLE + id)).andExpect(status().isUnauthorized()).andExpect(content().string(""));
        mvc.perform(post(TITLE + id + "/reveal")).andExpect(status().isUnauthorized()).andExpect(content().string(""));
        mvc.perform(get(TITLE + Long.MAX_VALUE).header("Authorization", viewer))
                .andExpect(status().isNotFound()).andExpect(content().string(""));
    }
}
