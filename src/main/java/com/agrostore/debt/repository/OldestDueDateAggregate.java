package com.agrostore.debt.repository;

import java.time.LocalDate;

/**
 * One customer's earliest unpaid due date, aggregated in the database.
 *
 * <p>Exists so a page of customers costs one grouped query instead of one per row: the
 * "nợ vượt ngưỡng" list can hold hundreds of customers before paging, and asking per
 * customer turned that into hundreds of round trips.
 */
public record OldestDueDateAggregate(Long customerId, LocalDate oldestDueDate) {
}
