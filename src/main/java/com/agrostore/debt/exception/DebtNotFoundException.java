package com.agrostore.debt.exception;

/** The requested debt does not exist. */
public class DebtNotFoundException extends DebtBusinessException {

    public DebtNotFoundException(Long id) {
        super(404, "DEBT_NOT_FOUND", "Không tìm thấy khoản nợ id=" + id);
    }
}
