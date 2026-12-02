package com.agrostore.debt.repository;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CustomerDebtRepository extends JpaRepository<CustomerDebt, Long> {

    /**
     * D12: every debt write locks the customer row first, then reads {@code customer_debts}.
     * A sale that creates debt takes its product locks (ascending product id) <em>before</em>
     * calling this, so a sale and a payment can never deadlock against each other.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Customer c WHERE c.id = :customerId")
    Optional<Customer> lockCustomer(@Param("customerId") Long customerId);

    /** FIFO order (D10) = the order the next payment will hit: due date first, then id. */
    @Query("SELECT d FROM CustomerDebt d WHERE d.customer.id = :customerId "
            + "AND d.status = com.agrostore.debt.persistence.DebtStatus.OPEN "
            + "ORDER BY d.dueDate ASC, d.id ASC")
    List<CustomerDebt> findOpenFifo(@Param("customerId") Long customerId);

    /**
     * The same, as a locking read. MySQL's default REPEATABLE READ gives a transaction a
     * consistent snapshot taken at its first read, so a plain SELECT issued <em>after</em>
     * waiting for the customer lock can still return the rows as they were <em>before</em>
     * the other writer committed — a lost update. A locking read always sees the latest
     * committed version, so every debt write reads its rows this way. The lock order is
     * unchanged (customer row first, then its debts), so this cannot deadlock.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM CustomerDebt d WHERE d.customer.id = :customerId "
            + "AND d.status = com.agrostore.debt.persistence.DebtStatus.OPEN "
            + "ORDER BY d.dueDate ASC, d.id ASC")
    List<CustomerDebt> findOpenFifoForUpdate(@Param("customerId") Long customerId);

    /** Every debt of one customer, whatever its status — the basis of the D5 projection. */
    List<CustomerDebt> findByCustomerIdOrderByIdAsc(Long customerId);

    /** Every debt of one customer as a locking read — see {@link #findOpenFifoForUpdate}. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM CustomerDebt d WHERE d.customer.id = :customerId ORDER BY d.id ASC")
    List<CustomerDebt> findByCustomerIdForUpdate(@Param("customerId") Long customerId);

    Optional<CustomerDebt> findByOriginSaleId(Long saleId);

    /** HIGH-4: the same for a whole page of sales in one query instead of one query per row. */
    List<CustomerDebt> findByOriginSaleIdIn(Collection<Long> saleIds);

    /**
     * Accrual candidates for one customer (D8): open, past their due date, and with a
     * watermark still behind {@code today}. A debt whose principal is already zero is left
     * in — it accrues nothing but its watermark must still advance.
     */
    @Query("SELECT d FROM CustomerDebt d WHERE d.customer.id = :customerId "
            + "AND d.status = com.agrostore.debt.persistence.DebtStatus.OPEN "
            + "AND d.dueDate < :today "
            + "AND (d.lastAccrualDate IS NULL OR d.lastAccrualDate < :today) "
            + "ORDER BY d.id ASC")
    List<CustomerDebt> findAccruable(@Param("customerId") Long customerId,
                                     @Param("today") LocalDate today);

    /**
     * The same as {@link #findAccruable} as a locking read: the accrual job writes through
     * these rows, so it must see their latest committed version and not this transaction's
     * earlier snapshot (see {@link #findOpenFifoForUpdate}).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM CustomerDebt d WHERE d.customer.id = :customerId "
            + "AND d.status = com.agrostore.debt.persistence.DebtStatus.OPEN "
            + "AND d.dueDate < :today "
            + "AND (d.lastAccrualDate IS NULL OR d.lastAccrualDate < :today) "
            + "ORDER BY d.id ASC")
    List<CustomerDebt> findAccruableForUpdate(@Param("customerId") Long customerId,
                                              @Param("today") LocalDate today);

    /** One transaction per customer (D13), so the job iterates ids, not debts. */
    @Query("SELECT DISTINCT d.customer.id FROM CustomerDebt d "
            + "WHERE d.status = com.agrostore.debt.persistence.DebtStatus.OPEN "
            + "AND d.dueDate < :today "
            + "AND (d.lastAccrualDate IS NULL OR d.lastAccrualDate < :today) "
            + "ORDER BY d.customer.id ASC")
    List<Long> findCustomerIdsNeedingAccrual(@Param("today") LocalDate today);

    @Query("SELECT DISTINCT d.customer.id FROM CustomerDebt d ORDER BY d.customer.id ASC")
    List<Long> findCustomerIdsWithDebtRows();

    /** The same, bounded — HIGH-S3 (the lock set of a backdated scope=ALL waiver). */
    @Query("SELECT DISTINCT d.customer.id FROM CustomerDebt d ORDER BY d.customer.id ASC")
    List<Long> findCustomerIdsWithDebtRows(Pageable pageable);

    /**
     * HIGH-3 / MEDIUM-6: one page of the customers a reconcile run must compare — those with
     * debt rows <em>or</em> with a non-zero cache, because a customer can diverge in either
     * direction. One ordered, bounded query, so {@code GET /debt/reconcile} is O(page) in
     * candidates instead of O(the whole book) and can be walked page by page without ever
     * silently omitting anyone.
     */
    @Query("SELECT c.id FROM Customer c WHERE c.debtPrincipal <> 0 OR c.debtInterest <> 0 "
            + "OR c.debtPrepaid <> 0 "
            + "OR EXISTS (SELECT 1 FROM CustomerDebt d WHERE d.customer.id = c.id) "
            + "ORDER BY c.id ASC")
    List<Long> findReconcileCandidates(Pageable pageable);

    /**
     * The total number of candidates the reconcile report walks, so {@code GET /debt/reconcile}
     * can report honest paging metadata. It counts candidates, not divergences: divergences are
     * sparse and are only known after comparing each candidate, so the caller walks every page.
     */
    @Query("SELECT COUNT(c.id) FROM Customer c WHERE c.debtPrincipal <> 0 OR c.debtInterest <> 0 "
            + "OR c.debtPrepaid <> 0 "
            + "OR EXISTS (SELECT 1 FROM CustomerDebt d WHERE d.customer.id = c.id)")
    long countReconcileCandidates();

    /**
     * Per-debt list of one customer filtered by status, in FIFO order (§F).
     *
     * <p>HIGH-3: bounded by {@code Pageable}. A customer years in arrears accumulates debt rows
     * without limit and {@code GET /customers/{id}/debts} returned every one of them.
     */
    @Query("SELECT d FROM CustomerDebt d WHERE d.customer.id = :customerId "
            + "AND d.status = :status ORDER BY d.dueDate ASC, d.id ASC")
    List<CustomerDebt> findByCustomerIdAndStatusFifo(@Param("customerId") Long customerId,
                                                      @Param("status") DebtStatus status,
                                                      Pageable pageable);

    /** Per-debt list of one customer, any status, in FIFO order (§F), bounded (HIGH-3). */
    @Query("SELECT d FROM CustomerDebt d WHERE d.customer.id = :customerId "
            + "ORDER BY d.dueDate ASC, d.id ASC")
    List<CustomerDebt> findByCustomerIdFifo(@Param("customerId") Long customerId,
                                             Pageable pageable);

    /**
     * DEBT-11: one page of the customers who are past due, biggest debt first. The sum is
     * computed in SQL so the endpoint stays O(page) rather than O(customers).
     *
     * @param cutoff {@code today - minDaysOverdue}: a customer appears only when their
     *               oldest overdue debt is at least that old
     */
    @Query(value = """
            SELECT new com.agrostore.debt.repository.OverdueDebtAggregate(
                       d.customer.id,
                       SUM(d.principalRemaining + d.interestRemaining),
                       MIN(d.dueDate),
                       COUNT(d.id))
            FROM CustomerDebt d
            WHERE d.status = com.agrostore.debt.persistence.DebtStatus.OPEN
              AND d.dueDate < :today
              AND (d.principalRemaining + d.interestRemaining) > 0
            GROUP BY d.customer.id
            HAVING MIN(d.dueDate) <= :cutoff
            ORDER BY SUM(d.principalRemaining + d.interestRemaining) DESC, d.customer.id ASC
            """,
            countQuery = """
            SELECT COUNT(DISTINCT d.customer.id) FROM CustomerDebt d
            WHERE d.status = com.agrostore.debt.persistence.DebtStatus.OPEN
              AND d.dueDate < :today
              AND d.dueDate <= :cutoff
              AND (d.principalRemaining + d.interestRemaining) > 0
            """)
    Page<OverdueDebtAggregate> findOverdue(@Param("today") LocalDate today,
                                           @Param("cutoff") LocalDate cutoff,
                                           Pageable pageable);

    /** The overdue column of the DEBT-04 lookup: one aggregate query for the whole page. */
    @Query("""
            SELECT new com.agrostore.debt.repository.OverdueDebtAggregate(
                       d.customer.id,
                       SUM(d.principalRemaining + d.interestRemaining),
                       MIN(d.dueDate),
                       COUNT(d.id))
            FROM CustomerDebt d
            WHERE d.customer.id IN :customerIds
              AND d.status = com.agrostore.debt.persistence.DebtStatus.OPEN
              AND d.dueDate < :today
              AND (d.principalRemaining + d.interestRemaining) > 0
            GROUP BY d.customer.id
            """)
    List<OverdueDebtAggregate> aggregateOverdue(@Param("customerIds") List<Long> customerIds,
                                                 @Param("today") LocalDate today);

    /**
     * The due date of this customer's oldest unpaid debt, or null when they owe nothing.
     * The alert messages print it so the shop can tell "over the limit and already late"
     * apart from "over the limit but not due for three weeks".
     */
    @Query("""
            SELECT MIN(d.dueDate) FROM CustomerDebt d
            WHERE d.customer.id = :customerId
              AND d.status = com.agrostore.debt.persistence.DebtStatus.OPEN
              AND (d.principalRemaining + d.interestRemaining) > 0
            """)
    LocalDate findOldestOpenDueDate(@Param("customerId") Long customerId);

    /** The same thing for a whole page of customers, in one grouped pass. */
    @Query("""
            SELECT new com.agrostore.debt.repository.OldestDueDateAggregate(
                       d.customer.id, MIN(d.dueDate))
            FROM CustomerDebt d
            WHERE d.customer.id IN :customerIds
              AND d.status = com.agrostore.debt.persistence.DebtStatus.OPEN
              AND (d.principalRemaining + d.interestRemaining) > 0
            GROUP BY d.customer.id
            """)
    List<OldestDueDateAggregate> aggregateOldestDueDates(
            @Param("customerIds") List<Long> customerIds);

    /** Customers whose caches are non-zero: they must appear in a reconcile run too (D5). */
    @Query("SELECT c.id FROM Customer c WHERE c.debtPrincipal <> 0 OR c.debtInterest <> 0 "
            + "OR c.debtPrepaid <> 0 ORDER BY c.id ASC")
    List<Long> findCustomerIdsWithCachedDebt();

    /**
     * The store-wide debt list ({@code GET /api/v1/debt}): one page of the customers who owe
     * something or hold store credit, with their open-debt aggregates computed in SQL.
     *
     * <p>Answered from the {@code customers} balance caches plus this one grouped pass over
     * {@code customer_debts}; the ledger is never walked and there is no per-row query, so the
     * endpoint is O(page) like the DEBT-04 lookup and the DEBT-11 overdue list.
     *
     * <p>{@code sort} is a bound parameter compared against fixed tokens — the caller's text
     * never becomes part of the ORDER BY clause. Unknown tokens are refused by the controller
     * before they arrive, and would in any case fall through to the stable {@code c.id} tail.
     *
     * @param namePattern the LIKE-escaped term wrapped in {@code %…%}, or {@code %} for no filter
     * @param phonePrefix the LIKE-escaped term followed by {@code %}, or {@code %} for no filter
     * @param minBalance  the clamped balance a customer must reach, {@code 0} for no filter
     */
    @Query(value = """
            SELECT new com.agrostore.debt.repository.CustomerDebtListAggregate(
                       c.id, c.fullName, c.phone,
                       c.debtPrincipal, c.debtInterest, c.debtPrepaid,
                       COALESCE(SUM(CASE WHEN d.dueDate < :today
                                         THEN d.principalRemaining + d.interestRemaining
                                         ELSE 0 END), 0),
                       MIN(d.dueDate),
                       COUNT(d.id))
            FROM Customer c
            LEFT JOIN CustomerDebt d
                   ON d.customer.id = c.id
                  AND d.status = com.agrostore.debt.persistence.DebtStatus.OPEN
                  AND (d.principalRemaining + d.interestRemaining) > 0
            WHERE (LOWER(c.fullName) LIKE LOWER(:namePattern) ESCAPE '!'
                   OR c.phone LIKE :phonePrefix ESCAPE '!')
              AND ((c.debtPrincipal + c.debtInterest - c.debtPrepaid) > 0 OR c.debtPrepaid > 0)
              AND (CASE WHEN (c.debtPrincipal + c.debtInterest - c.debtPrepaid) > 0
                        THEN (c.debtPrincipal + c.debtInterest - c.debtPrepaid)
                        ELSE 0 END) >= :minBalance
              AND (:withCredit = FALSE OR c.debtPrepaid > 0)
              AND (:overdueOnly = FALSE OR EXISTS (
                      SELECT 1 FROM CustomerDebt o WHERE o.customer.id = c.id
                        AND o.status = com.agrostore.debt.persistence.DebtStatus.OPEN
                        AND o.dueDate < :today
                        AND (o.principalRemaining + o.interestRemaining) > 0))
              AND (:currentOnly = FALSE OR NOT EXISTS (
                      SELECT 1 FROM CustomerDebt o WHERE o.customer.id = c.id
                        AND o.status = com.agrostore.debt.persistence.DebtStatus.OPEN
                        AND o.dueDate < :today
                        AND (o.principalRemaining + o.interestRemaining) > 0))
            GROUP BY c.id, c.fullName, c.phone, c.debtPrincipal, c.debtInterest, c.debtPrepaid
            ORDER BY
              CASE WHEN :sort = 'balance'
                   THEN (CASE WHEN (c.debtPrincipal + c.debtInterest - c.debtPrepaid) > 0
                              THEN (c.debtPrincipal + c.debtInterest - c.debtPrepaid)
                              ELSE 0 END)
                   ELSE 0 END DESC,
              CASE WHEN :sort IN ('daysOverdue', 'oldestDueDate') AND MIN(d.dueDate) IS NULL
                   THEN 1 ELSE 0 END ASC,
              CASE WHEN :sort IN ('daysOverdue', 'oldestDueDate') THEN MIN(d.dueDate) END ASC,
              CASE WHEN :sort = 'name' THEN LOWER(c.fullName) END ASC,
              c.id ASC
            """,
            countQuery = """
            SELECT COUNT(c.id)
            FROM Customer c
            WHERE (LOWER(c.fullName) LIKE LOWER(:namePattern) ESCAPE '!'
                   OR c.phone LIKE :phonePrefix ESCAPE '!')
              AND ((c.debtPrincipal + c.debtInterest - c.debtPrepaid) > 0 OR c.debtPrepaid > 0)
              AND (CASE WHEN (c.debtPrincipal + c.debtInterest - c.debtPrepaid) > 0
                        THEN (c.debtPrincipal + c.debtInterest - c.debtPrepaid)
                        ELSE 0 END) >= :minBalance
              AND (:withCredit = FALSE OR c.debtPrepaid > 0)
              AND (:overdueOnly = FALSE OR EXISTS (
                      SELECT 1 FROM CustomerDebt o WHERE o.customer.id = c.id
                        AND o.status = com.agrostore.debt.persistence.DebtStatus.OPEN
                        AND o.dueDate < :today
                        AND (o.principalRemaining + o.interestRemaining) > 0))
              AND (:currentOnly = FALSE OR NOT EXISTS (
                      SELECT 1 FROM CustomerDebt o WHERE o.customer.id = c.id
                        AND o.status = com.agrostore.debt.persistence.DebtStatus.OPEN
                        AND o.dueDate < :today
                        AND (o.principalRemaining + o.interestRemaining) > 0))
            """)
    Page<CustomerDebtListAggregate> findDebtList(@Param("namePattern") String namePattern,
                                                 @Param("phonePrefix") String phonePrefix,
                                                 @Param("minBalance") java.math.BigDecimal minBalance,
                                                 @Param("withCredit") boolean withCredit,
                                                 @Param("overdueOnly") boolean overdueOnly,
                                                 @Param("currentOnly") boolean currentOnly,
                                                 @Param("today") LocalDate today,
                                                 @Param("sort") String sort,
                                                 Pageable pageable);

    /**
     * The store-wide per-debt list ({@code GET /api/v1/debt/debts}): one page of individual
     * {@code customer_debts} rows across every customer, settled and written-off rows included.
     *
     * <p>One query per page — the customer is joined in SQL and the origin sale id is read
     * from the foreign key column, so neither lazy association is ever initialised and there
     * is no N+1. Nothing here writes or locks.
     *
     * <p>{@code sort} is a bound parameter compared against fixed tokens; the caller's text
     * never becomes part of the ORDER BY clause. The optional filters are switched by boolean
     * flags rather than {@code :param IS NULL} so every bound value stays non-null.
     *
     * @param namePattern the LIKE-escaped term wrapped in {@code %...%}, or {@code %} for no filter
     * @param phonePrefix the LIKE-escaped term followed by {@code %}, or {@code %} for no filter
     * @param anyCustomer {@code true} = no customer filter; then {@code customerId} is ignored
     * @param anyStatus   {@code true} = every {@link com.agrostore.debt.persistence.DebtStatus};
     *                    then {@code status} is ignored
     */
    @Query(value = """
            SELECT new com.agrostore.debt.repository.DebtRowAggregate(
                       d.id, c.id, c.fullName, c.phone,
                       d.status, d.originType, os.id,
                       d.principalAmount, d.principalRemaining, d.interestRemaining,
                       d.openedOn, d.dueDate, d.graceDaysGranted, d.lastAccrualDate)
            FROM CustomerDebt d
            JOIN d.customer c
            LEFT JOIN d.originSale os
            WHERE (LOWER(c.fullName) LIKE LOWER(:namePattern) ESCAPE '!'
                   OR c.phone LIKE :phonePrefix ESCAPE '!')
              AND (:anyCustomer = TRUE OR c.id = :customerId)
              AND (:anyStatus = TRUE OR d.status = :status)
              AND (:overdueOnly = FALSE
                   OR (d.dueDate < :today AND (d.principalRemaining + d.interestRemaining) > 0))
            ORDER BY
              CASE WHEN :sort = 'dueDate' THEN d.dueDate END ASC,
              CASE WHEN :sort = 'balance'
                   THEN (d.principalRemaining + d.interestRemaining) ELSE 0 END DESC,
              CASE WHEN :sort = 'openedOn' THEN d.openedOn END DESC,
              CASE WHEN :sort = 'customerName' THEN LOWER(c.fullName) END ASC,
              d.id ASC
            """,
            countQuery = """
            SELECT COUNT(d.id)
            FROM CustomerDebt d
            JOIN d.customer c
            WHERE (LOWER(c.fullName) LIKE LOWER(:namePattern) ESCAPE '!'
                   OR c.phone LIKE :phonePrefix ESCAPE '!')
              AND (:anyCustomer = TRUE OR c.id = :customerId)
              AND (:anyStatus = TRUE OR d.status = :status)
              AND (:overdueOnly = FALSE
                   OR (d.dueDate < :today AND (d.principalRemaining + d.interestRemaining) > 0))
            """)
    Page<DebtRowAggregate> findDebtRows(@Param("namePattern") String namePattern,
                                        @Param("phonePrefix") String phonePrefix,
                                        @Param("anyCustomer") boolean anyCustomer,
                                        @Param("customerId") Long customerId,
                                        @Param("anyStatus") boolean anyStatus,
                                        @Param("status") com.agrostore.debt.persistence.DebtStatus status,
                                        @Param("overdueOnly") boolean overdueOnly,
                                        @Param("today") LocalDate today,
                                        @Param("sort") String sort,
                                        Pageable pageable);
}
