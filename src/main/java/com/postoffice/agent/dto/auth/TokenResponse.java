package com.postoffice.agent.dto.auth;

public record TokenResponse(
        String accessToken,
        String tokenType,
        long expiresIn,
        String username,
        String role
) {
}
