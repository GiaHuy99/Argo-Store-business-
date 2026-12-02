package com.agrostore.inventory.api.dto;

import java.math.BigDecimal;
import java.util.List;

public record PreviewEntry(
        int entryIndex,
        Long productId,
        Long packagingUnitId,
        BigDecimal qty,
        BigDecimal baseQty,
        List<PricedPartResponse> parts,
        List<PackEventResponse> packEvents,
        boolean fromLooseAtWholePrice,
        String allocationText,
        PreviewIssue issue
) {}
