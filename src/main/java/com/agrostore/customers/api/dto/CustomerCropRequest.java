package com.agrostore.customers.api.dto;

import com.agrostore.customers.persistence.AreaUnit;
import com.agrostore.customers.persistence.CropType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

public record CustomerCropRequest(
        @NotNull CropType cropType,
        @NotNull @DecimalMin("0.0001") BigDecimal areaValue,
        @NotNull AreaUnit areaUnit,
        @NotNull @Min(1) @Max(12) Integer plantingMonth,
        @NotNull @Min(1) @Max(12) Integer expectedHarvestMonth,
        String notes) {
}
