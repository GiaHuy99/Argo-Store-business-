package com.agrostore.debt.exception;

import java.math.BigDecimal;

/** DEBT-05: over the credit limit is allowed, but only with a reason on the record. */
public class CreditOverrideReasonRequiredException extends DebtBusinessException {

    public CreditOverrideReasonRequiredException(BigDecimal afterThisSale, BigDecimal creditLimit) {
        super(400, "CREDIT_OVERRIDE_REASON_REQUIRED",
                "Dư nợ sau đơn này (" + afterThisSale.toPlainString() + ") vượt hạn mức ("
                        + creditLimit.toPlainString() + "). Cần nhập lý do vượt hạn mức.");
    }
}
