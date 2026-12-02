package com.agrostore.inventory.persistence;

/** Endpoints guarded by an {@code Idempotency-Key} header (INV-06 D8, DEBT D14). */
public enum IdempotentEndpoint {
    SALE, RETURN, STOCK_RECEIPT,
    DEBT_PAYMENT, PAYMENT_REVERSAL, OPENING_BALANCE,
    DEBT_WRITE_OFF, INTEREST_WAIVER, WAIVER_REVOKE
}
