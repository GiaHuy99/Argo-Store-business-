package com.agrostore.debt.service;

/**
 * The {@code sort} whitelist of {@code GET /api/v1/debt/debts}. Like {@link DebtListSort} the
 * token is matched inside the query as a bound parameter; no caller text ever reaches the
 * ORDER BY clause itself.
 */
public enum DebtRowSort {
    /** Oldest due first — the FIFO order a payment would hit the debts in. */
    DUE_DATE("dueDate"),
    BALANCE("balance"),
    OPENED_ON("openedOn"),
    CUSTOMER_NAME("customerName");

    /** The only accepted spellings, for the controller's 400 message. */
    public static final String PATTERN = "dueDate|balance|openedOn|customerName";

    private final String token;

    DebtRowSort(String token) {
        this.token = token;
    }

    public String token() {
        return token;
    }

    /** @throws IllegalArgumentException for anything outside the whitelist. */
    public static DebtRowSort from(String value) {
        if (value == null || value.isBlank()) {
            return DUE_DATE;
        }
        for (DebtRowSort candidate : values()) {
            if (candidate.token.equals(value)) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("Unsupported sort: " + value);
    }
}
