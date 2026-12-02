package com.agrostore.auth.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.Ordered;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The regression this class exists for: a 502 at the login screen whose real cause was
 * {@code JWT_SECRET} in {@code .env} where the application reads {@code APP_JWT_SECRET}.
 * {@link SecretsStartupCheck} already had a message naming the variable, but it is an ordinary
 * bean and {@code JwtService} was instantiated first, so what reached the log was
 * "JWT signing secret is required" under three {@code BeanCreationException}s. Validating the
 * environment before the bean graph exists is what makes the useful message the one that wins.
 */
class SecretsEnvironmentPostProcessorTest {

    private static final String GOOD_SECRET =
            "YWdyb3N0b3JlLXRlc3Qtb25seS1qd3Qtc2lnbmluZy1rZXktMDAwMQ==";
    private static final String GOOD_PEPPER = "agrostore-test-only-refresh-token-pepper-0001";

    private final SecretsEnvironmentPostProcessor processor = new SecretsEnvironmentPostProcessor();

    /**
     * The surefire configuration supplies {@code app.jwt.secret} and
     * {@code app.refresh-token.pepper} as JVM system properties for the rest of the suite, and
     * {@link StandardEnvironment} reads those by default — so the real system property and
     * environment sources are dropped here. Each case then sees exactly the properties it
     * declares, which is the only way to assert on a missing variable at all.
     */
    private void process(Map<String, Object> properties) {
        StandardEnvironment environment = new StandardEnvironment();
        MutablePropertySources sources = environment.getPropertySources();
        sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        sources.addFirst(new MapPropertySource("test", new HashMap<>(properties)));
        processor.postProcessEnvironment(environment, null);
    }

    @Test
    @DisplayName("a properly configured environment is left alone")
    void aGoodEnvironmentStarts() {
        assertThatCode(() -> process(Map.of(
                SecretsEnvironmentPostProcessor.SECRET_PROPERTY, GOOD_SECRET,
                SecretsEnvironmentPostProcessor.PEPPER_PROPERTY, GOOD_PEPPER)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("an empty environment reports both missing variables at once, not one per restart")
    void bothProblemsAreReportedTogether() {
        assertThatExceptionOfType(SecretsConfigurationException.class)
                .isThrownBy(() -> process(Map.of()))
                .satisfies(ex -> assertThat(ex.problems())
                        .hasSize(2)
                        .anySatisfy(p -> assertThat(p).contains("APP_JWT_SECRET"))
                        .anySatisfy(p -> assertThat(p).contains("APP_REFRESH_TOKEN_PEPPER")));
    }

    @Test
    @DisplayName("JWT_SECRET set instead of APP_JWT_SECRET is named as the likely cause")
    void theNearMissVariableNameIsDiagnosed() {
        assertThatThrownBy(() -> process(Map.of(
                "JWT_SECRET", GOOD_SECRET,
                SecretsEnvironmentPostProcessor.PEPPER_PROPERTY, GOOD_PEPPER)))
                .isInstanceOf(SecretsConfigurationException.class)
                .hasMessageContaining("JWT_SECRET is set, but nothing reads it")
                .hasMessageContaining("reads APP_JWT_SECRET");
    }

    @Test
    @DisplayName("a near-miss pepper name is diagnosed the same way")
    void theNearMissPepperNameIsDiagnosed() {
        assertThatThrownBy(() -> process(Map.of(
                SecretsEnvironmentPostProcessor.SECRET_PROPERTY, GOOD_SECRET,
                "REFRESH_TOKEN_PEPPER", GOOD_PEPPER)))
                .isInstanceOf(SecretsConfigurationException.class)
                .hasMessageContaining("REFRESH_TOKEN_PEPPER is set, but nothing reads it")
                .hasMessageContaining("reads APP_REFRESH_TOKEN_PEPPER");
    }

    @Test
    @DisplayName("no near-miss hint is offered for a variable that is set but merely too weak")
    void noHintWhenTheVariableIsSetButWeak() {
        String shortKey = java.util.Base64.getEncoder().encodeToString(new byte[16]);
        assertThatThrownBy(() -> process(Map.of(
                SecretsEnvironmentPostProcessor.SECRET_PROPERTY, shortKey,
                "JWT_SECRET", GOOD_SECRET,
                SecretsEnvironmentPostProcessor.PEPPER_PROPERTY, GOOD_PEPPER)))
                .isInstanceOf(SecretsConfigurationException.class)
                .hasMessageContaining("at least 32 bytes")
                .hasMessageNotContaining("nothing reads it");
    }

    @Test
    @DisplayName("the report names the file to fix and never echoes a secret value")
    void theReportIsActionableAndDoesNotLeakValues() {
        assertThatThrownBy(() -> process(Map.of(
                SecretsEnvironmentPostProcessor.SECRET_PROPERTY, GOOD_SECRET)))
                .isInstanceOf(SecretsConfigurationException.class)
                .hasMessageContaining(".env.example")
                .hasMessageContaining("openssl rand -hex 32")
                .hasMessageNotContaining(GOOD_SECRET);
    }

    @Test
    @DisplayName("runs after config data is loaded, so application.properties is already in play")
    void runsLast() {
        assertThat(processor.getOrder()).isEqualTo(Ordered.LOWEST_PRECEDENCE);
    }
}
