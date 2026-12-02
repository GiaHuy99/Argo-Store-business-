package com.agrostore.debt.exception;

/** DEBT-13: the window or the scope target of a waiver does not make sense. */
public class InvalidWaiverException extends DebtBusinessException {

    public InvalidWaiverException(String message) {
        super(400, "INVALID_WAIVER", message);
    }
}
