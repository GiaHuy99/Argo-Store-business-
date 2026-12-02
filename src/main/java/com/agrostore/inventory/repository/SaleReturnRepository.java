package com.agrostore.inventory.repository;

import com.agrostore.inventory.persistence.SaleReturn;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SaleReturnRepository extends JpaRepository<SaleReturn, Long> {

    List<SaleReturn> findByLineItemId(Long lineItemId);

    @org.springframework.data.jpa.repository.Query(
            "SELECT COALESCE(SUM(r.restoredSealedCount), 0) FROM SaleReturn r WHERE r.lineItem.id = :lineItemId")
    long sumRestoredSealedByLineItemId(@org.springframework.data.repository.query.Param("lineItemId") Long lineItemId);

    /**
     * HIGH-4: {@code originalSale} and {@code lineItem} are both read for every row of the
     * response, so they are fetched with the page instead of one lazy SELECT per row.
     */
    @EntityGraph(attributePaths = {"originalSale", "lineItem"})
    Page<SaleReturn> findByOriginalSaleId(Long originalSaleId, Pageable pageable);

    /** The unfiltered page, with the same graph. */
    @EntityGraph(attributePaths = {"originalSale", "lineItem"})
    @org.springframework.data.jpa.repository.Query("SELECT r FROM SaleReturn r")
    Page<SaleReturn> findAllWithSaleAndLine(Pageable pageable);
}
