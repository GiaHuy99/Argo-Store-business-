package com.agrostore.customers.api.dto;

import com.agrostore.customers.persistence.AreaUnit;
import com.agrostore.customers.persistence.CropType;
import java.math.BigDecimal;
import java.util.List;

public record CustomerHarvestDto(
        Long customerId,
        String fullName,
        String phone,
        List<CropSummary> crops) {

    public record CropSummary(
            Long id,
            CropType cropType,
            BigDecimal areaValue,
            AreaUnit areaUnit,
            Integer expectedHarvestMonth) {
    }
}
