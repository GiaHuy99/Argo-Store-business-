package com.agrostore.reports.repository;

import java.math.BigDecimal;

/**
 * The cash-realized column of TRD §6.2 (FIN-04, D-F5c): the net cash actually received against
 * the sales of the period, and the cost apportioned to that cash.
 *
 * <p>{@code realizedRevenue} is a sum of dated cash events — settlement at the counter, each debt
 * payment allocation, minus the cash part of each return (a refund credited against outstanding
 * debt is no cash movement, DEBT-08). No ratio takes part in it. {@code realizedCogs} is the only
 * apportioned figure: each event's amount times that sale's {@code netCogs / netRevenue} as it
 * stood on the event's own date, zero when that net revenue is zero.
 *
 * <p>Both figures are already signed and already net: a reversal allocation subtracts exactly what
 * the original added, dated by the reversal's own {@code paid_on}, and a payment's cost ratio sees
 * only the returns that existed on the day of that payment — never today's — so a closed period
 * reports the same number next month.
 */
public interface RealizedSalesView {

    BigDecimal getRealizedRevenue();

    BigDecimal getRealizedCogs();
}
