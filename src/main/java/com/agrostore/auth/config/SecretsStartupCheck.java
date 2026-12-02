package com.agrostore.auth.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * CRITICAL-S2: the application refuses to start with a missing, too-weak or burned secret.
 *
 * <p>{@code app.jwt.secret} and {@code app.refresh-token.pepper} used to be literal values in
 * a committed file with no environment placeholder, so the committed value <em>was</em> the
 * production value and anyone with read access to the repository could sign a token for any
 * username and any authority set. They now come from the environment with no fallback, and a
 * blank or recognisably burned value is a startup failure rather than a silent downgrade:
 * failing to boot is loud, and a usable default is not.
 *
 * <p>The rules themselves live in {@link SecretsValidator} and are applied earlier, against the
 * raw environment, by {@link SecretsEnvironmentPostProcessor} — that is what an operator
 * normally sees. This bean stays as the backstop for a context assembled without the
 * post-processor (a hand-built {@code ApplicationContext}, or a slice test that supplies
 * properties directly), so the invariant holds no matter how the context was put together.
 */
@Component
public class SecretsStartupCheck implements InitializingBean {

    private final JwtProperties jwtProperties;
    private final RefreshTokenProperties refreshTokenProperties;

    public SecretsStartupCheck(JwtProperties jwtProperties,
                               RefreshTokenProperties refreshTokenProperties) {
        this.jwtProperties = jwtProperties;
        this.refreshTokenProperties = refreshTokenProperties;
    }

    @Override
    public void afterPropertiesSet() {
        List<String> problems = SecretsValidator.problems(
                jwtProperties.secret(), refreshTokenProperties.pepper());

        if (!problems.isEmpty()) {
            throw new SecretsConfigurationException(problems);
        }
    }
}
