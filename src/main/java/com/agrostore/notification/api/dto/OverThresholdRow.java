package com.agrostore.notification.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * One customer on the "nợ vượt ngưỡng" page.
 *
 * @param percentOfLimit  balance as a whole percent of the customer's own limit, or null when
 *                        they have none configured — which is exactly why the shop-wide rules
 *                        exist, so the page must be able to say "no limit" rather than "0%"
 * @param highestThreshold the largest mark this customer is currently past
 * @param amountOver      balance minus that mark
 * @param daysOverdue     days past the oldest due date, or null when nothing is due yet
 * @param rulesBreached   names of every enabled rule this customer is currently past
 */
public record OverThresholdRow(
        Long customerId,
        String fullName,
        String phone,
        BigDecimal balance,
        BigDecimal creditLimit,
        Integer percentOfLimit,
        BigDecimal highestThreshold,
        BigDecimal amountOver,
        LocalDate oldestDueDate,
        Long daysOverdue,
        List<String> rulesBreached) {
}
