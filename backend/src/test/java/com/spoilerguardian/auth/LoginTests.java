package com.spoilerguardian.auth;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.skyscreamer.jsonassert.JSONAssert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class LoginTests {
    private static final String PASSWORD = "  test only passphrase  ";
    private final String name = "Fan_" + UUID.randomUUID().toString().substring(0, 8);
    private final String email = name + "@example.com";
    private MockMvc mvc;
    private long id;

    @Autowired private ObjectMapper json;
    @Autowired private JwtDecoder decoder;
    @Autowired private JwtEncoder encoder;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
        String response = send("register", """
                {"username":"%s","email":"%s","password":"%s"}
                """.formatted(name, email, PASSWORD), 201);
        id = json.readTree(response).get("id").asLong();
    }

    private String send(String action, String payload, int expected) throws Exception {
        return mvc.perform(post("/api/auth/" + action).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().is(expected))
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andReturn().getResponse().getContentAsString();
    }

    private TokenResponse login() throws Exception {
        return json.readValue(send("login", """
                {"email":"%s","password":"%s"}
                """.formatted(email.toUpperCase(Locale.ROOT), PASSWORD), 200), TokenResponse.class);
    }

    private String refresh(String token, int expected) throws Exception {
        return send("refresh", "{\"refreshToken\":\"" + token + "\"}", expected);
    }

    private String me(String access, int expected) throws Exception {
        return mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + access))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
    }

    @Test
    void loginIdentifiesOnlyTheAuthenticatedAccount() throws Exception {
        var tokens = login();
        assertThat(tokens.expiresIn()).isEqualTo(600);
        assertEquals("""
                {"id":%d,"username":"%s","role":"USER"}
                """.formatted(id, name), me(tokens.accessToken(), 200), true);
        var jwt = decoder.decode(tokens.accessToken());
        assertThat(jwt.getClaims()).doesNotContainKeys("password", "email", "passwordHash");
        assertThat(jwt.getSubject()).isEqualTo(Long.toString(id));
        assertThat(jdbc.queryForObject("SELECT octet_length(token_hash) FROM refresh_tokens WHERE session_id = ?",
                Integer.class, UUID.fromString(jwt.getClaimAsString("sid")))).isEqualTo(32);
    }

    @Test
    void wrongPasswordAndUnknownEmailGiveSameError() throws Exception {
        String wrong = send("login", "{\"email\":\"" + email + "\",\"password\":\"incorrect\"}", 401);
        String missing = send("login", "{\"email\":\"other" + email + "\",\"password\":\"incorrect\"}", 401);
        assertThat(wrong).isEqualTo(missing).doesNotContain(email, "incorrect", "accessToken");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auth_sessions WHERE user_id = ?",
                Integer.class, id)).isZero();
    }

    @Test
    void missingMalformedAndIncorrectlySignedTokensAreRejected() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        me("invalid", 401);
        String access = login().accessToken();
        int signature = access.lastIndexOf('.') + 1;
        me(access.substring(0, signature) + (access.charAt(signature) == 'A' ? 'B' : 'A')
                + access.substring(signature + 1), 401);
        refresh("x".repeat(43), 401);
    }

    @Test
    void validSignatureStillRequiresLiveExpiryAndCorrectAudience() throws Exception {
        var jwt = decoder.decode(login().accessToken());
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        var claims = JwtClaimsSet.builder().issuer(SecurityConfig.ISSUER)
                .subject(jwt.getSubject()).claim("sid", jwt.getClaimAsString("sid"))
                .audience(List.of(SecurityConfig.AUDIENCE))
                .issuedAt(Instant.now().minusSeconds(700)).expiresAt(Instant.now().minusSeconds(5));
        me(encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue(), 401);
        claims.expiresAt(Instant.now().plusSeconds(60)).audience(List.of("other-api"));
        me(encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue(), 401);
    }

    @Test
    void reusingSpentRefreshTokenRevokesTheReplacement() throws Exception {
        var first = login();
        var next = json.readValue(refresh(first.refreshToken(), 200), TokenResponse.class);
        assertThat(next.refreshToken()).isNotEqualTo(first.refreshToken());
        me(next.accessToken(), 200);
        refresh(first.refreshToken(), 401);
        me(next.accessToken(), 401);
        refresh(next.refreshToken(), 401);
    }

    @Test
    void logoutRevokesOnlyTheCurrentSession() throws Exception {
        var first = login();
        var second = login();
        mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + first.accessToken()))
                .andExpect(status().isNoContent());
        me(first.accessToken(), 401);
        refresh(first.refreshToken(), 401);
        me(second.accessToken(), 200);
    }
}
