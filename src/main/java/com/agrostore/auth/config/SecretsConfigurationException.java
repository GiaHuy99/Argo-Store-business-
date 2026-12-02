package com.agrostore.auth.config;

import java.util.List;

/**
 * Thrown when the application is asked to start without usable signing secrets.
 *
 * <p>The message is the whole operator-facing report: a numbered list of everything that is
 * wrong, any near-miss variable names found in the environment, and where to fix them. It is
 * written to be the first and only thing anyone needs to read, because the alternative — what
 * this codebase used to do — was a bean-creation stack trace a hundred frames deep with
 * "JWT signing secret is required" at the bottom and no mention of a variable name.
 *
 * <p>Extends {@link IllegalStateException} so that the long-standing contract of
 * {@link SecretsStartupCheck} is unchanged for callers that assert on it.
 */
public class SecretsConfigurationException extends IllegalStateException {

    private static final String RULE = "─".repeat(78);

    private final transient List<String> problems;

    SecretsConfigurationException(List<String> problems, List<String> hints) {
        super(report(problems, hints));
        this.problems = List.copyOf(problems);
    }

    SecretsConfigurationException(List<String> problems) {
        this(problems, List.of());
    }

    /** @return the individual problems, for tests and for callers that want to re-render them. */
    public List<String> problems() {
        return problems;
    }

    private static String report(List<String> problems, List<String> hints) {
        StringBuilder out = new StringBuilder(512);
        out.append(System.lineSeparator())
                .append(RULE).append(System.lineSeparator())
                .append("AgroStore refuses to start: its signing secrets are not configured.")
                .append(System.lineSeparator())
                .append(RULE).append(System.lineSeparator());

        for (int i = 0; i < problems.size(); i++) {
            out.append(System.lineSeparator())
                    .append("  ").append(i + 1).append(") ").append(problems.get(i))
                    .append(System.lineSeparator());
        }

        if (!hints.isEmpty()) {
            out.append(System.lineSeparator()).append("  Likely cause:").append(System.lineSeparator());
            for (String hint : hints) {
                out.append("    • ").append(hint).append(System.lineSeparator());
            }
        }

        out.append(System.lineSeparator())
                .append("  Set these as environment variables, or in the .env file that ")
                .append("docker-compose.yml").append(System.lineSeparator())
                .append("  passes to the backend service. The required names and how to ")
                .append("generate each value are").append(System.lineSeparator())
                .append("  listed in .env.example. Nothing is defaulted on purpose: a ")
                .append("usable fallback signing key").append(System.lineSeparator())
                .append("  is a silent authentication bypass, so not booting is the safer ")
                .append("failure.").append(System.lineSeparator())
                .append(RULE);
        return out.toString();
    }
}
