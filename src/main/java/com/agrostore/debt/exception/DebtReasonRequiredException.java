package com.agrostore.debt.exception;

/**
 * DEBT-12 / DEBT-13: forgiving money or waiving interest without a written reason is not
 * allowed — the reason is what makes the decision auditable.
 */
public class DebtReasonRequiredException extends DebtBusinessException {

    public DebtReasonRequiredException(String message) {
        super(400, "REASON_REQUIRED", message);
    }
}
