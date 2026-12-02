package com.agrostore.inventory.repository;

import com.agrostore.inventory.persistence.SaleTransaction;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Optional;

public interface SaleTransactionRepository extends JpaRepository<SaleTransaction, Long> {

    /**
     * DEBT-01 (contracts §F): the sale list filtered by customer and/or "still owing".
     * Both filters are optional; {@code unpaidOnly} keeps the sales whose debt is not settled.
     */
    @Query("""
            SELECT t FROM SaleTransaction t
            WHERE (:customerId IS NULL OR t.customer.id = :customerId)
              AND (:unpaidOnly = FALSE OR t.debtAmount > 0)
            """)
    Page<SaleTransaction> search(@Param("customerId") Long customerId,
                                 @Param("unpaidOnly") boolean unpaidOnly,
                                 Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM SaleTransaction t WHERE t.id = :id")
    Optional<SaleTransaction> findByIdForUpdate(@Param("id") Long id);

    /**
     * Returns true when total qty returned across all line items of the sale equals
     * total qty sold — computed in one query to avoid N+1.
     * Must be called after the new SaleReturn has been flushed within the same transaction.
     */
    @Query("""
            SELECT CASE
                WHEN SUM(li.qty) = SUM(
                    COALESCE((SELECT SUM(r.returnQty) FROM SaleReturn r WHERE r.lineItem = li), 0)
                )
                THEN true ELSE false END
            FROM SaleLineItem li
            WHERE li.sale.id = :saleId
            """)
    boolean isFullyReturned(@Param("saleId") Long saleId);
}
