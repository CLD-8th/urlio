package com.example.urlio.auth;

public record LoginResult(
        String accessToken,
        String refreshToken,
        String loginId
) {
}