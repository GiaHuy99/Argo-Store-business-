package com.agrostore.debt.exception;

/** DEBT-13: the requested interest waiver does not exist. */
public class WaiverNotFoundException extends DebtBusinessException {

    public WaiverNotFoundException(Long id) {
        super(404, "WAIVER_NOT_FOUND", "Không tìm thấy phiếu miễn lãi id=" + id);
    }
}
