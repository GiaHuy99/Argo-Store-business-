package com.agrostore.inventory.persistence;

import jakarta.persistence.*;

/** Audit of which packages a sale line took sealed or opened (BR-18b). Never used for stock maths. */
@Entity
@Table(name = "sale_line_pack_events")
public class SaleLinePackEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "line_item_id", nullable = false)
    private SaleLineItem lineItem;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "packaging_unit_id", nullable = false)
    private ProductPackagingUnit packagingUnit;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 10)
    private PackEventType eventType;

    @Column(name = "pack_count", nullable = false)
    private int packCount;

    protected SaleLinePackEvent() {
    }

    public SaleLinePackEvent(SaleLineItem lineItem, ProductPackagingUnit packagingUnit,
                             PackEventType eventType, int packCount) {
        this.lineItem = lineItem;
        this.packagingUnit = packagingUnit;
        this.eventType = eventType;
        this.packCount = packCount;
    }

    public Long getId() {
        return id;
    }

    public SaleLineItem getLineItem() {
        return lineItem;
    }

    public ProductPackagingUnit getPackagingUnit() {
        return packagingUnit;
    }

    public PackEventType getEventType() {
        return eventType;
    }

    public int getPackCount() {
        return packCount;
    }
}
