package com.agrostore.debt.api.dto;

import com.agrostore.customers.persistence.CropType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * DEBT-11 — {@code GET /api/v1/debt/overdue}. Sorted by overdue amount descending and
 * joined with the CRM-03 harvest window, so the shop can call the farmers whose crop is
 * about to come in first ({@code harvestSoon = true}).
 *
 * @param harvestMonthsAhead the window the request asked for, echoed back so the caller can
 *                           label the list ("thu hoạch trong 2 tháng tới")
 */
public record OverdueCustomerResponse(
        Long customerId,
        String customerName,
        String phone,
        BigDecimal balance,
        BigDecimal overdueAmount,
        long daysOverdue,
        LocalDate oldestOverdueDueDate,
        int overdueDebtCount,
        boolean harvestSoon,
        int harvestMonthsAhead,
        List<HarvestCrop> crops
) {

    /** The CRM-03 side of the join: what this farmer is about to harvest. */
    public record HarvestCrop(Long cropId, CropType cropType, Integer expectedHarvestMonth) {
    }
}
