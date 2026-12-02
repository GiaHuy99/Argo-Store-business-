package com.agrostore.inventory.persistence;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "stock_receipts")
public class StockReceipt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "packaging_unit_id", nullable = false)
    private ProductPackagingUnit packagingUnit;

    @Column(name = "received_qty", nullable = false, precision = 12, scale = 4)
    private BigDecimal receivedQty;

    @Column(name = "received_base_qty", nullable = false, precision = 16, scale = 4)
    private BigDecimal receivedBaseQty;

    @Column(name = "shrinkage_rate", nullable = false, precision = 5, scale = 4)
    private BigDecimal shrinkageRate;

    @Column(name = "shrinkage_base_qty", nullable = false, precision = 16, scale = 4)
    private BigDecimal shrinkageBaseQty;

    @Column(name = "shrinkage_cost", nullable = false, precision = 14, scale = 2)
    private BigDecimal shrinkageCost;

    @Column(name = "purchase_price_per_unit", nullable = false, precision = 12, scale = 4)
    private BigDecimal purchasePricePerUnit;

    @Column(name = "previous_avg_cost", nullable = false, precision = 12, scale = 4)
    private BigDecimal previousAvgCost;

    @Column(name = "new_avg_cost", nullable = false, precision = 12, scale = 4)
    private BigDecimal newAvgCost;

    @Column(name = "received_at", nullable = false, updatable = false)
    private LocalDateTime receivedAt;

    @Column(name = "notes")
    private String notes;

    protected StockReceipt() {
    }

    public StockReceipt(Product product, ProductPackagingUnit packagingUnit,
                        BigDecimal receivedQty, BigDecimal receivedBaseQty,
                        BigDecimal shrinkageRate, BigDecimal shrinkageBaseQty, BigDecimal shrinkageCost,
                        BigDecimal purchasePricePerUnit, BigDecimal previousAvgCost,
                        BigDecimal newAvgCost, String notes) {
        this.product = product;
        this.packagingUnit = packagingUnit;
        this.receivedQty = receivedQty;
        this.receivedBaseQty = receivedBaseQty;
        this.shrinkageRate = shrinkageRate;
        this.shrinkageBaseQty = shrinkageBaseQty;
        this.shrinkageCost = shrinkageCost;
        this.purchasePricePerUnit = purchasePricePerUnit;
        this.previousAvgCost = previousAvgCost;
        this.newAvgCost = newAvgCost;
        this.notes = notes;
    }

    @PrePersist
    void prePersist() {
        receivedAt = LocalDateTime.now();
    }

    // ── Getters ────────────────────────────────────────────────────────────────

    public Long getId() {
        return id;
    }

    public Product getProduct() {
        return product;
    }

    public ProductPackagingUnit getPackagingUnit() {
        return packagingUnit;
    }

    public BigDecimal getReceivedQty() {
        return receivedQty;
    }

    public BigDecimal getReceivedBaseQty() {
        return receivedBaseQty;
    }

    public BigDecimal getShrinkageRate() {
        return shrinkageRate;
    }

    public BigDecimal getShrinkageBaseQty() {
        return shrinkageBaseQty;
    }

    public BigDecimal getShrinkageCost() {
        return shrinkageCost;
    }

    public BigDecimal getPurchasePricePerUnit() {
        return purchasePricePerUnit;
    }

    public BigDecimal getPreviousAvgCost() {
        return previousAvgCost;
    }

    public BigDecimal getNewAvgCost() {
        return newAvgCost;
    }

    public LocalDateTime getReceivedAt() {
        return receivedAt;
    }

    public String getNotes() {
        return notes;
    }
}
