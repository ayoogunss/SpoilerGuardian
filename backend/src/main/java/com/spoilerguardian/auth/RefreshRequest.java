package com.spoilerguardian.auth;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

record RefreshRequest(
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{43}") String refreshToken) {
    @Override
    public String toString() {
        return "RefreshRequest[redacted]";
    }
}
