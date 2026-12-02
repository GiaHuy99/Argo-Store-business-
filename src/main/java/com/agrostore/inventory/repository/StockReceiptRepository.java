package com.agrostore.inventory.repository;

import com.agrostore.inventory.persistence.StockReceipt;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public interface StockReceiptRepository extends JpaRepository<StockReceipt, Long> {

    Page<StockReceipt> findByProductId(Long productId, Pageable pageable);

    @Query("""
            SELECT r FROM StockReceipt r
            WHERE (:productId IS NULL OR r.product.id = :productId)
              AND (:from IS NULL OR r.receivedAt >= :from)
              AND (:to IS NULL OR r.receivedAt < :to)
            """)
    Page<StockReceipt> search(@Param("productId") Long productId,
                              @Param("from") LocalDateTime from,
                              @Param("to") LocalDateTime to,
                              Pageable pageable);

    @Query("""
            SELECT COALESCE(SUM(r.shrinkageCost), 0) FROM StockReceipt r
            WHERE (:productId IS NULL OR r.product.id = :productId)
              AND (:from IS NULL OR r.receivedAt >= :from)
              AND (:to IS NULL OR r.receivedAt < :to)
            """)
    BigDecimal sumShrinkageCost(@Param("productId") Long productId,
                                @Param("from") LocalDateTime from,
                                @Param("to") LocalDateTime to);

    /** Rows: [productId, productName, SUM(shrinkageBaseQty), baseUnit] */
    @Query("""
            SELECT r.product.id, r.product.name, SUM(r.shrinkageBaseQty), r.product.baseUnit
            FROM StockReceipt r
            WHERE (:productId IS NULL OR r.product.id = :productId)
              AND (:from IS NULL OR r.receivedAt >= :from)
              AND (:to IS NULL OR r.receivedAt < :to)
            GROUP BY r.product.id, r.product.name, r.product.baseUnit
            ORDER BY r.product.name
            """)
    List<Object[]> shrinkageByProduct(@Param("productId") Long productId,
                                      @Param("from") LocalDateTime from,
                                      @Param("to") LocalDateTime to);
}
