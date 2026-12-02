package com.agrostore.customers.persistence;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "customer_crops")
public class CustomerCrop {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Enumerated(EnumType.STRING)
    @Column(name = "crop_type", nullable = false, length = 20)
    private CropType cropType;

    @Column(name = "area_value", nullable = false, precision = 10, scale = 4)
    private BigDecimal areaValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "area_unit", nullable = false, length = 10)
    private AreaUnit areaUnit;

    @Column(name = "planting_month", nullable = false)
    private Integer plantingMonth;

    @Column(name = "expected_harvest_month", nullable = false)
    private Integer expectedHarvestMonth;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected CustomerCrop() {
    }

    public CustomerCrop(Customer customer, CropType cropType, BigDecimal areaValue,
                        AreaUnit areaUnit, Integer plantingMonth, Integer expectedHarvestMonth,
                        String notes) {
        this.customer = customer;
        this.cropType = cropType;
        this.areaValue = areaValue;
        this.areaUnit = areaUnit;
        this.plantingMonth = plantingMonth;
        this.expectedHarvestMonth = expectedHarvestMonth;
        this.notes = notes;
    }

    @PrePersist
    void prePersist() {
        createdAt = LocalDateTime.now();
    }

    public void update(CropType cropType, BigDecimal areaValue, AreaUnit areaUnit,
                       Integer plantingMonth, Integer expectedHarvestMonth, String notes) {
        this.cropType = cropType;
        this.areaValue = areaValue;
        this.areaUnit = areaUnit;
        this.plantingMonth = plantingMonth;
        this.expectedHarvestMonth = expectedHarvestMonth;
        this.notes = notes;
    }

    public Long getId() {
        return id;
    }

    public Customer getCustomer() {
        return customer;
    }

    public CropType getCropType() {
        return cropType;
    }

    public BigDecimal getAreaValue() {
        return areaValue;
    }

    public AreaUnit getAreaUnit() {
        return areaUnit;
    }

    public Integer getPlantingMonth() {
        return plantingMonth;
    }

    public Integer getExpectedHarvestMonth() {
        return expectedHarvestMonth;
    }

    public String getNotes() {
        return notes;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
