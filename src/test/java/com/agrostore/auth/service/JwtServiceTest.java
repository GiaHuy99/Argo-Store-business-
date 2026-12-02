package com.agrostore.auth.service;

import com.agrostore.auth.config.JwtProperties;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtServiceTest {

    @Test
    void acceptsUrlSafeBase64SigningSecret() {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 0xff);
        String secret = Base64.getUrlEncoder().withoutPadding().encodeToString(key);

        assertDoesNotThrow(() -> new JwtService(jwtProperties(secret)));
    }

    @Test
    void acceptsStandardBase64SigningSecret() {
        String secret = Base64.getEncoder().encodeToString(new byte[32]);

        assertDoesNotThrow(() -> new JwtService(jwtProperties(secret)));
    }

    @Test
    void rejectsSigningSecretShorterThan256Bits() {
        String secret = Base64.getEncoder().encodeToString(new byte[31]);

        assertThrows(IllegalStateException.class, () -> new JwtService(jwtProperties(secret)));
    }

    @Test
    void rejectsMalformedBase64SigningSecret() {
        assertThrows(IllegalStateException.class, () -> new JwtService(jwtProperties("not base64!")));
    }

    private static JwtProperties jwtProperties(String secret) {
        return new JwtProperties(secret, 900_000, 604_800_000, false);
    }
}
