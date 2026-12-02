package com.agrostore.inventory.repository;

import com.agrostore.inventory.persistence.ProductPackagingUnit;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProductPackagingUnitRepository extends JpaRepository<ProductPackagingUnit, Long> {

    List<ProductPackagingUnit> findByProductIdAndIsActiveTrue(Long productId);

    List<ProductPackagingUnit> findByProductIdIn(List<Long> productIds);

    /**
     * Locking read of a product's active units. Must be called AFTER the product row is locked
     * (lock order product → units, D11). Under MySQL REPEATABLE READ a plain SELECT would return the
     * transaction's snapshot, i.e. a stale sealed_count if another sale committed meanwhile.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM ProductPackagingUnit u WHERE u.product.id = :productId AND u.isActive = true ORDER BY u.id")
    List<ProductPackagingUnit> findActiveByProductIdForUpdate(@Param("productId") Long productId);

    /** Locking read of one unit; call after locking its product. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM ProductPackagingUnit u WHERE u.id = :id")
    Optional<ProductPackagingUnit> findByIdForUpdate(@Param("id") Long id);
}
