package com.agrostore.debt.repository;

import com.agrostore.debt.persistence.InterestWaiver;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

/**
 * DEBT-13 waivers (D19). A waiver is never deleted and never edited except to accumulate
 * {@code interest_forgone}, to link its {@code WRITE_OFF} and to revoke it forward-only.
 */
public interface InterestWaiverRepository extends JpaRepository<InterestWaiver, Long> {

    /**
     * Every waiver that can possibly touch a day in {@code [from, to]} for this customer:
     * the {@code ALL}-scope rows plus the customer's own {@code CUSTOMER} and {@code DEBT}
     * rows. Scope narrowing per debt happens in Java, so one query serves a whole accrual
     * run for one customer and the calculator stays pure.
     */
    @Query("SELECT w FROM InterestWaiver w WHERE "
            + "(w.scope = com.agrostore.debt.persistence.WaiverScope.ALL "
            + " OR w.customer.id = :customerId) "
            + "AND w.fromDate <= :to AND w.toDate >= :from "
            + "ORDER BY w.id ASC")
    List<InterestWaiver> findCovering(@Param("customerId") Long customerId,
                                      @Param("from") LocalDate from,
                                      @Param("to") LocalDate to);

    /** Waivers whose window still contains {@code day} after any revocation (D19). */
    @Query("SELECT w FROM InterestWaiver w WHERE "
            + "(:customerId IS NULL OR w.scope = com.agrostore.debt.persistence.WaiverScope.ALL "
            + " OR w.customer.id = :customerId) "
            + "AND (:activeOn IS NULL OR (w.fromDate <= :activeOn AND w.toDate >= :activeOn "
            + "     AND (w.revokedOn IS NULL OR w.revokedOn > :activeOn))) "
            + "ORDER BY w.id DESC")
    Page<InterestWaiver> search(@Param("customerId") Long customerId,
                                @Param("activeOn") LocalDate activeOn,
                                Pageable pageable);

    /** Every waiver pinned to one debt — used when a debt-scoped window is backdated. */
    List<InterestWaiver> findByDebtIdOrderByIdAsc(Long debtId);
}
