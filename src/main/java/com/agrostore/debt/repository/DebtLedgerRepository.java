package com.agrostore.debt.repository;

import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.DebtRefType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * The ledger is append-only (D4), so this repository deliberately extends plain
 * {@link Repository} instead of {@code JpaRepository}: there is no {@code delete*} and no
 * bulk-update method to inherit. {@code save} exists only to insert a brand-new entry —
 * {@link DebtLedgerEntry} maps every column as {@code updatable = false}, so Hibernate
 * cannot emit an UPDATE for a row that already exists even if someone tried.
 */
public interface DebtLedgerRepository extends Repository<DebtLedgerEntry, Long> {

    DebtLedgerEntry save(DebtLedgerEntry entry);

    Optional<DebtLedgerEntry> findById(Long id);

    long count();

    /** Invariant 3 (TRD §5.8): the newest entry's {@code balance_after} is the live balance. */
    Optional<DebtLedgerEntry> findFirstByCustomerIdOrderByIdDesc(Long customerId);

    /** DEBT-02 ledger view, newest first. */
    Page<DebtLedgerEntry> findByCustomerIdOrderByIdDesc(Long customerId, Pageable pageable);

    /**
     * DEBT-10 statement, in <b>event</b> order.
     *
     * <p>HIGH-2: the statement slices by {@code occurred_at} and this module back-dates by
     * design (an opening balance is stamped at {@code opened_on}, a receipt at a past
     * {@code paid_on}), so ordering by {@code id} — insertion order — produced statements whose
     * running balance went backwards and whose opening figure came from a later event. Sliced
     * and ordered by the same key, the lines are the period's events in the order they happened.
     *
     * <p>Bounded by {@code Pageable} (HIGH-3): {@code from} is client-controlled.
     */
    @Query("SELECT e FROM DebtLedgerEntry e WHERE e.customer.id = :customerId "
            + "AND e.occurredAt >= :from AND e.occurredAt <= :to "
            + "ORDER BY e.occurredAt ASC, e.id ASC")
    List<DebtLedgerEntry> findStatementLines(@Param("customerId") Long customerId,
                                             @Param("from") LocalDateTime from,
                                             @Param("to") LocalDateTime to,
                                             Pageable pageable);

    /**
     * DEBT-10: the statement's opening balance. HIGH-2 again — {@code balance_after} is the
     * balance at <em>insertion</em> time and is monotonic in {@code id} only, so the opening
     * figure of a period is the signed sum of every event that happened before it, not the
     * {@code balance_after} of whichever row happens to have the highest id.
     */
    @Query("SELECT COALESCE(SUM(e.amount), 0) FROM DebtLedgerEntry e "
            + "WHERE e.customer.id = :customerId AND e.occurredAt < :before")
    BigDecimal sumAmountBefore(@Param("customerId") Long customerId,
                               @Param("before") LocalDateTime before);

    List<DebtLedgerEntry> findByCustomerIdOrderByIdAsc(Long customerId);

    /**
     * DEBT-02 ledger view with the §F filters, newest first. Two methods rather than one
     * with a nullable enum parameter: a null {@code :type} binding has no inferrable SQL
     * type, so the filtered and unfiltered queries stay separate and explicit.
     */
    @Query("SELECT e FROM DebtLedgerEntry e WHERE e.customer.id = :customerId "
            + "AND e.occurredAt >= :from AND e.occurredAt <= :to "
            + "ORDER BY e.occurredAt DESC, e.id DESC")
    Page<DebtLedgerEntry> searchByPeriod(@Param("customerId") Long customerId,
                                          @Param("from") LocalDateTime from,
                                          @Param("to") LocalDateTime to,
                                          Pageable pageable);

    @Query("SELECT e FROM DebtLedgerEntry e WHERE e.customer.id = :customerId "
            + "AND e.occurredAt >= :from AND e.occurredAt <= :to AND e.entryType = :type "
            + "ORDER BY e.occurredAt DESC, e.id DESC")
    Page<DebtLedgerEntry> searchByPeriodAndType(@Param("customerId") Long customerId,
                                                 @Param("from") LocalDateTime from,
                                                 @Param("to") LocalDateTime to,
                                                 @Param("type") DebtEntryType type,
                                                 Pageable pageable);

    List<DebtLedgerEntry> findByDebtIdAndEntryTypeOrderByIdAsc(Long debtId, DebtEntryType entryType);

    /** What one document did to the debt — e.g. the {@code RETURN_CREDIT} of one return (DEBT-08). */
    List<DebtLedgerEntry> findByEntryTypeAndRefTypeAndRefId(DebtEntryType entryType,
                                                            DebtRefType refType, Long refId);

    /**
     * HIGH-4: the same for a whole page of documents in one query. {@code ReturnServiceImpl
     * .search} used to ask per row, so a 200-row page ran 400+ queries.
     */
    List<DebtLedgerEntry> findByEntryTypeAndRefTypeAndRefIdIn(DebtEntryType entryType,
                                                              DebtRefType refType,
                                                              Collection<Long> refIds);

    long countByCustomerId(Long customerId);
}
