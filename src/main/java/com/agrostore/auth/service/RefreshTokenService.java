package com.agrostore.auth.service;

import com.agrostore.auth.config.JwtProperties;
import com.agrostore.auth.exception.RefreshTokenExpiredException;
import com.agrostore.auth.persistence.AppUser;
import com.agrostore.auth.persistence.FingerprintAlgorithm;
import com.agrostore.auth.persistence.RefreshToken;
import com.agrostore.auth.repository.RefreshTokenRepository;
import com.agrostore.auth.util.TokenHashUtil;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final RefreshTokenFingerprinter refreshTokenFingerprinter;
    private final JwtProperties jwtProperties;

    public RefreshTokenService(
            RefreshTokenRepository refreshTokenRepository,
            RefreshTokenFingerprinter refreshTokenFingerprinter,
            JwtProperties jwtProperties) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.refreshTokenFingerprinter = refreshTokenFingerprinter;
        this.jwtProperties = jwtProperties;
    }

    /**
     * Find the token entity using HMAC-SHA-256 fingerprint first,
     * then falling back to legacy SHA-256 for tokens issued before the upgrade.
     */
    public Optional<RefreshToken> findPresentedToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        String hmacFingerprint = refreshTokenFingerprinter.fingerprint(rawToken);
        Optional<RefreshToken> hmacMatch = refreshTokenRepository.findByTokenHash(hmacFingerprint)
                .filter(token -> token.getFingerprintAlgorithm() == FingerprintAlgorithm.HMAC_SHA256);
        if (hmacMatch.isPresent()) {
            return hmacMatch;
        }
        String legacyFingerprint = TokenHashUtil.hashToken(rawToken);
        if (legacyFingerprint.equals(hmacFingerprint)) {
            return Optional.empty();
        }
        return refreshTokenRepository.findByTokenHash(legacyFingerprint)
                .filter(this::isLegacyFingerprint);
    }

    private boolean isLegacyFingerprint(RefreshToken token) {
        FingerprintAlgorithm algorithm = token.getFingerprintAlgorithm();
        return algorithm == null || algorithm == FingerprintAlgorithm.SHA256;
    }

    /**
     * Delete existing token for user (if any), then insert a new one with HMAC fingerprint.
     * Returns the plain (unhashed) token to send to the client.
     */
    @Transactional
    public String create(AppUser user) {
        refreshTokenRepository.findByUser(user).ifPresent(existing -> {
            refreshTokenRepository.delete(existing);
            refreshTokenRepository.flush();
        });
        return insertRefreshToken(user);
    }

    private String insertRefreshToken(AppUser user) {
        String rawToken = UUID.randomUUID().toString();
        RefreshToken refreshToken = new RefreshToken(
                refreshTokenFingerprinter.fingerprint(rawToken),
                FingerprintAlgorithm.HMAC_SHA256,
                Instant.now().plusMillis(jwtProperties.refreshExpirationMs()),
                user
        );
        refreshTokenRepository.save(refreshToken);
        return rawToken;
    }

    /**
     * Validate that the presented token exists and is not expired.
     * Returns the owning user.
     */
    @Transactional(readOnly = true)
    public AppUser validate(String plainToken) {
        RefreshToken rt = findPresentedToken(plainToken)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid refresh token"));
        if (rt.getExpiresAt().isBefore(Instant.now())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh token expired");
        }
        return rt.getUser();
    }

    /**
     * Atomically claim the token for rotation. Throws if another transaction already consumed it.
     */
    @Transactional
    public void claimForRotation(RefreshToken current) {
        int removed = refreshTokenRepository.deleteByIdAndTokenHash(current.getId(), current.getTokenHash());
        if (removed != 1) {
            throw new RuntimeException("Refresh token not found or already consumed");
        }
        refreshTokenRepository.flush();
    }

    /**
     * Delete a specific refresh token entity (e.g. after expiry check).
     */
    @Transactional
    public void delete(RefreshToken refreshToken) {
        refreshTokenRepository.delete(refreshToken);
    }

    /**
     * Revoke a token by deleting both the HMAC and legacy SHA-256 hashes.
     */
    @Transactional
    public void revoke(String plainToken) {
        if (plainToken == null || plainToken.isBlank()) {
            return;
        }
        String hmacFingerprint = refreshTokenFingerprinter.fingerprint(plainToken);
        String legacyFingerprint = TokenHashUtil.hashToken(plainToken);
        refreshTokenRepository.deleteByTokenHash(hmacFingerprint);
        if (!legacyFingerprint.equals(hmacFingerprint)) {
            refreshTokenRepository.deleteByTokenHash(legacyFingerprint);
        }
    }
}
