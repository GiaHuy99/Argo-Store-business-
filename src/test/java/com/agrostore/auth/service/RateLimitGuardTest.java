package com.agrostore.auth.service;

import com.agrostore.auth.config.RateLimitProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitGuardTest {

    private static RateLimitGuard guard(Integer auth, Integer api, Integer expensive) {
        return new RateLimitGuard(new RateLimitProperties(
                true, null, auth, api, expensive, null, null, null));
    }

    @Test
    @DisplayName("the three budgets are independent of each other")
    void budgetsAreIndependent() {
        RateLimitGuard guard = guard(1, 1, 1);

        assertThat(guard.allowAuth("ip:1.1.1.1")).isTrue();
        assertThat(guard.allowApi("user:clerk")).isTrue();
        assertThat(guard.allowExpensive("user:clerk")).isTrue();

        assertThat(guard.allowAuth("ip:1.1.1.1")).isFalse();
        assertThat(guard.allowApi("user:clerk")).isFalse();
        assertThat(guard.allowExpensive("user:clerk")).isFalse();
    }

    @Test
    @DisplayName("the defaults are the documented 20 / 300 / 10 per minute")
    void defaults() {
        RateLimitProperties defaults = RateLimitProperties.defaults();

        assertThat(defaults.authPerMinute()).isEqualTo(20);
        assertThat(defaults.authenticatedPerMinute()).isEqualTo(300);
        assertThat(defaults.expensivePerMinute()).isEqualTo(10);
        assertThat(defaults.window()).isEqualTo(Duration.ofSeconds(60));
        assertThat(defaults.enabled()).isTrue();
        assertThat(defaults.trustedProxies()).isEmpty();
        assertThat(new RateLimitGuard(defaults).retryAfterSeconds()).isEqualTo(60);
    }

    @Test
    @DisplayName("negative or zero overrides fall back to the defaults instead of blocking everything")
    void nonsenseOverridesFallBack() {
        RateLimitProperties properties = new RateLimitProperties(
                null, null, 0, -5, null, null, null, Duration.ofSeconds(-1));

        assertThat(properties.authPerMinute()).isEqualTo(20);
        assertThat(properties.authenticatedPerMinute()).isEqualTo(300);
        assertThat(properties.window()).isEqualTo(Duration.ofSeconds(60));
    }

    @Test
    @DisplayName("the expensive endpoints of the security review are the ones matched by default")
    void expensivePathsByDefault() {
        RateLimitGuard guard = new RateLimitGuard(RateLimitProperties.defaults());

        assertThat(guard.isExpensive("/api/v1/debt/reconcile")).isTrue();
        assertThat(guard.isExpensive("/api/v1/debt/lookup")).isTrue();
        assertThat(guard.isExpensive("/api/v1/debt/interest-waivers")).isTrue();
        assertThat(guard.isExpensive("/api/v1/debt/interest-waivers/42/revoke")).isTrue();
        assertThat(guard.isExpensive("/api/v1/customers/7/debt/statement")).isTrue();

        assertThat(guard.isExpensive("/api/v1/debt/overdue")).isFalse();
        assertThat(guard.isExpensive("/api/v1/customers/7/debt")).isFalse();
        assertThat(guard.isExpensive("/api/v1/debt-payments")).isFalse();
        assertThat(guard.isExempt("/api/v1/health")).isTrue();
        assertThat(guard.isExempt("/api/v1/debt/lookup")).isFalse();
    }

    @Test
    @DisplayName("the expensive list is configuration, not code")
    void expensivePathsAreConfigurable() {
        RateLimitGuard guard = new RateLimitGuard(new RateLimitProperties(
                true, null, null, null, null, List.of("/api/v1/sales/**"), List.of(), null));

        assertThat(guard.isExpensive("/api/v1/sales/preview")).isTrue();
        assertThat(guard.isExpensive("/api/v1/debt/reconcile")).isFalse();
        assertThat(guard.isExempt("/api/v1/health")).isFalse();
    }

    @Test
    @DisplayName("disabled means every budget answers yes")
    void disabled() {
        RateLimitGuard guard = new RateLimitGuard(new RateLimitProperties(
                false, null, 1, 1, 1, null, null, null));

        for (int i = 0; i < 5; i++) {
            assertThat(guard.allowAuth("ip:1.1.1.1")).isTrue();
            assertThat(guard.allowApi("user:clerk")).isTrue();
            assertThat(guard.allowExpensive("user:clerk")).isTrue();
        }
        assertThat(guard.isEnabled()).isFalse();
    }
}
