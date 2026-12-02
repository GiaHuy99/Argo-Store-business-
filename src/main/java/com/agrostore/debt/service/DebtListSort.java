package com.agrostore.debt.service;

/**
 * The {@code sort} whitelist of {@code GET /api/v1/debt}. The token is matched inside the
 * query as a bound parameter; no caller text ever reaches the ORDER BY clause itself.
 */
public enum DebtListSort {
    BALANCE("balance"),
    DAYS_OVERDUE("daysOverdue"),
    NAME("name"),
    OLDEST_DUE_DATE("oldestDueDate");

    /** The only accepted spellings, for the controller's 400 message. */
    public static final String PATTERN = "balance|daysOverdue|name|oldestDueDate";

    private final String token;

    DebtListSort(String token) {
        this.token = token;
    }

    public String token() {
        return token;
    }

    /** @throws IllegalArgumentException for anything outside the whitelist (never a 500 path:
     *         the controller's {@code @Pattern} answers 400 first). */
    public static DebtListSort from(String value) {
        if (value == null || value.isBlank()) {
            return BALANCE;
        }
        for (DebtListSort candidate : values()) {
            if (candidate.token.equals(value)) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("Unsupported sort: " + value);
    }
}
