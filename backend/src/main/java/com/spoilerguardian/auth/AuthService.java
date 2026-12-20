package com.spoilerguardian.auth;

import java.util.Optional;

import com.spoilerguardian.user.UserRepository;
import com.spoilerguardian.user.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
class AuthService {
    private final UserRepository users;
    private final PasswordEncoder passwords;

    private final SessionService sessions;
    private final String dummyHash;

    AuthService(UserRepository users, PasswordEncoder passwords, SessionService sessions) {
        this.users = users;
        this.passwords = passwords;
        this.sessions = sessions;
        this.dummyHash = passwords.encode(java.util.UUID.randomUUID().toString());
    }

    Optional<TokenResponse> login(LoginRequest request) {
        var account = users.findByEmail(request.email());
        // Also run the password check for unknown emails.
        String hash = account.map(User::getPasswordHash).orElse(dummyHash);
        if (!passwords.matches(request.password(), hash)) {
            return Optional.empty();
        }
        return account.map(user -> sessions.start(user.getId()));
    }

    Optional<AccountResponse> currentAccount(long id) {
        return users.findById(id).map(user ->
                new AccountResponse(user.getId(), user.getUsername(), user.getRole()));
    }

    Optional<RegisterResponse> register(RegisterRequest request) {
        String hash = passwords.encode(request.password());
        return users.insertIfAvailable(request.username(), request.email(), hash)
                .map(id -> new RegisterResponse(id, request.username()));
    }
}
