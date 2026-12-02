package com.agrostore.inventory.api.dto;

import org.springframework.data.domain.Page;

import java.util.List;

public record StockReceiptPageResponse(
        List<StockReceiptResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        ReceiptTotals totals
) {
    public static StockReceiptPageResponse from(Page<StockReceiptResponse> page, ReceiptTotals totals) {
        return new StockReceiptPageResponse(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages(), totals);
    }
}
