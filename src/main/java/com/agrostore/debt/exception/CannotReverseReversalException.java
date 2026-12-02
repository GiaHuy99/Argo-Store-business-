package com.agrostore.debt.exception;

/** DEBT-07 / D11: a reversal is itself a receipt, but it cannot be reversed. */
public class CannotReverseReversalException extends DebtBusinessException {

    public CannotReverseReversalException(String paymentRef) {
        super(422, "CANNOT_REVERSE_REVERSAL",
                "Phiếu " + paymentRef + " là phiếu huỷ, không thể huỷ tiếp");
    }
}
