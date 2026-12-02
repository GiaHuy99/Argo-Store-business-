package com.agrostore.debt.event;

/**
 * "This customer's balance just moved." Published by {@code DebtLedgerServiceImpl.append},
 * the one chokepoint every money operation of Module 3 goes through, and consumed by the
 * notification module — the dependency points that way on purpose, so the sale path knows
 * nothing about Telegram and stays testable without it.
 *
 * <p>Carries only the id: a listener running after commit must read the committed state
 * itself rather than trust a figure captured mid-transaction.
 *
 * @param customerId the customer whose debt changed; never null
 * @param reason     the ledger entry type that moved it, lower-cased, for the log
 *                   ("sale_debt", "payment", "interest_accrued", "write_off", …)
 */
public record DebtBalanceChangedEvent(Long customerId, String reason) {
}
