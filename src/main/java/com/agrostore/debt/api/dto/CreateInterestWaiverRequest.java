package com.agrostore.debt.api.dto;

import com.agrostore.debt.persistence.WaiverScope;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * DEBT-13 (contracts §F): {@code POST /api/v1/debt/interest-waivers}.
 *
 * @param customerId              required for {@code DEBT} and {@code CUSTOMER}, forbidden for {@code ALL}
 * @param debtId                  required for {@code DEBT}, forbidden otherwise
 * @param writeOffAlreadyAccrued  for a backdated window: also write the {@code WRITE_OFF} that
 *                                neutralises the interest already charged inside it (D19).
 *                                History itself is never rewritten. <b>Opt-in</b>: omitting it
 *                                means "leave the interest already charged on the books"
 *                                (HIGH-S3 / MEDIUM-1 — a destructive flag must never default
 *                                to on, and the ledger is append-only, so the loss could not
 *                                be undone)
 * @param confirmAll              {@code scope=ALL} waives interest for every customer, so it must
 *                                be confirmed explicitly — a whole village cannot be waived by accident
 */
public record CreateInterestWaiverRequest(
        @NotNull WaiverScope scope,
        Long customerId,
        Long debtId,
        @NotNull LocalDate fromDate,
        @NotNull LocalDate toDate,
        @NotBlank @Size(max = 500) String reason,
        Boolean writeOffAlreadyAccrued,
        Boolean confirmAll
) {

    /**
     * HIGH-S3 / MEDIUM-1: {@code true} only when the caller explicitly asked for it. The field
     * used to read {@code !Boolean.FALSE.equals(...)}, so one missing JSON field permanently
     * wrote off every ₫ of interest already charged inside the window — for every client,
     * including {@code curl}. Its two sibling flags ({@code confirmAll},
     * {@code allowPrepayment}) have always been opt-in; this one now matches.
     */
    public boolean writesOffAlreadyAccrued() {
        return Boolean.TRUE.equals(writeOffAlreadyAccrued);
    }

    public boolean confirmsAll() {
        return Boolean.TRUE.equals(confirmAll);
    }
}
