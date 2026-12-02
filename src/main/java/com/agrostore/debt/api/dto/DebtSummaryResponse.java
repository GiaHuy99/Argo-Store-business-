package com.agrostore.debt.api.dto;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.debt.domain.DebtBalanceAssembler.DebtProjection;
import com.agrostore.debt.persistence.DebtPayment;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * DEBT-04 summary — {@code GET /api/v1/customers/{id}/debt}. Field names are exactly the
 * {@code DebtSummary} interface of contracts §G.
 *
 * <p>Built from {@link DebtProjection}, never from {@code Customer.debtBalance()}: a customer
 * holding store credit has a signed cache balance but must answer {@code balance = 0} with
 * {@code storeCredit > 0} (D6).
 */
public record DebtSummaryResponse(
        Long customerId,
        String customerName,
        String phone,
        BigDecimal balance,
        BigDecimal principal,
        BigDecimal interest,
        BigDecimal prepaid,
        BigDecimal storeCredit,
        BigDecimal overdueAmount,
        long daysOverdue,
        LocalDate oldestUnpaidDate,
        BigDecimal creditLimit,
        BigDecimal remainingCredit,
        int openDebtCount,
        LocalDate lastPaymentOn,
        BigDecimal lastPaymentAmount
) {

    public static DebtSummaryResponse of(Customer customer, DebtProjection projection,
                                          DebtPayment lastPayment) {
        return new DebtSummaryResponse(
                customer.getId(),
                customer.getFullName(),
                customer.getPhone(),
                projection.balance(),
                projection.principal(),
                projection.interest(),
                projection.storeCredit(),
                projection.storeCredit(),
                projection.overdueAmount(),
                projection.daysOverdue(),
                projection.oldestUnpaidDate(),
                projection.creditLimit(),
                projection.remainingCredit(),
                projection.openDebtCount(),
                lastPayment == null ? null : lastPayment.getPaidOn(),
                lastPayment == null ? null : lastPayment.getAmount());
    }
}
