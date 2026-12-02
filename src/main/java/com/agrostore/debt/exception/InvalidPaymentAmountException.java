package com.agrostore.debt.exception;

import java.math.BigDecimal;

/** DEBT-01 / DEBT-03: the amount received cannot be negative or larger than what is payable. */
public class InvalidPaymentAmountException extends DebtBusinessException {

    public InvalidPaymentAmountException(String message) {
        super(400, "INVALID_PAYMENT_AMOUNT", message);
    }

    public static InvalidPaymentAmountException tooLarge(BigDecimal amountPaid, BigDecimal payable) {
        return new InvalidPaymentAmountException("Tiền khách đưa (" + amountPaid.toPlainString()
                + ") lớn hơn số phải trả của đơn (" + payable.toPlainString() + ")");
    }
}
