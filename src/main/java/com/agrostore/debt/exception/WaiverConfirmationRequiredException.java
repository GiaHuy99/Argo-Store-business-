package com.agrostore.debt.exception;

/** DEBT-13: {@code scope=ALL} waives interest for every customer, so it needs {@code confirmAll}. */
public class WaiverConfirmationRequiredException extends DebtBusinessException {

    public WaiverConfirmationRequiredException() {
        super(400, "WAIVER_CONFIRMATION_REQUIRED",
                "Miễn lãi cho toàn bộ khách hàng phải được xác nhận (confirmAll = true)");
    }
}
