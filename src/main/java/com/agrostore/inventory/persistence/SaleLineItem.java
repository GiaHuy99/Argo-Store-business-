package com.agrostore.inventory.persistence;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Entity
@Table(name = "sale_line_items")
public class SaleLineItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sale_id", nullable = false)
    private SaleTransaction sale;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "packaging_unit_id", nullable = false)
    private ProductPackagingUnit packagingUnit;

    @Column(name = "qty", nullable = false, precision = 10, scale = 4)
    private BigDecimal qty;

    @Column(name = "base_qty_deducted", nullable = false, precision = 16, scale = 4)
    private BigDecimal baseQtyDeducted;

    @Column(name = "unit_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal unitPrice;

    @Column(name = "cost_price_base", nullable = false, precision = 12, scale = 4)
    private BigDecimal costPriceBase;

    @Column(name = "subtotal", nullable = false, precision = 12, scale = 2)
    private BigDecimal subtotal;

    @Enumerated(EnumType.STRING)
    @Column(name = "sale_mode", nullable = false, length = 20)
    private SaleMode saleMode = SaleMode.WHOLE_UNIT;

    @Enumerated(EnumType.STRING)
    @Column(name = "price_type", nullable = false, length = 10)
    private PriceType priceType = PriceType.WHOLE;

    @Column(name = "entry_index", nullable = false)
    private int entryIndex;

    @OneToMany(mappedBy = "lineItem", cascade = CascadeType.ALL, fetch = FetchType.LAZY, orphanRemoval = true)
    private List<SaleLinePackEvent> packEvents = new ArrayList<>();

    protected SaleLineItem() {
    }

    public SaleLineItem(SaleTransaction sale, Product product, ProductPackagingUnit packagingUnit,
                        BigDecimal qty, BigDecimal baseQtyDeducted, BigDecimal unitPrice,
                        BigDecimal costPriceBase, BigDecimal subtotal) {
        this.sale = sale;
        this.product = product;
        this.packagingUnit = packagingUnit;
        this.qty = qty;
        this.baseQtyDeducted = baseQtyDeducted;
        this.unitPrice = unitPrice;
        this.costPriceBase = costPriceBase;
        this.subtotal = subtotal;
    }

    public SaleLineItem(SaleTransaction sale, Product product, ProductPackagingUnit packagingUnit,
                        BigDecimal qty, BigDecimal baseQtyDeducted, BigDecimal unitPrice,
                        BigDecimal costPriceBase, BigDecimal subtotal,
                        SaleMode saleMode, PriceType priceType, int entryIndex) {
        this(sale, product, packagingUnit, qty, baseQtyDeducted, unitPrice, costPriceBase, subtotal);
        this.saleMode = saleMode;
        this.priceType = priceType;
        this.entryIndex = entryIndex;
    }

    public void addPackEvent(ProductPackagingUnit unit, PackEventType type, int count) {
        this.packEvents.add(new SaleLinePackEvent(this, unit, type, count));
    }

    // ── Getters ────────────────────────────────────────────────────────────────

    public Long getId() {
        return id;
    }

    public SaleTransaction getSale() {
        return sale;
    }

    public Product getProduct() {
        return product;
    }

    public ProductPackagingUnit getPackagingUnit() {
        return packagingUnit;
    }

    public BigDecimal getQty() {
        return qty;
    }

    public BigDecimal getBaseQtyDeducted() {
        return baseQtyDeducted;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public BigDecimal getCostPriceBase() {
        return costPriceBase;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public SaleMode getSaleMode() {
        return saleMode;
    }

    public PriceType getPriceType() {
        return priceType;
    }

    public int getEntryIndex() {
        return entryIndex;
    }

    public List<SaleLinePackEvent> getPackEvents() {
        return Collections.unmodifiableList(packEvents);
    }
}
