package com.spoilerguardian.show;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.skyscreamer.jsonassert.JSONAssert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class CatalogHttpTests {
    @Autowired
    private JdbcTemplate jdbc;
    private MockMvc mvc;
    private final String title = "Demo" + UUID.randomUUID();
    private long source = ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE - 100);
    private long id;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
        id = show(title);
    }

    private long show(String name) {
        return jdbc.queryForObject("""
                INSERT INTO shows(tvmaze_id,title,source_url,summary)
                VALUES (?,?,'https://www.tvmaze.com/shows/42','Overview') RETURNING id
                """, Long.class, source++, name);
    }

    private long season(long show, int number) {
        return jdbc.queryForObject("""
                INSERT INTO seasons(show_id, tvmaze_id, season_number, title)
                VALUES (?,?,?,'Secret season') RETURNING id
                """, Long.class, show, source++, number);
    }

    private long episode(long season, Integer number) {
        return jdbc.queryForObject("""
                INSERT INTO episodes(season_id,tvmaze_id,episode_number,title,summary)
                VALUES (?,?,?,'Secret episode','Secret ending') RETURNING id
                """, Long.class, season, source++, number);
    }

    private String read(String path, int expected) throws Exception {
        return mvc.perform(get("/api/shows" + path)).andExpect(status().is(expected))
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void browseUsesDefaultsAndEmptySearchReturnsAnEmptyPage() throws Exception {
        assertThat(read("", 200)).contains("\"page\":0", "\"size\":20");
        assertEquals("""
                {"items":[],"page":0,"size":20,"hasNext":false}
                """, read("?query=missing" + title, 200), true);
    }

    @Test
    void searchIsCaseInsensitiveWithStablePagingForIdenticalTitles() throws Exception {
        long second = show(title);
        String path = "?query=" + title.toUpperCase(java.util.Locale.ROOT) + "&size=1";
        assertThat(read(path, 200)).contains("\"id\":" + id + ",", "\"hasNext\":true")
                .doesNotContain("Overview");
        assertThat(read(path + "&page=1", 200)).contains("\"id\":" + second + ",", "\"hasNext\":false");
    }

    @Test
    void wildcardCharactersAreLiteral() throws Exception {
        show(title + "A");
        assertThat(read("?query=" + title + "_", 200)).contains("\"items\":[]");
    }

    @Test
    void detailsIncludeAttributionAndGenres() throws Exception {
        String genre = "Genre" + UUID.randomUUID();
        long genreId = jdbc.queryForObject("INSERT INTO genres(name) VALUES (?) RETURNING id", Long.class, genre);
        jdbc.update("INSERT INTO show_genres(show_id,genre_id) VALUES (?,?)", id, genreId);
        assertEquals("""
                {"id":%d,"title":"%s","sourceUrl":"https://www.tvmaze.com/shows/42",
                 "summary":"Overview","genres":["%s"],"premieredOn":null}
                """.formatted(id, title, genre), read("/" + id, 200), true);
    }

    @Test
    void onlySafeFieldsAreReturnedAndSpecialsFollowNumberedEpisodes() throws Exception {
        long season = season(id, 1);
        long special = episode(season, null);
        long first = episode(season, 1);
        episode(season(show("Other"), 1), 2);
        String path = "/" + id + "/seasons";
        assertEquals("""
                {"items":[{"id":%d,"number":1,"premieredOn":null}],"page":0,"size":20,"hasNext":false}
                """.formatted(season), read(path, 200), true);
        assertEquals("""
                {"items":[{"id":%d,"number":1,"airedOn":null}],"page":0,"size":1,"hasNext":true}
                """.formatted(first), read(path + "/1/episodes?size=1", 200), true);
        assertEquals("""
                {"items":[{"id":%d,"number":null,"airedOn":null}],"page":1,"size":1,"hasNext":false}
                """.formatted(special), read(path + "/1/episodes?size=1&page=1", 200), true);
    }

    @Test
    void missingParentDiffersFromAnEmptyCollection() throws Exception {
        String path = "/" + id + "/seasons";
        assertThat(read(path, 200)).contains("\"items\":[]");
        season(show("Other"), 7);
        assertThat(read(path + "/7/episodes", 404)).contains("not found");
        read("/9223372036854775807", 404);
        read("/9223372036854775807/seasons", 404);
    }

    @Test
    void rejectsInvalidInputs() throws Exception {
        for (String path : new String[]{"?page=-1", "?size=0", "?size=101", "?size=abc",
                "?query=" + "a".repeat(101), "/0", "/abc", "/" + id + "/seasons/-1/episodes"}) {
            assertEquals("{\"error\":\"Invalid catalog parameters\"}", read(path, 400), true);
        }
    }

    @Test
    void anonymousWritesAndUnlistedSubroutesRemainBlocked() throws Exception {
        mvc.perform(post("/api/shows")).andExpect(status().isUnauthorized());
        read("/" + id + "/discussions", 401);
    }
}
