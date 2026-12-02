package com.agrostore.debt.repository;

import java.time.LocalDate;

/** The newest {@code paid_on} of one customer — one query for a whole page, never per row. */
public record LastPaymentAggregate(Long customerId, LocalDate lastPaymentOn) {
}
