package com.spoilerguardian.discussion;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.spoilerguardian.TestViewer;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.skyscreamer.jsonassert.JSONAssert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class DiscussionHttpTests {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    @Autowired private PasswordEncoder passwordEncoder;
    private MockMvc mvc;
    private long first;
    private String author;
    private String other;
    private String moderator;
    private long moderatorId;
    private JdbcTemplate migrationJdbc;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context, @Autowired Environment env) throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        long source = ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE - 1);
        long show = jdbc.queryForObject("""
                INSERT INTO shows(tvmaze_id,title,source_url) VALUES(?,'Test','https://example.org') RETURNING id
                """, Long.class, source);
        long season = jdbc.queryForObject("""
                INSERT INTO seasons(tvmaze_id,show_id,season_number) VALUES(?,?,1) RETURNING id
                """, Long.class, source, show);
        first = jdbc.queryForObject("""
                INSERT INTO episodes(tvmaze_id,season_id,episode_number,episode_type) VALUES(?,?,1,'regular') RETURNING id
                """, Long.class, source, season);
        author = TestViewer.login(mvc, json);
        other = TestViewer.login(mvc, json);
        watch(author, first);
        watch(other, first);

        var admin = new DriverManagerDataSource(env.getRequiredProperty("spring.datasource.url"),
                env.getRequiredProperty("spring.flyway.user"), env.getRequiredProperty("spring.flyway.password"));
        migrationJdbc = new JdbcTemplate(admin);
        String name = "moderator" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String email = name + "@example.org";
        String password = UUID.randomUUID().toString();
        moderatorId = migrationJdbc.queryForObject("""
                INSERT INTO users(username,email,password_hash,role) VALUES (?,?,?,'MODERATOR') RETURNING id
                """, Long.class, name, email, passwordEncoder.encode(password));
        String login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        moderator = "Bearer " + json.readTree(login).get("accessToken").asString();
        watch(moderator, first);
    }

    @AfterTransaction
    void removeModeratorFixture() {
        if (migrationJdbc != null && moderatorId != 0) migrationJdbc.update("DELETE FROM users WHERE id=?", moderatorId);
    }

    private String path(long episode) { return "/api/discussions/" + episode + "/posts"; }

    private void watch(String token, long episode) throws Exception {
        mvc.perform(put("/api/progress/episodes/" + episode).header("Authorization", token))
                .andExpect(status().isNoContent());
    }

    private long submit(String token, UUID key, String body) throws Exception {
        String result = mvc.perform(post(path(first)).header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("requestId", key, "body", body))))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return json.readTree(result).get("id").asLong();
    }

    private void review(long post, int revision, String decision) throws Exception {
        mvc.perform(post("/api/moderation/posts/" + post + "/review").header("Authorization", moderator)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("revision", revision, "decision", decision))))
                .andExpect(status().isOk());
    }

    private String feed(String token, String query) throws Exception {
        return mvc.perform(get(path(first) + query).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void moderationAndOwnerEditsAreRevisionSafe() throws Exception {
        long id = submit(author, UUID.randomUUID(), "original");
        assertThat(feed(author, "")).doesNotContain("original");
        mvc.perform(post("/api/moderation/posts/" + id + "/review").header("Authorization", author)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":1,\"decision\":\"EPISODE_ONLY\"}"))
                .andExpect(status().isForbidden());
        review(id, 1, "EPISODE_ONLY");
        review(id, 1, "EPISODE_ONLY");
        assertThat(feed(other, "")).contains("original");
        mvc.perform(put(path(first) + "/" + id).header("Authorization", other).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedRevision\":1,\"body\":\"foreign edit\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(put(path(first) + "/" + id).header("Authorization", author).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedRevision\":9,\"body\":\"stale\"}"))
                .andExpect(status().isConflict());
        mvc.perform(put(path(first) + "/" + id).header("Authorization", author).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedRevision\":1,\"body\":\"edited text\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/moderation/posts/" + id + "/review").header("Authorization", moderator)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":1,\"decision\":\"EPISODE_ONLY\"}"))
                .andExpect(status().isConflict());
        assertThat(feed(other, "")).doesNotContain("original", "edited text");
        review(id, 2, "EPISODE_ONLY");
        assertThat(feed(author, "")).contains("edited text").doesNotContain("original");
        mvc.perform(post("/api/moderation/posts/" + id + "/review").header("Authorization", moderator)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":2,\"decision\":\"BLOCKED\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void pendingAndBlockedContentStayHiddenAndUnwatchLocksTheThread() throws Exception {
        long id = submit(author, UUID.randomUUID(), "protected marker");
        assertEquals("{\"items\":[],\"nextBefore\":null}", feed(author, ""), true);
        review(id, 1, "BLOCKED");
        assertThat(feed(other, "")).doesNotContain("protected marker");
        mvc.perform(delete("/api/progress/episodes/" + first).header("Authorization", other))
                .andExpect(status().isNoContent());
        mvc.perform(get(path(first)).header("Authorization", other)).andExpect(status().isForbidden())
                .andExpect(content().string(""));
    }

    @Test
    void duplicateSubmissionIsIdempotentAndConflictsOnDifferentBody() throws Exception {
        UUID key = UUID.randomUUID();
        long id = submit(author, key, "same request");
        assertThat(submit(author, key, "same request")).isEqualTo(id);
        mvc.perform(post(path(first)).header("Authorization", author).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("requestId", key, "body", "different"))))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM posts WHERE request_id=?", Long.class, key)).isOne();
    }

    @Test
    void cursorPagesDoNotRepeatItems() throws Exception {
        long a = submit(author, UUID.randomUUID(), "old");
        review(a, 1, "EPISODE_ONLY");
        long b = submit(author, UUID.randomUUID(), "middle");
        review(b, 1, "EPISODE_ONLY");
        String oldest = feed(other, "?sort=OLDEST&size=1");
        assertThat(json.readTree(oldest).get("nextBefore").asLong()).isEqualTo(a);
        assertThat(feed(other, "?sort=OLDEST&size=1&before=" + a)).contains("middle").doesNotContain("old");
        String page = feed(author, "?size=1");
        assertThat(json.readTree(page).get("nextBefore").asLong()).isEqualTo(b);
        assertThat(feed(author, "?size=1&before=" + b)).contains("old").doesNotContain("middle");
    }

    @Test
    void reactionsAndReportsAreIdempotentAndModerationQueueIsPrivate() throws Exception {
        long id = submit(author, UUID.randomUUID(), "approved");
        review(id, 1, "EPISODE_ONLY");
        for (int i = 0; i < 2; i++) mvc.perform(put(path(first) + "/" + id + "/reaction")
                        .header("Authorization", other).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reaction\":\"LIKE\"}"))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_reactions WHERE post_id=?", Long.class, id)).isOne();
        mvc.perform(delete(path(first) + "/" + id + "/reaction").header("Authorization", other))
                .andExpect(status().isNoContent());
        for (int i = 0; i < 2; i++) mvc.perform(post(path(first) + "/" + id + "/report")
                        .header("Authorization", other).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":1,\"reason\":\"SPOILER\",\"details\":\"maybe\"}"))
                .andExpect(status().isAccepted());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_reports WHERE post_id=?", Long.class, id)).isOne();
        String reports = mvc.perform(get("/api/moderation/reports?episodeId=" + first).header("Authorization", moderator))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(reports).contains("SPOILER").contains(Long.toString(id));
        mvc.perform(get("/api/moderation/reports?episodeId=" + first).header("Authorization", author)).andExpect(status().isForbidden());
    }

    @Test
    void pendingQueueRequiresRoleAndProgressAndExcludesOwnPosts() throws Exception {
        long id = submit(author, UUID.randomUUID(), "pending marker");
        long own = submit(moderator, UUID.randomUUID(), "own marker");
        String queue = "/api/moderation/pending?episodeId=" + first;
        mvc.perform(get(queue).header("Authorization", other))
                .andExpect(status().isForbidden()).andExpect(content().string(""));
        String page = mvc.perform(get(queue).header("Authorization", moderator))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(page).contains("pending marker").doesNotContain("own marker");
        mvc.perform(post("/api/moderation/posts/" + own + "/review").header("Authorization", moderator)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":1,\"decision\":\"EPISODE_ONLY\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/progress/episodes/" + first).header("Authorization", moderator))
                .andExpect(status().isNoContent());
        mvc.perform(get(queue).header("Authorization", moderator))
                .andExpect(status().isForbidden()).andExpect(content().string(""));
        mvc.perform(post("/api/moderation/posts/" + id + "/review").header("Authorization", moderator)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":1,\"decision\":\"EPISODE_ONLY\"}"))
                .andExpect(status().isForbidden());
        assertThat(feed(other, "")).doesNotContain("pending marker", "own marker");
    }

    @Test
    void approvedPostCannotCarryApprovalToLaterSpoiler() throws Exception {
        long id = submit(author, UUID.randomUUID(), "opening music");
        review(id, 1, "EPISODE_ONLY");
        mvc.perform(put(path(first) + "/" + id).header("Authorization", author)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedRevision\":1,\"body\":\"episode six marker\"}"))
                .andExpect(status().isOk());
        review(id, 2, "BLOCKED");
        assertEquals("{\"items\":[],\"nextBefore\":null}", feed(other, ""), true);
        mvc.perform(put(path(first) + "/" + id + "/reaction").header("Authorization", other)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reaction\":\"LIKE\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void anonymousAndUnknownRequestsAreRejected() throws Exception {
        mvc.perform(get(path(first))).andExpect(status().isUnauthorized());
        mvc.perform(post(path(first))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/moderation/reports?episodeId=" + first)).andExpect(status().isUnauthorized());
        mvc.perform(get(path(first) + "?size=0").header("Authorization", author)).andExpect(status().isBadRequest());
    }

    @Test
    void repliesRequireVisibleRootAndIndependentApproval() throws Exception {
        long root = submit(author, UUID.randomUUID(), "root marker");
        UUID key = UUID.randomUUID();
        String payload = json.writeValueAsString(Map.of("parentId", root, "requestId", key, "body", "reply marker"));
        var request = post(path(first)).header("Authorization", other).contentType(MediaType.APPLICATION_JSON)
                .content(payload);
        mvc.perform(request).andExpect(status().isNotFound());
        review(root, 1, "EPISODE_ONLY");
        String receipt = mvc.perform(request).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        long reply = json.readTree(receipt).get("id").asLong();
        mvc.perform(request).andExpect(content().string(receipt));
        String query = "?parentId=" + root;
        assertThat(feed(author, query)).doesNotContain("reply marker");
        review(reply, 1, "EPISODE_ONLY");
        assertThat(feed(author, query)).contains("reply marker");
        assertThat(feed(author, "")).doesNotContain("reply marker");
        mvc.perform(get(path(first) + "?parentId=" + reply).header("Authorization", author))
                .andExpect(status().isNotFound());
        mvc.perform(post(path(first) + "/" + reply + "/report").header("Authorization", author)
                .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":1,\"reason\":\"SPAM\"}"))
                .andExpect(status().isAccepted());
        mvc.perform(put(path(first) + "/" + root).header("Authorization", author)
                .contentType(MediaType.APPLICATION_JSON).content("{\"expectedRevision\":1,\"body\":\"changed\"}"))
                .andExpect(status().isOk());
        String queue = mvc.perform(get("/api/moderation/reports?episodeId=" + first)
                        .header("Authorization", moderator)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(queue).doesNotContain("reply marker");
        mvc.perform(get(path(first) + query).header("Authorization", other))
                .andExpect(status().isNotFound()).andExpect(content().string(""));
    }

    @Test
    void reportsBindToRevisionAndOnlyIndependentModeratorsCanHide() throws Exception {
        long postId = submit(author, UUID.randomUUID(), "reported marker");
        review(postId, 1, "EPISODE_ONLY");
        String path = path(first) + "/" + postId + "/report";
        mvc.perform(post(path).header("Authorization", other).contentType(MediaType.APPLICATION_JSON)
                .content("{\"revision\":2,\"reason\":\"SPAM\"}")).andExpect(status().isConflict());
        mvc.perform(post(path).header("Authorization", other).contentType(MediaType.APPLICATION_JSON)
                .content("{\"revision\":1,\"reason\":\"SPAM\"}")).andExpect(status().isAccepted());
        long report = jdbc.queryForObject("SELECT id FROM post_reports WHERE post_id=?", Long.class, postId);
        String resolve = "/api/moderation/reports/" + report + "/resolve";
        String body = json.writeValueAsString(Map.of("postId", postId, "revision", 1, "decision", "HIDE"));
        mvc.perform(post(resolve).header("Authorization", author).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isForbidden());
        mvc.perform(post(resolve).header("Authorization", moderator).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isNoContent());
        assertThat(feed(other, "")).doesNotContain("reported marker");
    }

    private String inbox() { return "/api/discussions/" + first + "/notifications"; }

    private void unread(String viewer, String expected) throws Exception {
        String body = mvc.perform(get(inbox()).header("Authorization", viewer))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString();
        assertEquals(expected, body, true);
    }

    private long reply(long root, String token) throws Exception {
        String body = mvc.perform(post(path(first)).header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("parentId", root, "requestId", UUID.randomUUID(),
                                "body", "private marker"))))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asLong();
    }

    @Test
    void onlyRootAuthorCanSeeAndAcknowledgeApprovedReplies() throws Exception {
        long root = submit(author, UUID.randomUUID(), "root");
        review(root, 1, "EPISODE_ONLY");
        review(reply(root, author), 1, "EPISODE_ONLY");
        long reply = reply(root, other);
        unread(author, "[]");
        review(reply, 1, "EPISODE_ONLY");
        String read = inbox() + "/" + reply + "/1/read";
        unread(other, "[]");
        unread(moderator, "[]");
        mvc.perform(put(read).header("Authorization", other)).andExpect(status().isNoContent());
        unread(author, json.writeValueAsString(java.util.List.of(Map.of(
                "parentId", root, "replyId", reply, "revision", 1))));
        for (int i = 0; i < 2; i++)
            mvc.perform(put(read).header("Authorization", author)).andExpect(status().isNoContent());
        unread(author, "[]");
    }

    @Test
    void lostProgressBlocksNotificationReadsAndWrites() throws Exception {
        mvc.perform(get(inbox())).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/progress/episodes/" + first).header("Authorization", author))
                .andExpect(status().isNoContent());
        mvc.perform(get(inbox()).header("Authorization", author))
                .andExpect(status().isForbidden()).andExpect(content().string(""));
        mvc.perform(put(inbox() + "/1/1/read").header("Authorization", author))
                .andExpect(status().isForbidden());
    }

    @Test
    void notificationsFollowCurrentReplyAndParentApproval() throws Exception {
        long root = submit(author, UUID.randomUUID(), "root");
        review(root, 1, "EPISODE_ONLY");
        long reply = reply(root, other);
        review(reply, 1, "EPISODE_ONLY");
        for (long id : new long[]{reply, root}) {
            mvc.perform(put(path(first) + "/" + id).header("Authorization", id == root ? author : other)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("expectedRevision", 1, "body", "new marker"))))
                    .andExpect(status().isOk());
            unread(author, "[]");
            if (id == reply) {
                review(reply, 2, "EPISODE_ONLY");
                mvc.perform(put(inbox() + "/" + reply + "/1/read").header("Authorization", author))
                        .andExpect(status().isNoContent());
                unread(author, json.writeValueAsString(java.util.List.of(Map.of(
                        "parentId", root, "replyId", reply, "revision", 2))));
            }
        }
    }
}
