package com.spoilerguardian.user;

import java.util.Optional;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface UserRepository extends Repository<User, Long> {
    User save(User user);

    // One statement lets PostgreSQL resolve simultaneous signups without a check-then-insert race.
    @Transactional
    @Query(value = """
            INSERT INTO users (username, email, password_hash)
            VALUES (:username, :email, :hash)
            ON CONFLICT DO NOTHING
            RETURNING id
            """, nativeQuery = true)
    Optional<Long> insertIfAvailable(@Param("username") String username,
                                     @Param("email") String email,
                                     @Param("hash") String passwordHash);

    Optional<User> findById(Long id);

    // Match the lower(...) unique indexes in the V1 migration.
    @Query("select u from User u where lower(u.email) = lower(:email)")
    Optional<User> findByEmail(@Param("email") String email);

    @Query("select u from User u where lower(u.username) = lower(:username)")
    Optional<User> findByUsername(@Param("username") String username);
}
