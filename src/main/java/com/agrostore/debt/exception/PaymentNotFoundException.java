package com.agrostore.debt.exception;

/** The requested payment receipt does not exist. */
public class PaymentNotFoundException extends DebtBusinessException {

    public PaymentNotFoundException(Long id) {
        super(404, "PAYMENT_NOT_FOUND", "Không tìm thấy phiếu thu id=" + id);
    }
}
