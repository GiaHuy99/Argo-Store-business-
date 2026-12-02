package com.agrostore.reports.repository;

/** A {@code customer_crops} row: bare months 1–12, no year (owner decision 4). */
public interface CustomerCropView {
    String getCropType();
    Integer getPlantingMonth();
    Integer getExpectedHarvestMonth();
}
