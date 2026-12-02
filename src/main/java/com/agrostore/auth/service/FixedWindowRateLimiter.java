package com.agrostore.auth.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Scheduler;
import com.github.benmanes.caffeine.cache.Ticker;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Caffeine fixed-window counter: at most {@code maxRequests} per key, the entry expiring
 * {@code window} after it was created. Keys are opaque — an IP for the auth window, a principal
 * name for the API windows — which is what lets one implementation serve all three budgets
 * (this is the generalised successor of the old {@code IpRateLimiter}).
 */
public final class FixedWindowRateLimiter {

    private final int maxRequests;
    private final Duration window;
    private final Cache<String, AtomicInteger> requests;

    public FixedWindowRateLimiter(int maxRequests, Duration window) {
        this(maxRequests, window, Ticker.systemTicker(), Scheduler.systemScheduler());
    }

    FixedWindowRateLimiter(int maxRequests, Duration window, Ticker ticker) {
        this(maxRequests, window, ticker, Scheduler.disabledScheduler());
    }

    private FixedWindowRateLimiter(int maxRequests, Duration window, Ticker ticker, Scheduler scheduler) {
        if (maxRequests < 1) {
            throw new IllegalArgumentException("Max requests must be positive");
        }
        if (window == null || window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("Window must be positive");
        }
        this.maxRequests = maxRequests;
        this.window = window;
        this.requests = Caffeine.newBuilder()
                .expireAfterWrite(window)
                .ticker(ticker)
                .scheduler(scheduler)
                .build();
    }

    /**
     * Charges one request to {@code key}.
     *
     * @return {@code true} when the request fits in the current window
     */
    public boolean allow(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        AtomicInteger count = requests.get(key, ignored -> new AtomicInteger());
        return count.incrementAndGet() <= maxRequests;
    }

    public int maxRequests() {
        return maxRequests;
    }

    public long retryAfterSeconds() {
        return Math.max(1, window.toSeconds());
    }

    void cleanUp() {
        requests.cleanUp();
    }
}
