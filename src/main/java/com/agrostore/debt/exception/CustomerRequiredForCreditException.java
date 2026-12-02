package com.agrostore.debt.exception;

import java.math.BigDecimal;

/** DEBT-01: a sale that leaves a debt must name the customer — a walk-in cannot owe money. */
public class CustomerRequiredForCreditException extends DebtBusinessException {

    public CustomerRequiredForCreditException(BigDecimal debtAmount) {
        super(400, "CUSTOMER_REQUIRED_FOR_CREDIT",
                "Bán nợ (" + debtAmount.toPlainString() + ") phải chọn khách hàng");
    }
}
