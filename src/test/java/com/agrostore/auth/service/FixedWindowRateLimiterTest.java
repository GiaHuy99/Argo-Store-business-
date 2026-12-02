package com.agrostore.auth.service;

import com.github.benmanes.caffeine.cache.Ticker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FixedWindowRateLimiterTest {

    private final AtomicLong nanos = new AtomicLong();
    private final Ticker ticker = nanos::get;

    private FixedWindowRateLimiter limiter(int maxRequests) {
        return new FixedWindowRateLimiter(maxRequests, Duration.ofSeconds(60), ticker);
    }

    @Test
    @DisplayName("the budget is spent, then refused")
    void budgetIsSpent() {
        FixedWindowRateLimiter limiter = limiter(3);

        assertThat(limiter.allow("k")).isTrue();
        assertThat(limiter.allow("k")).isTrue();
        assertThat(limiter.allow("k")).isTrue();
        assertThat(limiter.allow("k")).isFalse();
    }

    @Test
    @DisplayName("each key has its own budget")
    void keysAreIndependent() {
        FixedWindowRateLimiter limiter = limiter(1);

        assertThat(limiter.allow("a")).isTrue();
        assertThat(limiter.allow("b")).isTrue();
        assertThat(limiter.allow("a")).isFalse();
        assertThat(limiter.allow("b")).isFalse();
    }

    @Test
    @DisplayName("the window expires and the budget comes back")
    void windowExpires() {
        FixedWindowRateLimiter limiter = limiter(1);
        assertThat(limiter.allow("k")).isTrue();
        assertThat(limiter.allow("k")).isFalse();

        nanos.addAndGet(Duration.ofSeconds(61).toNanos());
        limiter.cleanUp();

        assertThat(limiter.allow("k")).isTrue();
    }

    @Test
    @DisplayName("a missing key is refused rather than sharing one anonymous budget")
    void blankKeyIsRefused() {
        FixedWindowRateLimiter limiter = limiter(5);

        assertThat(limiter.allow(null)).isFalse();
        assertThat(limiter.allow(" ")).isFalse();
    }

    @Test
    @DisplayName("Retry-After is one window, never zero")
    void retryAfter() {
        assertThat(limiter(1).retryAfterSeconds()).isEqualTo(60);
        assertThat(new FixedWindowRateLimiter(1, Duration.ofMillis(200), ticker).retryAfterSeconds())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("a non-positive budget or window is a configuration error")
    void invalidConfiguration() {
        assertThatThrownBy(() -> new FixedWindowRateLimiter(0, Duration.ofSeconds(60), ticker))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FixedWindowRateLimiter(1, Duration.ZERO, ticker))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
