package com.agrostore.debt.service;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.api.dto.DebtWriteOffResponse;
import com.agrostore.debt.api.dto.WriteOffRequest;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.inventory.service.IdempotentResult;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * DEBT-12. The <b>only</b> path that takes money off the books without money arriving, and
 * therefore the only path that ever removes interest (D18). Always deliberate, always with a
 * reason, always one {@code WRITE_OFF} ledger entry.
 */
public interface IDebtWriteOffService {

    /** @param idempotencyKey {@code null} = internal caller; controllers always pass one (D14). */
    IdempotentResult<DebtWriteOffResponse> writeOff(Long customerId, WriteOffRequest request,
                                                    String idempotencyKey);

    /** One {@code WRITE_OFF} entry by id — what the controller replays after a lost race. */
    DebtWriteOffResponse findByLedgerEntryId(Long ledgerEntryId);

    /**
     * Forgives interest on one debt inside the caller's transaction, with the customer
     * already locked. Used by DEBT-13 when a backdated waiver has to neutralise interest
     * that was already charged (D19) — accrued history stays immutable, so the correction is
     * a new {@code WRITE_OFF} entry, never an edit.
     */
    DebtLedgerEntry forgiveInterest(Customer lockedCustomer, CustomerDebt debt, BigDecimal amount,
                                    String reason, LocalDateTime occurredAt);
}
