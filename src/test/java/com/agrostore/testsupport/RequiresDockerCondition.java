package com.agrostore.testsupport;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Skips a Testcontainers suite when no Docker daemon is reachable, so {@code mvn test} and
 * {@code mvn verify} stay green on a machine without one.
 *
 * <p>Registered with {@code @ExtendWith} rather than JUnit's {@code @EnabledIf}, because
 * {@code @EnabledIf} is <b>not</b> {@code @Inherited}: on an abstract base class it silently
 * does nothing for the subclasses. Extension registration, by contrast, is inherited.
 * The condition runs before {@code SpringExtension} builds the context, so the container is
 * never asked to start.
 */
public class RequiresDockerCondition implements ExecutionCondition {

    private static final ConditionEvaluationResult ENABLED =
            ConditionEvaluationResult.enabled("Docker is available");
    private static final ConditionEvaluationResult DISABLED = ConditionEvaluationResult.disabled(
            "no Docker daemon: Testcontainers integration tests are skipped");

    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
        return DockerAvailable.isAvailable() ? ENABLED : DISABLED;
    }
}
