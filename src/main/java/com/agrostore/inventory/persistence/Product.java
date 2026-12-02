package com.agrostore.inventory.persistence;

import com.agrostore.inventory.exception.InsufficientStockException;
import com.agrostore.inventory.exception.InvalidQuantityException;
import com.agrostore.inventory.exception.InventoryInvariantException;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "products")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "category", nullable = false, length = 50)
    private String category;

    @Column(name = "product_type", nullable = false, length = 20)
    private String productType;

    @Enumerated(EnumType.STRING)
    @Column(name = "base_unit", nullable = false, length = 20)
    private BaseUnit baseUnit;

    @Column(name = "stock_base_qty", nullable = false, precision = 16, scale = 4)
    private BigDecimal stockBaseQty = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "sale_mode", nullable = false, length = 20)
    private SaleMode saleMode = SaleMode.WHOLE_UNIT;

    @Column(name = "avg_cost_price_base", nullable = false, precision = 16, scale = 4)
    private BigDecimal avgCostPriceBase = BigDecimal.ZERO;

    @Column(name = "description")
    private String description;

    @Column(name = "is_active", nullable = false)
    private boolean isActive = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected Product() {
    }

    public Product(String name, String category, String productType, BaseUnit baseUnit,
                   String description) {
        this(name, category, productType, baseUnit, SaleMode.WHOLE_UNIT, description);
    }

    public Product(String name, String category, String productType, BaseUnit baseUnit,
                   SaleMode saleMode, String description) {
        this.saleMode = SaleMode.WHOLE_UNIT;
        changeSaleMode(saleMode == null ? SaleMode.WHOLE_UNIT : saleMode, baseUnit);
        this.name = name;
        this.category = category;
        this.productType = productType;
        this.baseUnit = baseUnit;
        this.description = description;
        this.stockBaseQty = BigDecimal.ZERO;
        this.avgCostPriceBase = BigDecimal.ZERO;
        this.isActive = true;
    }

    @PrePersist
    void prePersist() {
        createdAt = LocalDateTime.now();
    }

    // ── Intention-revealing mutation methods ───────────────────────────────────

    public void deductStock(BigDecimal qty) {
        BigDecimal result = this.stockBaseQty.subtract(qty);
        if (result.compareTo(BigDecimal.ZERO) < 0) {
            throw new InsufficientStockException(this.name, this.stockBaseQty);
        }
        this.stockBaseQty = result;
    }

    public void addStock(BigDecimal qty) {
        this.stockBaseQty = this.stockBaseQty.add(qty);
    }

    /**
     * Applies the stock balance computed by the PackageAllocator under the product lock.
     * Never negative (contracts INV-06 §D invariant).
     */
    public void applyAllocatedStock(BigDecimal newStockBaseQty) {
        if (newStockBaseQty == null || newStockBaseQty.signum() < 0) {
            throw new InventoryInvariantException(
                    "Stock of product " + id + " would become negative: " + newStockBaseQty);
        }
        this.stockBaseQty = newStockBaseQty;
    }

    /** BR-4: PIECE products can never be sold partially. */
    public void changeSaleMode(SaleMode newMode) {
        changeSaleMode(newMode, this.baseUnit);
    }

    private void changeSaleMode(SaleMode newMode, BaseUnit unit) {
        if (newMode == SaleMode.PARTIAL && unit == BaseUnit.PIECE) {
            throw new InvalidQuantityException("PIECE_NOT_PARTIAL",
                    "Products counted in pieces cannot be sold partially");
        }
        this.saleMode = newMode;
    }

    public void updateWAC(BigDecimal newWAC) {
        this.avgCostPriceBase = newWAC;
    }

    public void update(String name, String category, String productType,
                       String description, boolean isActive) {
        this.name = name;
        this.category = category;
        this.productType = productType;
        this.description = description;
        this.isActive = isActive;
    }

    // ── Getters ────────────────────────────────────────────────────────────────

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getCategory() {
        return category;
    }

    public String getProductType() {
        return productType;
    }

    public BaseUnit getBaseUnit() {
        return baseUnit;
    }

    public SaleMode getSaleMode() {
        return saleMode;
    }

    public BigDecimal getStockBaseQty() {
        return stockBaseQty;
    }

    public BigDecimal getAvgCostPriceBase() {
        return avgCostPriceBase;
    }

    public String getDescription() {
        return description;
    }

    public boolean isActive() {
        return isActive;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
