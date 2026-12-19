package com.spoilerguardian;

import java.util.UUID;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class DatabaseAccessTests {
    @Autowired
    private JdbcTemplate jdbc;

    private final String username = "test" + UUID.randomUUID().toString().substring(0, 12);
    private final String email = username + "@example.com";

    private long register(String name, String address) {
        return jdbc.queryForObject("""
                INSERT INTO users (username, email, password_hash)
                VALUES (?, ?, 'test-only-placeholder') RETURNING id
                """, Long.class, name, address);
    }

    @Test
    void newUsersReceiveDefaultRoleAndUpdateTimestampOnEdit() {
        long id = register(username, email);
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE id = ?", String.class, id))
                .isEqualTo("USER");
        jdbc.update("UPDATE users SET username = ? WHERE id = ?", username + "edited", id);
        assertThat(jdbc.queryForObject("SELECT updated_at > created_at FROM users WHERE id = ?",
                Boolean.class, id)).isTrue();
    }

    @Test
    void usernameIsUniqueIgnoringCase() {
        register(username, email);
        assertThatThrownBy(() -> register(username.toUpperCase(), "other" + email))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void emailIsUniqueIgnoringCase() {
        register(username, email);
        assertThatThrownBy(() -> register(username + "other", email.toUpperCase()))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void applicationCannotAssignRolesOrModifyMigrationHistory() {
        assertThat(jdbc.queryForObject("""
                SELECT has_column_privilege('users', 'role', 'INSERT,UPDATE')
                    OR has_table_privilege('flyway_schema_history', 'INSERT,UPDATE,DELETE,TRUNCATE')
                """, Boolean.class)).isFalse();
    }

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void applicationUsesRestrictedPostgresRole() {
        Object[] privileges = (Object[]) entityManager.createNativeQuery("""
                SELECT CAST(current_user AS text), rolsuper, rolcreatedb, rolcreaterole,
                       has_database_privilege(current_database(), 'CREATE'),
                       has_schema_privilege('public', 'CREATE')
                FROM pg_roles WHERE rolname = current_user
                """).getSingleResult();

        assertThat(privileges).containsExactly("guardian_app", false, false, false, false, false);
    }
}
