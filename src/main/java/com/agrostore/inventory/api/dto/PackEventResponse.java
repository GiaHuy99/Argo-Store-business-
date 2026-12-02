package com.agrostore.inventory.api.dto;

import com.agrostore.inventory.persistence.SaleLinePackEvent;

public record PackEventResponse(Long unitId, String unitName, String eventType, int count) {
    public static PackEventResponse from(SaleLinePackEvent e) {
        return new PackEventResponse(e.getPackagingUnit().getId(), e.getPackagingUnit().getUnitName(),
                e.getEventType().name(), e.getPackCount());
    }
}
