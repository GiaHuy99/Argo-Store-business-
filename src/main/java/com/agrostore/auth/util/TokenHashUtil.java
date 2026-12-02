package com.agrostore.auth.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Legacy unsalted SHA-256 digest for refresh tokens issued before peppered HMAC fingerprints.
 * New tokens are stored with {@code RefreshTokenFingerprinter}. Each call creates its own
 * {@link MessageDigest}; instances are never shared.
 */
public final class TokenHashUtil {

    private static final String SHA_256 = "SHA-256";

    private TokenHashUtil() {
    }

    public static String hashToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new IllegalArgumentException("Raw token must not be blank");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance(SHA_256);
            byte[] hashedBytes = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashedBytes);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }
}
