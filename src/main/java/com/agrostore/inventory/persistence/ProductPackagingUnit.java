package com.agrostore.inventory.persistence;

import com.agrostore.inventory.exception.InventoryInvariantException;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "product_packaging_units")
public class ProductPackagingUnit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(name = "unit_name", nullable = false, length = 100)
    private String unitName;

    @Column(name = "conversion_factor", nullable = false, precision = 14, scale = 4)
    private BigDecimal conversionFactor;

    /** Price of one sealed package (null for measure units). */
    @Column(name = "whole_package_price", precision = 12, scale = 2)
    private BigDecimal wholePackagePrice;

    /** Price per 1 of this unit when sold partially / from loose stock. */
    @Column(name = "partial_price", precision = 12, scale = 2)
    private BigDecimal partialPrice;

    @Column(name = "is_package", nullable = false)
    private boolean isPackage = true;

    @Column(name = "sealed_count", nullable = false)
    private int sealedCount = 0;

    @Column(name = "min_sale_qty", precision = 10, scale = 3)
    private BigDecimal minSaleQty;

    @Column(name = "qty_step", precision = 10, scale = 3)
    private BigDecimal qtyStep;

    @Column(name = "is_default", nullable = false)
    private boolean isDefault = false;

    @Column(name = "is_active", nullable = false)
    private boolean isActive = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected ProductPackagingUnit() {
    }

    public ProductPackagingUnit(Product product, String unitName, BigDecimal conversionFactor,
                                boolean isPackage, BigDecimal wholePackagePrice, BigDecimal partialPrice,
                                BigDecimal minSaleQty, BigDecimal qtyStep, boolean isDefault) {
        this.product = product;
        this.unitName = unitName;
        this.conversionFactor = conversionFactor;
        this.isPackage = isPackage;
        this.wholePackagePrice = wholePackagePrice;
        this.partialPrice = partialPrice;
        this.minSaleQty = minSaleQty;
        this.qtyStep = qtyStep;
        this.isDefault = isDefault;
        this.isActive = true;
        this.sealedCount = 0;
    }

    @PrePersist
    void prePersist() {
        createdAt = LocalDateTime.now();
    }

    // ── Intention-revealing mutation methods ───────────────────────────────────

    public void update(String unitName, BigDecimal conversionFactor, boolean isPackage,
                       BigDecimal wholePackagePrice, BigDecimal partialPrice,
                       BigDecimal minSaleQty, BigDecimal qtyStep, boolean isDefault) {
        this.unitName = unitName;
        this.conversionFactor = conversionFactor;
        this.isPackage = isPackage;
        this.wholePackagePrice = wholePackagePrice;
        this.partialPrice = partialPrice;
        this.minSaleQty = minSaleQty;
        this.qtyStep = qtyStep;
        this.isDefault = isDefault;
    }

    /** Sealed packages handed over whole. Caller must hold the product lock. */
    public void takeSealed(int n) {
        applySealedCount(this.sealedCount - n);
    }

    /** One sealed package is opened; its contents become loose stock. */
    public void openOne() {
        applySealedCount(this.sealedCount - 1);
    }

    /** Sealed packages received or returned unopened. */
    public void addSealed(int n) {
        applySealedCount(this.sealedCount + n);
    }

    /** Applies the sealed count computed by the PackageAllocator. Caller must hold the product lock. */
    public void applySealedCount(int newCount) {
        if (newCount < 0) {
            throw new InventoryInvariantException(
                    "Sealed count of unit " + id + " would become negative: " + newCount);
        }
        if (newCount > 0 && !isPackage) {
            throw new InventoryInvariantException(
                    "Measure unit " + id + " cannot hold sealed packages");
        }
        this.sealedCount = newCount;
    }

    public void clearDefault() {
        this.isDefault = false;
    }

    public void deactivate() {
        this.isActive = false;
    }

    // ── Getters ────────────────────────────────────────────────────────────────

    public Long getId() {
        return id;
    }

    public Product getProduct() {
        return product;
    }

    public String getUnitName() {
        return unitName;
    }

    public BigDecimal getConversionFactor() {
        return conversionFactor;
    }

    public BigDecimal getWholePackagePrice() {
        return wholePackagePrice;
    }

    public BigDecimal getPartialPrice() {
        return partialPrice;
    }

    public boolean isPackage() {
        return isPackage;
    }

    public int getSealedCount() {
        return sealedCount;
    }

    public BigDecimal getMinSaleQty() {
        return minSaleQty;
    }

    public BigDecimal getQtyStep() {
        return qtyStep;
    }

    public boolean isDefault() {
        return isDefault;
    }

    public boolean isActive() {
        return isActive;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
