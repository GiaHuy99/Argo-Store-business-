package com.agrostore.debt.api.dto;

import com.agrostore.debt.domain.Money;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.DebtStatus;
import com.agrostore.debt.persistence.WriteOffTarget;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * DEBT-12 result. {@code target} is <b>derived</b> from the entry's deltas rather than stored
 * in its own column: a {@code WRITE_OFF} moves either {@code interest_delta} or
 * {@code principal_delta}, never both, so FIN-03 can report forgiven interest and forgiven
 * principal separately by summing the two columns (see the handoff note on {@code V14}).
 */
public record DebtWriteOffResponse(
        Long ledgerEntryId,
        Long customerId,
        Long debtId,
        WriteOffTarget target,
        BigDecimal amount,
        String reason,
        BigDecimal principalRemaining,
        BigDecimal interestRemaining,
        DebtStatus status,
        LocalDateTime occurredAt
) {

    public static DebtWriteOffResponse from(DebtLedgerEntry entry) {
        CustomerDebt debt = entry.getDebt();
        WriteOffTarget target = targetOf(entry);
        BigDecimal amount = target == WriteOffTarget.INTEREST
                ? entry.getInterestDelta().negate()
                : entry.getPrincipalDelta().negate();
        return new DebtWriteOffResponse(entry.getId(), entry.getCustomer().getId(),
                debt == null ? null : debt.getId(), target, Money.of(amount), entry.getNote(),
                debt == null ? Money.ZERO : debt.getPrincipalRemaining(),
                debt == null ? Money.ZERO : debt.getInterestRemaining(),
                debt == null ? null : debt.getStatus(), entry.getOccurredAt());
    }

    /** FIN-03's separability rule, in one place. */
    public static WriteOffTarget targetOf(DebtLedgerEntry entry) {
        return Money.isZero(entry.getInterestDelta())
                ? WriteOffTarget.PRINCIPAL
                : WriteOffTarget.INTEREST;
    }
}
