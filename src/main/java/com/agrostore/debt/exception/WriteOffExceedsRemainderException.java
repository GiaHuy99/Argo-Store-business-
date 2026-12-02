package com.agrostore.debt.exception;

import com.agrostore.debt.persistence.WriteOffTarget;

import java.math.BigDecimal;

/** DEBT-12: a write-off can never forgive more than is still owed on that target. */
public class WriteOffExceedsRemainderException extends DebtBusinessException {

    public WriteOffExceedsRemainderException(WriteOffTarget target, BigDecimal amount,
                                             BigDecimal remaining) {
        super(400, "WRITE_OFF_EXCEEDS_REMAINDER",
                "Số tiền xoá (" + amount.toPlainString() + ") lớn hơn số còn nợ ("
                        + remaining.toPlainString() + ") của phần "
                        + (target == WriteOffTarget.INTEREST ? "lãi" : "gốc"));
    }
}
