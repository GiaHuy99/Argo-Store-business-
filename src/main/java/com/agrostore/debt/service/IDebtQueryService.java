package com.agrostore.debt.service;

import com.agrostore.debt.api.dto.CustomerDebtListResponse;
import com.agrostore.debt.api.dto.CustomerDebtResponse;
import com.agrostore.debt.api.dto.DebtLedgerEntryResponse;
import com.agrostore.debt.api.dto.DebtLookupResponse;
import com.agrostore.debt.api.dto.DebtRowResponse;
import com.agrostore.debt.api.dto.DebtStatementResponse;
import com.agrostore.debt.api.dto.DebtSummaryResponse;
import com.agrostore.debt.api.dto.OverdueCustomerResponse;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.util.List;

/**
 * Every read side of the debt module (DEBT-02, DEBT-04, DEBT-10, DEBT-11). Strictly
 * read-only: no method here writes a ledger entry, a debt or a cache.
 */
public interface IDebtQueryService {

    /** DEBT-04: at most {@code limit} customers matching a phone or name fragment. */
    List<DebtLookupResponse> lookup(String query, int limit);

    /** DEBT-04 summary of one customer, built from the live projection (D6). */
    DebtSummaryResponse summary(Long customerId);

    /** DEBT-02 ledger page, newest first; every filter optional. */
    Page<DebtLedgerEntryResponse> ledger(Long customerId, LocalDate from, LocalDate to,
                                          DebtEntryType type, Pageable pageable);

    /** The customer's debts in FIFO order — the order the next payment will hit them. */
    List<CustomerDebtResponse> debts(Long customerId, DebtStatus status);

    /** DEBT-10 statement: oldest first, opening balance, running balance, period totals. */
    DebtStatementResponse statement(Long customerId, LocalDate from, LocalDate to);

    /**
     * The store-wide debt list: one page of every customer who owes something or holds store
     * credit, answered from the balance caches plus two aggregate queries.
     *
     * @param q          name fragment or phone prefix, optional; {@code %} and {@code _} literal
     * @param status     filter, {@code null} = {@link DebtListStatus#ALL}
     * @param minBalance minimum clamped balance, {@code null} or negative = no floor
     * @param sort       whitelisted order, {@code null} = {@link DebtListSort#BALANCE}
     */
    Page<CustomerDebtListResponse> debtList(String q, DebtListStatus status,
                                            java.math.BigDecimal minBalance, DebtListSort sort,
                                            Pageable pageable);

    /**
     * The store-wide per-debt list: one page of individual {@code customer_debts} rows across
     * every customer. Unlike {@link #debtList} this includes {@code SETTLED} and
     * {@code WRITTEN_OFF} debts by default — that is the point of the view.
     *
     * @param q           name fragment or phone prefix, optional; {@code %} and {@code _} literal
     * @param customerId  restrict to one customer, {@code null} = every customer
     * @param status      a single {@link DebtStatus}, {@code null} = every status
     * @param overdueOnly keep only rows past due with something still owed
     * @param sort        whitelisted order, {@code null} = {@link DebtRowSort#DUE_DATE}
     */
    Page<DebtRowResponse> debtRows(String q, Long customerId, DebtStatus status,
                                   boolean overdueOnly, DebtRowSort sort, Pageable pageable);

    /** DEBT-11 overdue list joined with the CRM-03 harvest window. */
    Page<OverdueCustomerResponse> overdue(int minDaysOverdue, int harvestMonthsAhead,
                                           Pageable pageable);
}
