package com.agrostore.debt.api;

/** The one place the debt controllers name the idempotency header (D14). */
final class DebtIdempotency {

    static final String HEADER = "Idempotency-Key";

    private DebtIdempotency() {
    }
}
