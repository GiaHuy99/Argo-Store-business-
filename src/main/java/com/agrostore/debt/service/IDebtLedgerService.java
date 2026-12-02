package com.agrostore.debt.service;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.domain.DebtBalanceAssembler.DebtProjection;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtLedgerEntry;

import java.util.List;

/**
 * The single writer of {@code customer_debt_ledger} (D2, D4, D5). Every other debt service
 * — sales, payments, reversals, accrual, returns, write-offs — mutates {@code customer_debts}
 * and then calls {@link #append} in the same transaction; nothing else touches the ledger or
 * the {@code customers} balance caches.
 */
public interface IDebtLedgerService {

    /**
     * Locks the customer row PESSIMISTIC_WRITE. D12: a sale that creates debt must already
     * hold its product locks (ascending product id) before calling this.
     */
    Customer lockCustomerForDebtWrite(Long customerId);

    /** Open debts in FIFO order — the order the next payment will hit them (D10). */
    List<CustomerDebt> openDebtsFifo(Long customerId);

    /**
     * Writes one ledger entry, computes its {@code balance_after}, updates the three
     * {@code customers} caches and refreshes {@code overdue_since}, all in the caller's
     * transaction. Throws {@link com.agrostore.debt.exception.DebtLedgerInvariantException}
     * (500, rolls back) when any invariant of TRD §5.8 would break.
     */
    DebtLedgerEntry append(LedgerEntryCommand command);

    /** DEBT-04 read model, computed from {@code customer_debts} plus the prepaid cache. */
    DebtProjection project(Long customerId);
}
