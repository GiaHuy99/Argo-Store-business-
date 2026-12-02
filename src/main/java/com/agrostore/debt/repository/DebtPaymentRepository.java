package com.agrostore.debt.repository;

import com.agrostore.debt.persistence.DebtPayment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Optional;

public interface DebtPaymentRepository extends JpaRepository<DebtPayment, Long> {

    /**
     * Reversal (D11) locks the customer row <em>before</em> reading the payment, so it needs
     * the owner's id without loading the payment first.
     */
    @Query("SELECT p.customer.id FROM DebtPayment p WHERE p.id = :id")
    Optional<Long> findCustomerIdById(@Param("id") Long id);

    /** DEBT-03 list, newest first; both filters optional. */
    @Query("""
            SELECT p FROM DebtPayment p
            WHERE (:customerId IS NULL OR p.customer.id = :customerId)
              AND (:from IS NULL OR p.paidOn >= :from)
              AND (:to IS NULL OR p.paidOn <= :to)
            """)
    Page<DebtPayment> search(@Param("customerId") Long customerId,
                             @Param("from") LocalDate from,
                             @Param("to") LocalDate to,
                             Pageable pageable);

    Optional<DebtPayment> findFirstByCustomerIdOrderByPaidOnDescIdDesc(Long customerId);

    /**
     * The newest payment date of each customer on one page of the store-wide debt list — one
     * aggregate query for the whole page instead of one lookup per row.
     */
    @Query("""
            SELECT new com.agrostore.debt.repository.LastPaymentAggregate(
                       p.customer.id, MAX(p.paidOn))
            FROM DebtPayment p
            WHERE p.customer.id IN :customerIds
            GROUP BY p.customer.id
            """)
    java.util.List<LastPaymentAggregate> aggregateLastPayment(
            @Param("customerIds") java.util.List<Long> customerIds);
}
