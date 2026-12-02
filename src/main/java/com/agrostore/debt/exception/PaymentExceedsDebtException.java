package com.agrostore.debt.exception;

import java.math.BigDecimal;

/** DEBT-03 / D10: the amount is larger than the balance and {@code allowPrepayment} was not set. */
public class PaymentExceedsDebtException extends DebtBusinessException {

    public PaymentExceedsDebtException(BigDecimal amount, BigDecimal balance, BigDecimal surplus) {
        super(400, "PAYMENT_EXCEEDS_DEBT",
                "surplus=" + surplus.toPlainString(),
                "Số tiền trả (" + amount.toPlainString() + ") lớn hơn dư nợ ("
                        + balance.toPlainString() + "). Xác nhận ghi nhận trả dư "
                        + surplus.toPlainString() + " thành tiền dư của khách?");
    }
}
