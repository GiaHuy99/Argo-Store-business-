package com.agrostore.auth.service;

import com.agrostore.auth.config.JwtProperties;
import com.agrostore.auth.config.RefreshTokenProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

/**
 * Peppered HMAC-SHA-256 fingerprints for refresh tokens at rest.
 * A new {@link Mac} is created per call so instances are never shared across threads.
 */
@Component
public class RefreshTokenFingerprinter {

    static final int MINIMUM_PEPPER_BYTES = 32;
    private static final String HMAC_SHA_256 = "HmacSHA256";

    private final byte[] pepper;

    public RefreshTokenFingerprinter(RefreshTokenProperties refreshTokenProperties, JwtProperties jwtProperties) {
        String configuredPepper = refreshTokenProperties.pepper();
        if (configuredPepper == null || configuredPepper.isBlank()) {
            throw new IllegalStateException("Refresh token pepper is required");
        }
        if (configuredPepper.equals(jwtProperties.secret())) {
            throw new IllegalStateException("Refresh token pepper must be distinct from the JWT signing secret");
        }
        byte[] pepperBytes = configuredPepper.getBytes(StandardCharsets.UTF_8);
        if (pepperBytes.length < MINIMUM_PEPPER_BYTES) {
            throw new IllegalStateException("Refresh token pepper must be at least 32 bytes");
        }
        this.pepper = pepperBytes.clone();
    }

    public String fingerprint(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new IllegalArgumentException("Raw token must not be blank");
        }
        try {
            Mac mac = Mac.getInstance(HMAC_SHA_256);
            mac.init(new SecretKeySpec(pepper, HMAC_SHA_256));
            byte[] fingerprint = mac.doFinal(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(fingerprint);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA256 is not available", ex);
        }
    }
}
