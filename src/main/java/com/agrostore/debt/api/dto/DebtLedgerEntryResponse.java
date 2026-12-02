package com.agrostore.debt.api.dto;

import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.DebtRefType;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** DEBT-02 ledger row, exactly the shape of contracts §F / §G. */
public record DebtLedgerEntryResponse(
        Long id,
        DebtEntryType entryType,
        BigDecimal amount,
        BigDecimal balanceAfter,
        BigDecimal principalDelta,
        BigDecimal interestDelta,
        BigDecimal prepaidDelta,
        Long debtId,
        DebtRefType refType,
        Long refId,
        BigDecimal rateApplied,
        Integer daysAccrued,
        LocalDateTime occurredAt,
        String note
) {

    public static DebtLedgerEntryResponse from(DebtLedgerEntry entry) {
        return new DebtLedgerEntryResponse(
                entry.getId(),
                entry.getEntryType(),
                entry.getAmount(),
                entry.getBalanceAfter(),
                entry.getPrincipalDelta(),
                entry.getInterestDelta(),
                entry.getPrepaidDelta(),
                entry.getDebt() == null ? null : entry.getDebt().getId(),
                entry.getRefType(),
                entry.getRefId(),
                entry.getRateApplied(),
                entry.getDaysAccrued(),
                entry.getOccurredAt(),
                entry.getNote());
    }
}
