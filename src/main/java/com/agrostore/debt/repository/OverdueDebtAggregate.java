package com.agrostore.debt.repository;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One customer's overdue position, aggregated in the database (DEBT-11, and the overdue
 * column of the DEBT-04 lookup). Keeping the sum in SQL is what lets the lookup answer in
 * two queries instead of one per customer — contracts §H "Lookup speed".
 *
 * @param overdueAmount  principal + interest still owed on the debts already past due
 * @param oldestDueDate  the due date of the oldest of them, i.e. the days-overdue basis
 */
public record OverdueDebtAggregate(Long customerId, BigDecimal overdueAmount,
                                   LocalDate oldestDueDate, Long overdueDebtCount) {
}
