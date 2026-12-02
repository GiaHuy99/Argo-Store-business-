package com.agrostore.testsupport;

/**
 * Gate for Testcontainers suites. Integration tests are written and kept green, but a
 * machine without a Docker daemon must still pass {@code mvn test} / {@code mvn verify},
 * so every container-backed class is annotated
 * {@code @EnabledIf("com.agrostore.testsupport.DockerAvailable#isAvailable")} and skips
 * cleanly instead of failing in its static initializer.
 */
public final class DockerAvailable {

    private DockerAvailable() {
    }

    public static boolean isAvailable() {
        try {
            return org.testcontainers.DockerClientFactory.instance().isDockerAvailable();
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }
}
