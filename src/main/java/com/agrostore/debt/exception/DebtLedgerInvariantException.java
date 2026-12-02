package com.agrostore.debt.exception;

/**
 * A debt / ledger invariant was broken (D4, D6, D18). Indicates a bug, never a user
 * error: the transaction rolls back and nothing is written.
 */
public class DebtLedgerInvariantException extends DebtBusinessException {

    public DebtLedgerInvariantException(String message) {
        super(500, "DEBT_LEDGER_INVARIANT", message);
    }
}
