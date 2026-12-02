package com.agrostore.debt.exception;

import java.time.LocalDate;

/** DEBT-13: revoking is forward-only and happens once; days already waived stay waived. */
public class WaiverAlreadyRevokedException extends DebtBusinessException {

    public WaiverAlreadyRevokedException(Long id, LocalDate revokedOn) {
        super(422, "WAIVER_ALREADY_REVOKED",
                "Phiếu miễn lãi id=" + id + " đã được thu hồi ngày " + revokedOn);
    }
}
