package com.spoilerguardian.watchlist;

import com.spoilerguardian.TestViewer;
import java.util.concurrent.ThreadLocalRandom;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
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
class WatchlistHttpTests {
    private static final String PATH = "/api/watchlist";
    private static final String EMPTY = """
            {"items":[],"page":0,"size":20,"hasNext":false}
            """;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    private MockMvc mvc;
    private long showId;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        showId = show("Saved series");
    }

    private long show(String title) {
        return jdbc.queryForObject("""
                INSERT INTO shows (tvmaze_id, title, source_url, summary)
                VALUES (?, ?, 'https://www.tvmaze.com/shows/42', 'Private plot marker') RETURNING id
                """, Long.class, ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE), title);
    }

    private void save(String auth, long id) throws Exception {
        mvc.perform(put(PATH + "/" + id).header("Authorization", auth)).andExpect(status().isNoContent());
    }

    private String list(String auth, String query) throws Exception {
        return mvc.perform(get(PATH + query).header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void requiresAuthenticationForEveryAction() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(put(PATH + "/" + showId)).andExpect(status().isUnauthorized());
        mvc.perform(delete(PATH + "/" + showId)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).header("Authorization", "Bearer invalid")).andExpect(status().isUnauthorized());
    }

    @Test
    void repeatSavesAndRemovalsAreIdempotent() throws Exception {
        String auth = TestViewer.login(mvc, json);
        save(auth, showId);
        String original = list(auth, "");
        var items = json.readTree(original).get("items");
        assertThat(items.size()).isOne();
        assertThat(items.get(0).get("id").asLong()).isEqualTo(showId);
        assertThat(original).contains("Saved series", "addedAt").doesNotContain("userId", "summary", "Private plot marker");
        save(auth, showId);
        assertThat(list(auth, "")).isEqualTo(original);
        for (int i = 0; i < 2; i++) {
            mvc.perform(delete(PATH + "/" + showId).header("Authorization", auth))
                    .andExpect(status().isNoContent());
        }
        assertEquals(EMPTY, list(auth, ""), true);
    }

    @Test
    void otherViewerCannotReadAddOrRemoveForOwner() throws Exception {
        String owner = TestViewer.login(mvc, json);
        String other = TestViewer.login(mvc, json);
        save(owner, showId);
        String before = list(owner, "");
        long ownerId = jdbc.queryForObject("SELECT user_id FROM watchlist_entries WHERE show_id = ?",
                Long.class, showId);
        String forged = "?userId=" + ownerId;
        assertEquals(EMPTY, list(other, forged), true);
        mvc.perform(get("/api/users/" + ownerId + "/watchlist").header("Authorization", other))
                .andExpect(status().isForbidden());
        mvc.perform(put(PATH + "/" + show("Other series") + forged).header("Authorization", other)
                .contentType(MediaType.APPLICATION_JSON).content("{\"userId\":" + ownerId + "}"))
                .andExpect(status().isNoContent());
        save(other, showId);
        mvc.perform(delete(PATH + "/" + showId + forged).header("Authorization", other))
                .andExpect(status().isNoContent());
        assertThat(list(other, "")).contains("Other series").doesNotContain("Saved series");
        assertThat(list(owner, "")).isEqualTo(before);
    }

    @Test
    void pagingUsesStableTieBreakerForEqualTimestamps() throws Exception {
        String auth = TestViewer.login(mvc, json);
        save(auth, showId);
        save(auth, show("Second series"));
        assertThat(list(auth, "?size=1")).contains("Second series", "\"hasNext\":true").doesNotContain("Saved series");
        assertThat(list(auth, "?size=1&page=1")).contains("Saved series", "\"hasNext\":false")
                .doesNotContain("Second series");
    }

    @Test
    void rejectsBadParametersAndMissingShowsWithoutSaving() throws Exception {
        String auth = TestViewer.login(mvc, json);
        for (String query : new String[]{"?page=-1", "?size=0", "?size=101", "?size=abc"}) {
            mvc.perform(get(PATH + query).header("Authorization", auth)).andExpect(status().isBadRequest());
        }
        mvc.perform(delete(PATH + "/0").header("Authorization", auth)).andExpect(status().isBadRequest());
        mvc.perform(put(PATH + "/abc").header("Authorization", auth)).andExpect(status().isBadRequest());
        mvc.perform(put(PATH + "/" + Long.MAX_VALUE).header("Authorization", auth)).andExpect(status().isNotFound());
        assertEquals(EMPTY, list(auth, ""), true);
    }

    @Test
    void loggedOutSessionCannotRetrieveSavedShows() throws Exception {
        String auth = TestViewer.login(mvc, json);
        save(auth, showId);
        mvc.perform(post("/api/auth/logout").header("Authorization", auth)).andExpect(status().isNoContent());
        String body = mvc.perform(get(PATH).header("Authorization", auth)).andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("Saved series");
    }
}
