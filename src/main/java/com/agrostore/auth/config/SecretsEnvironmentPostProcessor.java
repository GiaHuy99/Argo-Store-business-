package com.agrostore.auth.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Validates the signing secrets against the {@code Environment} before a single bean is created.
 *
 * <p>{@link SecretsStartupCheck} already held these rules, but it is an ordinary bean, so
 * whichever of it and {@code JwtService} the container happened to instantiate first decided
 * what the operator saw. In practice {@code SecurityConfig} pulled in {@code JwtAuthFilter} →
 * {@code JwtService} first, and the careful "APP_JWT_SECRET is not set" message lost the race to
 * a bare {@code IllegalStateException("JWT signing secret is required")} wrapped in three layers
 * of {@code BeanCreationException}. Running as an {@link EnvironmentPostProcessor} removes the
 * race entirely: there is no bean graph yet, so there is nothing to lose the race to.
 *
 * <p>Ordered last so that {@code application.properties} and any {@code spring.config.import}
 * sources have already been contributed to the environment.
 */
public class SecretsEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String SECRET_PROPERTY = "app.jwt.secret";
    static final String PEPPER_PROPERTY = "app.refresh-token.pepper";

    /**
     * Variable names that are easy to reach for but that nothing reads, mapped to the name that
     * is actually bound. These are the names this project has actually been misconfigured with.
     */
    private static final Map<String, List<String>> NEAR_MISSES = Map.of(
            "APP_JWT_SECRET",
            List.of("JWT_SECRET", "JWT_SIGNING_SECRET", "JWT_KEY", "APP_JWT_KEY"),
            "APP_REFRESH_TOKEN_PEPPER",
            List.of("REFRESH_TOKEN_PEPPER", "REFRESH_PEPPER", "APP_REFRESH_PEPPER"));

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment,
                                       SpringApplication application) {
        List<String> problems = SecretsValidator.problems(
                environment.getProperty(SECRET_PROPERTY),
                environment.getProperty(PEPPER_PROPERTY));

        if (problems.isEmpty()) {
            return;
        }
        throw new SecretsConfigurationException(problems, hints(environment, problems));
    }

    /**
     * Turns "you did not set APP_JWT_SECRET" into "you set JWT_SECRET, which nothing reads".
     * A near-miss name is only worth reporting for a variable that is genuinely unset.
     */
    private static List<String> hints(ConfigurableEnvironment environment, List<String> problems) {
        List<String> hints = new ArrayList<>();
        new LinkedHashMap<>(NEAR_MISSES).forEach((canonical, candidates) -> {
            if (!SecretsValidator.isUnset(problems, canonical)) {
                return;
            }
            candidates.stream()
                    .filter(environment::containsProperty)
                    .findFirst()
                    .ifPresent(found -> hints.add(found + " is set, but nothing reads it. "
                            + "This application reads " + canonical
                            + " — rename the variable and restart."));
        });
        return List.copyOf(hints);
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
