package com.agrostore.customers.api.dto;

import com.agrostore.customers.persistence.AreaUnit;
import com.agrostore.customers.persistence.CropType;
import com.agrostore.customers.persistence.CustomerCrop;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CustomerCropResponse(
        Long id,
        Long customerId,
        CropType cropType,
        BigDecimal areaValue,
        AreaUnit areaUnit,
        Integer plantingMonth,
        Integer expectedHarvestMonth,
        String notes,
        LocalDateTime createdAt) {

    public static CustomerCropResponse from(CustomerCrop crop) {
        return new CustomerCropResponse(
                crop.getId(),
                crop.getCustomer().getId(),
                crop.getCropType(),
                crop.getAreaValue(),
                crop.getAreaUnit(),
                crop.getPlantingMonth(),
                crop.getExpectedHarvestMonth(),
                crop.getNotes(),
                crop.getCreatedAt());
    }
}
