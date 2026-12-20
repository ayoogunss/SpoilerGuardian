package com.spoilerguardian.auth;

import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AuthController {
    private final AuthService auth;

    private final SessionService sessions;

    AuthController(AuthService auth, SessionService sessions) {
        this.sessions = sessions;
        this.auth = auth;
    }

    @PostMapping("/api/auth/register")
    ResponseEntity<?> register(@Valid @RequestBody RegisterRequest request) {
        var account = auth.register(request);
        if (account.isEmpty()) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(new ErrorResponse("Account details unavailable"));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(account.get());
    }

    @PostMapping("/api/auth/login")
    ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        var tokens = auth.login(request);
        if (tokens.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new ErrorResponse("Invalid email or password"));
        }
        return ResponseEntity.ok(tokens.get());
    }

    @GetMapping("/api/auth/me")
    ResponseEntity<AccountResponse> me(@AuthenticationPrincipal Jwt jwt) {
        return auth.currentAccount(Long.parseLong(jwt.getSubject())).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
    }

    @PostMapping("/api/auth/refresh")
    ResponseEntity<TokenResponse> refresh(@Valid @RequestBody RefreshRequest request) {
        return sessions.refresh(request.refreshToken()).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
    }

    @PostMapping("/api/auth/logout")
    ResponseEntity<Void> logout(@AuthenticationPrincipal Jwt jwt) {
        sessions.logout(UUID.fromString(jwt.getClaimAsString("sid")));
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    ResponseEntity<ErrorResponse> invalidRequest(jakarta.servlet.http.HttpServletRequest request) {
        // Never echo rejected values, deserialization errors or raw credentials.
        String message = request.getRequestURI().endsWith("/register")
                ? "Invalid registration details" : "Invalid request";
        return ResponseEntity.badRequest().body(new ErrorResponse(message));
    }

    record ErrorResponse(String error) {}
}
