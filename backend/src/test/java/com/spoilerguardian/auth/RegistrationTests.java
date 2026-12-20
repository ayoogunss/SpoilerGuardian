package com.spoilerguardian.auth;

import java.util.Locale;
import java.util.UUID;

import com.spoilerguardian.user.Role;
import com.spoilerguardian.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.skyscreamer.jsonassert.JSONAssert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class RegistrationTests {
    private static final String PASSWORD = "  example test passphrase  ";
    private final String name = "Fan_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    private final String email = name + "@example.com";
    private MockMvc mvc;

    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder passwords;
    @Autowired
    private ObjectMapper json;

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", jakarta.servlet.Filter.class)).build();
    }

    private String request(String username, String address, String password) {
        return """
                {"username":"%s","email":"%s","password":"%s"}
                """.formatted(username, address, password);
    }

    private String register(String body, int expectedStatus) throws Exception {
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expectedStatus))
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void storesVerifiableSaltedHashAndReturnsOnlyPublicFields() throws Exception {
        String response = register(request(name, email, PASSWORD), 201);
        var user = users.findByEmail(email).orElseThrow();
        assertEquals("{\"id\":" + user.getId() + ",\"username\":\"" + name + "\"}", response, true);
        assertThat(user.getRole()).isEqualTo(Role.USER);
        assertThat(passwords.matches(PASSWORD, user.getPasswordHash())).isTrue();
        assertThat(passwords.matches(PASSWORD.trim(), user.getPasswordHash())).isFalse();
        assertThat(user.getPasswordHash()).doesNotContain(PASSWORD).isNotEqualTo(passwords.encode(PASSWORD));
    }

    @Test
    void duplicateNamesAndEmailsReturnTheSameConflictAndLeaveAccountUnchanged() throws Exception {
        register(request(name, email, PASSWORD), 201);
        String hash = users.findByEmail(email).orElseThrow().getPasswordHash();
        String byName = register(request(name.toUpperCase(Locale.ROOT), "other" + email, PASSWORD), 409);
        String byEmail = register(request(name + "other", email.toLowerCase(Locale.ROOT), PASSWORD), 409);
        assertThat(byName).isEqualTo(byEmail).doesNotContain(PASSWORD, hash, email, name);
        assertThat(users.findByEmail(email).orElseThrow().getPasswordHash()).isEqualTo(hash);
        assertThat(users.findByUsername(name + "other")).isEmpty();
    }

    @Test
    void rejectsClientSelectedRole() throws Exception {
        String body = request(name, email, PASSWORD).replace("}", ",\"role\":\"ADMIN\"}");
        assertThat(register(body, 400)).doesNotContain(PASSWORD);
        assertThat(users.findByEmail(email)).isEmpty();
    }

    @Test
    void rejectsInvalidFieldsWithoutReflectingCredentials() throws Exception {
        for (String invalid : new String[]{"too short", " ".repeat(20), "x".repeat(129)}) {
            assertThat(register(request(name, email, invalid), 400)).doesNotContain(invalid);
        }
        register(request("a!", email, PASSWORD), 400);
        register(request(name, "invalid-email", PASSWORD), 400);
        register("{}", 400);
        assertThat(register("{\"password\":\"" + PASSWORD, 400)).doesNotContain(PASSWORD);
        assertThat(users.findByUsername(name)).isEmpty();
        assertThat(users.findByEmail(email)).isEmpty();
    }

    @Test
    void requestCannotExposePasswordThroughToStringOrJson() {
        var request = new RegisterRequest(name, email, PASSWORD);
        assertThat(request.toString()).doesNotContain(PASSWORD, email);
        assertThat(json.writeValueAsString(request)).doesNotContain(PASSWORD, "password");
    }
}
