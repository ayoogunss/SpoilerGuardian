package com.spoilerguardian.auth;

record TokenResponse(String accessToken, String refreshToken, long expiresIn) {
    @Override
    public String toString() {
        return "TokenResponse[redacted]";
    }
}
