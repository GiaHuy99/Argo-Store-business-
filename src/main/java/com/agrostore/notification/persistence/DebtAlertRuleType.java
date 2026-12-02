package com.agrostore.notification.persistence;

/** What a {@link DebtAlertRule} measures the customer's balance against. */
public enum DebtAlertRuleType {

    /** Each customer's own {@code customers.credit_limit}. A customer with no limit is skipped. */
    CREDIT_LIMIT,

    /** One fixed VND amount, the same for every customer. */
    ABSOLUTE_AMOUNT
}
