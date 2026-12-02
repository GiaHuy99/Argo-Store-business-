package com.agrostore.debt.persistence;

/** Every kind of money event in the append-only ledger (contracts §C). */
public enum DebtEntryType {
    OPENING_BALANCE,
    SALE_DEBT,
    INTEREST_ACCRUED,
    PAYMENT,
    PREPAID_APPLIED,
    RETURN_CREDIT,
    PAYMENT_REVERSAL,
    WRITE_OFF
}
