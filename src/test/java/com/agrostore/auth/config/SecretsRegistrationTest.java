package com.agrostore.auth.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Asserts that {@link SecretsEnvironmentPostProcessor} is actually wired into Spring Boot.
 *
 * <p>This test exists because of a mistake worth keeping a guard against: the post-processor was
 * first registered in {@code META-INF/spring/org.springframework.boot.env.EnvironmentPostProcessor.imports}.
 * That convention belongs to {@code AutoConfiguration}; Boot resolves {@code EnvironmentPostProcessor}
 * through {@code META-INF/spring.factories}. A registration file in the wrong place produces no
 * warning and no error — the class simply never runs, and the only symptom is the original
 * unhelpful stack trace coming back. The unit tests could not catch it because they call the
 * post-processor directly, so the wiring needs an assertion of its own.
 */
class SecretsRegistrationTest {

    @Test
    @DisplayName("the post-processor is listed in META-INF/spring.factories, where Boot looks")
    void thePostProcessorIsRegisteredWhereBootLooksForIt() throws IOException {
        Properties factories = new Properties();
        try (InputStream in = new ClassPathResource("META-INF/spring.factories").getInputStream()) {
            factories.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
        }

        assertThat(factories.getProperty(EnvironmentPostProcessor.class.getName()))
                .as("Boot reads EnvironmentPostProcessor from spring.factories, not from "
                        + "META-INF/spring/*.imports")
                .isNotNull()
                .contains(SecretsEnvironmentPostProcessor.class.getName());
    }

    @Test
    @DisplayName("the registered name resolves to a real EnvironmentPostProcessor")
    void theRegisteredClassIsInstantiable() throws Exception {
        Class<?> type = Class.forName(SecretsEnvironmentPostProcessor.class.getName());

        assertThat(EnvironmentPostProcessor.class).isAssignableFrom(type);
        assertThat(type.getDeclaredConstructor().newInstance())
                .isInstanceOf(EnvironmentPostProcessor.class);
    }
}
