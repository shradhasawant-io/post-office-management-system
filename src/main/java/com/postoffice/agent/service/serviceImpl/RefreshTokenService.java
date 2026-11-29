package com.postoffice.agent.service.serviceImpl;

import com.postoffice.agent.entity.RefreshToken;
import com.postoffice.agent.repository.RefreshTokenRepository;
import com.postoffice.agent.security.CustomUserDetails;
import com.postoffice.agent.security.CustomUserDetailsService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;

@Service
public class RefreshTokenService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final RefreshTokenRepository refreshTokenRepository;
    private final CustomUserDetailsService userDetailsService;
    private final long refreshTokenExpirationDays;

    public RefreshTokenService(
            RefreshTokenRepository refreshTokenRepository,
            CustomUserDetailsService userDetailsService,
            @Value("${app.jwt.refresh-token-expiration-days:7}") long refreshTokenExpirationDays) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.userDetailsService = userDetailsService;
        this.refreshTokenExpirationDays = refreshTokenExpirationDays;
    }

    @Transactional
    public String create(CustomUserDetails user) {
        String rawToken = generateToken();
        saveToken(rawToken, user.getUsername());
        return rawToken;
    }

    @Transactional(noRollbackFor = BadCredentialsException.class)
    public RotatedRefreshToken rotate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new BadCredentialsException("Refresh token is missing or invalid.");
        }

        RefreshToken stored = refreshTokenRepository.findByTokenHash(hash(rawToken))
                .orElseThrow(() -> new BadCredentialsException("Refresh token is invalid or expired."));

        if (stored.isRevoked()) {
            revokeAllForUser(stored.getUsername());
            throw new BadCredentialsException("Refresh token reuse detected. Please sign in again.");
        }

        if (stored.getExpiresAt().isBefore(LocalDateTime.now())) {
            stored.setRevoked(true);
            refreshTokenRepository.save(stored);
            throw new BadCredentialsException("Refresh token has expired. Please sign in again.");
        }

        CustomUserDetails user;
        try {
            user = (CustomUserDetails) userDetailsService.loadUserByUsername(stored.getUsername());
        } catch (RuntimeException ex) {
            stored.setRevoked(true);
            refreshTokenRepository.save(stored);
            throw new BadCredentialsException("The account is no longer available.");
        }

        if (!user.isEnabled()) {
            revokeAllForUser(user.getUsername());
            throw new BadCredentialsException("The account is inactive. Please contact an administrator.");
        }

        stored.setRevoked(true);
        refreshTokenRepository.save(stored);

        String replacement = generateToken();
        saveToken(replacement, user.getUsername());

        return new RotatedRefreshToken(user, replacement);
    }

    @Transactional
    public void revokeAll(String username) {
        revokeAllForUser(username);
    }

    @Transactional(noRollbackFor = BadCredentialsException.class)
    public void revoke(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }

        refreshTokenRepository.findByTokenHash(hash(rawToken)).ifPresent(token -> {
            token.setRevoked(true);
            refreshTokenRepository.save(token);
        });
    }

    private void revokeAllForUser(String username) {
        refreshTokenRepository.findAllByUsernameAndRevokedFalse(username)
                .forEach(token -> token.setRevoked(true));
    }

    private void saveToken(String rawToken, String username) {
        refreshTokenRepository.save(RefreshToken.builder()
                .tokenHash(hash(rawToken))
                .username(username)
                .expiresAt(LocalDateTime.now().plusDays(refreshTokenExpirationDays))
                .revoked(false)
                .build());
    }

    private String generateToken() {
        byte[] bytes = new byte[64];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to hash refresh token.", ex);
        }
    }

    public record RotatedRefreshToken(CustomUserDetails user, String rawToken) {
    }
}

