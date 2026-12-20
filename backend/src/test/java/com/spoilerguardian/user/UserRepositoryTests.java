package com.spoilerguardian.user;

import java.util.Locale;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class UserRepositoryTests {
    @Autowired
    private UserRepository users;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ObjectMapper json;

    private final String name = "Viewer" + UUID.randomUUID().toString().substring(0, 12);
    private final String email = name + "@example.com";

    @Test
    void saveReturnsDatabaseAssignedIdentityRoleAndTimestamps() {
        User saved = users.save(new User(name, email, "test-only-hash"));

        assertThat(saved.getId()).isPositive();
        assertThat(saved.getRole()).isEqualTo(Role.USER);
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isEqualTo(saved.getCreatedAt());
    }

    @Test
    void lookupsIgnoreCaseAndPreserveStoredSpelling() {
        User saved = users.save(new User(name, email, "test-only-hash"));
        entityManager.flush();
        entityManager.clear();

        User byEmail = users.findByEmail(email.toUpperCase(Locale.ROOT)).orElseThrow();
        User byName = users.findByUsername(name.toLowerCase(Locale.ROOT)).orElseThrow();
        assertThat(byEmail.getId()).isEqualTo(saved.getId());
        assertThat(byName.getId()).isEqualTo(saved.getId());
        assertThat(byEmail.getEmail()).isEqualTo(email);
        assertThat(byName.getUsername()).isEqualTo(name);
        assertThat(byEmail.getPasswordHash()).isEqualTo("test-only-hash");
        assertThat(users.findById(saved.getId())).contains(byEmail);
    }

    @Test
    void unknownAccountReturnsEmptyResults() {
        assertThat(users.findByEmail(email)).isEmpty();
        assertThat(users.findByUsername(name)).isEmpty();
    }

    @Test
    void accidentalJsonSerializationOmitsPasswordHash() {
        User user = new User(name, email, "test-only-hash");

        assertThat(json.writeValueAsString(user))
                .contains(name)
                .doesNotContain("passwordHash", "password_hash", "test-only-hash");
    }
}
