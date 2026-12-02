package com.agrostore.inventory.persistence;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "sale_returns")
public class SaleReturn {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "original_sale_id", nullable = false)
    private SaleTransaction originalSale;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "line_item_id", nullable = false)
    private SaleLineItem lineItem;

    @Column(name = "return_qty", nullable = false, precision = 10, scale = 4)
    private BigDecimal returnQty;

    @Column(name = "base_qty_restored", nullable = false, precision = 16, scale = 4)
    private BigDecimal baseQtyRestored;

    @Column(name = "restored_sealed_count", nullable = false)
    private int restoredSealedCount;

    @Column(name = "refund_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal refundAmount = BigDecimal.ZERO;

    @Column(name = "returned_at", nullable = false, updatable = false)
    private LocalDateTime returnedAt;

    @Column(name = "reason")
    private String reason;

    protected SaleReturn() {
    }

    public SaleReturn(SaleTransaction originalSale, SaleLineItem lineItem,
                      BigDecimal returnQty, BigDecimal baseQtyRestored, String reason) {
        this.originalSale = originalSale;
        this.lineItem = lineItem;
        this.returnQty = returnQty;
        this.baseQtyRestored = baseQtyRestored;
        this.reason = reason;
    }

    public SaleReturn(SaleTransaction originalSale, SaleLineItem lineItem,
                      BigDecimal returnQty, BigDecimal baseQtyRestored,
                      int restoredSealedCount, BigDecimal refundAmount, String reason) {
        this(originalSale, lineItem, returnQty, baseQtyRestored, reason);
        this.restoredSealedCount = restoredSealedCount;
        this.refundAmount = refundAmount;
    }

    @PrePersist
    void prePersist() {
        returnedAt = LocalDateTime.now();
    }

    // ── Getters ────────────────────────────────────────────────────────────────

    public Long getId() {
        return id;
    }

    public SaleTransaction getOriginalSale() {
        return originalSale;
    }

    public SaleLineItem getLineItem() {
        return lineItem;
    }

    public BigDecimal getReturnQty() {
        return returnQty;
    }

    public BigDecimal getBaseQtyRestored() {
        return baseQtyRestored;
    }

    public int getRestoredSealedCount() {
        return restoredSealedCount;
    }

    public BigDecimal getRefundAmount() {
        return refundAmount;
    }

    public LocalDateTime getReturnedAt() {
        return returnedAt;
    }

    public String getReason() {
        return reason;
    }
}
