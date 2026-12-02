package com.agrostore.inventory.api.dto;

import com.agrostore.debt.api.dto.CreditCheckResponse;

import java.math.BigDecimal;
import java.util.List;

/**
 * @param creditCheck DEBT-05: {@code null} when the request carried no {@code customerId}.
 *                    A preview never returns 409 and never clears {@code canConfirm} because
 *                    of the credit limit — that is a warning only.
 */
public record SalePreviewResponse(
        boolean canConfirm,
        List<PreviewEntry> entries,
        BigDecimal totalAmount,
        List<PreviewStock> stockAfter,
        CreditCheckResponse creditCheck
) {}
