package com.agrostore.debt.service;

/** The {@code status} filter of {@code GET /api/v1/debt}. A closed set — never free text. */
public enum DebtListStatus {
    /** Every customer with a non-zero balance or non-zero store credit. */
    ALL,
    /** Only customers with at least one open debt already past its due date. */
    OVERDUE,
    /** Only customers who owe something and are not overdue. */
    CURRENT,
    /** Only customers holding store credit. */
    WITH_CREDIT
}
