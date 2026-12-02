package com.agrostore.debt.exception;

/** DEBT-07 / D11: a payment can be reversed at most once. */
public class PaymentAlreadyReversedException extends DebtBusinessException {

    public PaymentAlreadyReversedException(String paymentRef) {
        super(422, "PAYMENT_ALREADY_REVERSED",
                "Phiếu thu " + paymentRef + " đã được huỷ trước đó");
    }
}
