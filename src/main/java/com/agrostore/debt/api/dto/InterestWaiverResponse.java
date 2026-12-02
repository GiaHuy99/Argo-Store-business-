package com.agrostore.debt.api.dto;

import com.agrostore.debt.persistence.InterestWaiver;
import com.agrostore.debt.persistence.WaiverScope;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * DEBT-13 waiver as the API sees it.
 *
 * @param interestForgone   what the accrual job has skipped so far because of this waiver —
 *                          what FIN-03 reports; no ledger entry, because no balance moved
 * @param interestWrittenOff the interest already charged inside a backdated window that this
 *                          request neutralised with a {@code WRITE_OFF} (zero otherwise)
 */
public record InterestWaiverResponse(
        Long id,
        WaiverScope scope,
        Long customerId,
        Long debtId,
        LocalDate fromDate,
        LocalDate toDate,
        LocalDate effectiveToDate,
        String reason,
        BigDecimal interestForgone,
        BigDecimal interestWrittenOff,
        Long writeOffEntryId,
        LocalDate revokedOn,
        String revokedReason
) {

    public static InterestWaiverResponse from(InterestWaiver waiver) {
        return from(waiver, BigDecimal.ZERO);
    }

    public static InterestWaiverResponse from(InterestWaiver waiver, BigDecimal interestWrittenOff) {
        return new InterestWaiverResponse(
                waiver.getId(),
                waiver.getScope(),
                waiver.getCustomer() == null ? null : waiver.getCustomer().getId(),
                waiver.getDebt() == null ? null : waiver.getDebt().getId(),
                waiver.getFromDate(),
                waiver.getToDate(),
                waiver.effectiveToDate(),
                waiver.getReason(),
                waiver.getInterestForgone(),
                interestWrittenOff,
                waiver.getWriteOffEntry() == null ? null : waiver.getWriteOffEntry().getId(),
                waiver.getRevokedOn(),
                waiver.getRevokedReason());
    }
}
