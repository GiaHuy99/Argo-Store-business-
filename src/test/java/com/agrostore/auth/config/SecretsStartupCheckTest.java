package com.agrostore.auth.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CRITICAL-S2: {@code app.jwt.secret} and {@code app.refresh-token.pepper} had no environment
 * placeholder at all, so the values committed to this repository were the production values by
 * default — anyone with read access to the repo, the jar or any copy of the file could sign a
 * token for any username and any authority set, skipping registration, login and every rate
 * limit. They now come from the environment with no fallback, and this check is what makes
 * "not configured" a refusal to start rather than a silent downgrade.
 */
class SecretsStartupCheckTest {

    private static final String GOOD_SECRET =
            "YWdyb3N0b3JlLXRlc3Qtb25seS1qd3Qtc2lnbmluZy1rZXktMDAwMQ==";
    private static final String GOOD_PEPPER = "agrostore-test-only-refresh-token-pepper-0001";
    private static final String BURNED_SECRET = "FxiG89c3C3fLS6dE7Yo7YNomCpTL9GZFj6zoDf2afQ0=";
    private static final String BURNED_PEPPER =
            "e46cc8075f2a051a6f766825875ef2b5fe7536dd44ab34df7be7b359eb080162";

    private static void check(String secret, String pepper) {
        new SecretsStartupCheck(new JwtProperties(secret, 900000L, 604800000L, false),
                new RefreshTokenProperties(pepper)).afterPropertiesSet();
    }

    @Test
    @DisplayName("a properly configured pair starts")
    void aGoodPairStarts() {
        assertThatCode(() -> check(GOOD_SECRET, GOOD_PEPPER)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("a missing secret or pepper refuses to start, and says which variable to set")
    void missingSecretsRefuseToStart() {
        assertThatThrownBy(() -> check(null, GOOD_PEPPER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_JWT_SECRET");
        assertThatThrownBy(() -> check("   ", GOOD_PEPPER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_JWT_SECRET");
        assertThatThrownBy(() -> check(GOOD_SECRET, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_REFRESH_TOKEN_PEPPER");
    }

    @Test
    @DisplayName("the values that were committed to this repository are rejected as compromised")
    void burnedSecretsAreRejected() {
        assertThatThrownBy(() -> check(BURNED_SECRET, GOOD_PEPPER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("compromised");
        assertThatThrownBy(() -> check(GOOD_SECRET, BURNED_PEPPER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("compromised");
    }

    @Test
    @DisplayName("a too-short key, a too-short pepper, and a pepper equal to the key are rejected")
    void weakSecretsAreRejected() {
        // Base64 of 16 bytes: syntactically fine, cryptographically not a 256-bit key.
        String shortKey = java.util.Base64.getEncoder().encodeToString(new byte[16]);
        assertThatThrownBy(() -> check(shortKey, GOOD_PEPPER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes");

        assertThatThrownBy(() -> check(GOOD_SECRET, "too-short"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32");

        assertThatThrownBy(() -> check(GOOD_SECRET, GOOD_SECRET))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must differ");
    }

    @Test
    @DisplayName("a value that is not Base64 at all is rejected rather than used as raw bytes")
    void aNonBase64KeyIsRejected() {
        assertThatThrownBy(() -> check("not base64 !!!", GOOD_PEPPER))
                .isInstanceOf(IllegalStateException.class);
        assertThat(GOOD_SECRET).isNotEqualTo(BURNED_SECRET);
    }
}
