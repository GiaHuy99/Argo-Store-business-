package com.agrostore.auth.config;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;

/**
 * The rules that decide whether the two secrets this application signs with are usable.
 *
 * <p>Pure and side-effect free so that the same rules can be applied twice: once against the
 * raw {@link org.springframework.core.env.Environment} before any bean exists
 * ({@link SecretsEnvironmentPostProcessor}), and once against the bound properties
 * ({@link SecretsStartupCheck}) for contexts that are assembled without the post-processor.
 *
 * <p>Every problem is collected rather than thrown on sight: a misconfigured deployment usually
 * has more than one thing wrong with it, and reporting them one restart at a time is cruel.
 */
final class SecretsValidator {

    /** Values that were committed to this repository and must never be accepted again. */
    private static final Set<String> BURNED = Set.of(
            "FxiG89c3C3fLS6dE7Yo7YNomCpTL9GZFj6zoDf2afQ0=",
            "e46cc8075f2a051a6f766825875ef2b5fe7536dd44ab34df7be7b359eb080162");

    static final int MIN_JWT_KEY_BYTES = 32;
    static final int MIN_PEPPER_LENGTH = 32;

    private SecretsValidator() {
    }

    /**
     * @return every problem found, in configuration order; empty when the pair is usable.
     */
    static List<String> problems(String secret, String pepper) {
        List<String> problems = new ArrayList<>();
        checkSecret(secret, problems);
        checkPepper(pepper, secret, problems);
        return List.copyOf(problems);
    }

    /** @return true when {@code problems} contains the "nothing supplied this" problem. */
    static boolean isUnset(List<String> problems, String variableName) {
        return problems.stream().anyMatch(p -> p.startsWith(variableName + " is not set"));
    }

    private static void checkSecret(String secret, List<String> problems) {
        if (secret == null || secret.isBlank()) {
            problems.add("APP_JWT_SECRET is not set. Generate one with: openssl rand -base64 32");
            return;
        }
        String value = secret.trim();
        if (BURNED.contains(value)) {
            problems.add("APP_JWT_SECRET is the value that was committed to this repository. "
                    + "It is compromised — generate and deploy a new one.");
            return;
        }
        if (decodedLength(value) < MIN_JWT_KEY_BYTES) {
            problems.add("APP_JWT_SECRET must be a Base64-encoded key of at least "
                    + MIN_JWT_KEY_BYTES + " bytes. Generate one with: openssl rand -base64 32");
        }
    }

    private static void checkPepper(String pepper, String secret, List<String> problems) {
        if (pepper == null || pepper.isBlank()) {
            problems.add("APP_REFRESH_TOKEN_PEPPER is not set. "
                    + "Generate one with: openssl rand -hex 32");
            return;
        }
        String value = pepper.trim();
        if (BURNED.contains(value)) {
            problems.add("APP_REFRESH_TOKEN_PEPPER is the value that was committed to this "
                    + "repository. It is compromised — generate and deploy a new one.");
            return;
        }
        if (value.length() < MIN_PEPPER_LENGTH) {
            problems.add("APP_REFRESH_TOKEN_PEPPER must be at least " + MIN_PEPPER_LENGTH
                    + " characters long.");
        }
        if (secret != null && value.equals(secret.trim())) {
            problems.add("APP_REFRESH_TOKEN_PEPPER must differ from APP_JWT_SECRET.");
        }
    }

    private static int decodedLength(String base64) {
        try {
            return Base64.getDecoder().decode(base64).length;
        } catch (IllegalArgumentException e) {
            return 0;
        }
    }
}
