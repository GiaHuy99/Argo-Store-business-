package com.agrostore.debt.it;

import com.agrostore.debt.exception.CustomerRequiredForCreditException;
import com.agrostore.debt.exception.InvalidPaymentAmountException;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.DebtOriginType;
import com.agrostore.debt.persistence.DebtStatus;
import com.agrostore.inventory.api.dto.CreateSaleRequest;
import com.agrostore.inventory.api.dto.SaleTransactionResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Step 4 — DEBT-01 / DEBT-05: a sale settled partly or wholly on credit (contracts §H row
 * "Sale with debt"). One debt row and one {@code SALE_DEBT} ledger entry per credit sale,
 * and {@code total = prepaidApplied + amountPaid + debtAmount} always holds (D16).
 */
class SaleWithDebtIntegrationTest extends DebtIntegrationTestBase {

    /** 100 kg of fertilizer at 20 000 đ/kg = exactly 2 000 000 đ. */
    private List<Long> hundredKilos() {
        return fertilizer(3);
    }

    private CreateSaleRequest creditSale(List<Long> f, String qty, Long customerId,
                                         String amountPaid, LocalDate dueDate, String reason) {
        return new CreateSaleRequest(List.of(line(f.get(0), f.get(2), qty)), customerId,
                amountPaid == null ? null : bd(amountPaid), null, dueDate, reason);
    }

    @Test
    @DisplayName("paid in full creates no debt row and no ledger entry")
    void paidInFullCreatesNoDebt() {
        Long customerId = customer(0, "2.00");
        List<Long> f = hundredKilos();

        SaleTransactionResponse sale = saleService.create(creditSale(f, "100", customerId, null, null, null));

        assertThat(sale.totalAmount()).isEqualByComparingTo("2000000.00");
        assertThat(sale.amountPaid()).isEqualByComparingTo("2000000.00");
        assertThat(sale.debtAmount()).isEqualByComparingTo("0.00");
        assertThat(sale.prepaidApplied()).isEqualByComparingTo("0.00");
        assertThat(sale.customerId()).isEqualTo(customerId);
        assertThat(sale.dueDate()).isNull();
        assertThat(debtRepository.findByCustomerIdOrderByIdAsc(customerId)).isEmpty();
        assertThat(ledgerRepository.countByCustomerId(customerId)).isZero();
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("full credit: amountPaid=0 puts the whole sale on the books with one SALE_DEBT entry")
    void fullCredit() {
        Long customerId = customer(0, "2.00");
        List<Long> f = hundredKilos();

        SaleTransactionResponse sale = saleService.create(creditSale(f, "100", customerId, "0", null, null));

        assertThat(sale.debtAmount()).isEqualByComparingTo("2000000.00");
        assertThat(sale.amountPaid()).isEqualByComparingTo("0.00");
        assertThat(sale.dueDate()).isEqualTo(LocalDate.now());
        CustomerDebt debt = onlyDebt(customerId);
        assertThat(debt.getOriginType()).isEqualTo(DebtOriginType.SALE);
        assertThat(debt.getOriginSale().getId()).isEqualTo(sale.id());
        assertThat(debt.getPrincipalAmount()).isEqualByComparingTo("2000000.00");
        assertThat(debt.getPrincipalRemaining()).isEqualByComparingTo("2000000.00");
        assertThat(debt.getInterestRemaining()).isEqualByComparingTo("0.00");
        assertThat(debt.getStatus()).isEqualTo(DebtStatus.OPEN);
        assertThat(debt.getGraceDaysGranted()).isZero();
        assertThat(debt.getLastAccrualDate()).isNull();

        List<DebtLedgerEntry> entries = ledgerRepository.findByCustomerIdOrderByIdAsc(customerId);
        assertThat(entries).singleElement().satisfies(e -> {
            assertThat(e.getEntryType()).isEqualTo(DebtEntryType.SALE_DEBT);
            assertThat(e.getAmount()).isEqualByComparingTo("2000000.00");
            assertThat(e.getPrincipalDelta()).isEqualByComparingTo("2000000.00");
            assertThat(e.getInterestDelta()).isEqualByComparingTo("0.00");
            assertThat(e.getBalanceAfter()).isEqualByComparingTo("2000000.00");
            assertThat(e.getRefId()).isEqualTo(sale.id());
        });
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("2000000.00");
    }

    @Test
    @DisplayName("partial payment: 2 000 000 sale, 500 000 received → 1 500 000 debt")
    void partialPayment() {
        Long customerId = customer(0, "2.00");
        List<Long> f = hundredKilos();

        SaleTransactionResponse sale = saleService.create(
                creditSale(f, "100", customerId, "500000", null, null));

        assertThat(sale.amountPaid()).isEqualByComparingTo("500000.00");
        assertThat(sale.debtAmount()).isEqualByComparingTo("1500000.00");
        assertTotalInvariant(sale);
        assertThat(onlyDebt(customerId).getPrincipalRemaining()).isEqualByComparingTo("1500000.00");
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1500000.00");
    }

    @Test
    @DisplayName("walk-in + partial payment → 400 CUSTOMER_REQUIRED_FOR_CREDIT and nothing is written")
    void walkInPartialRejected() {
        List<Long> f = hundredKilos();
        BigDecimal stockBefore = stock(f.get(0));
        long salesBefore = count("sale_transactions");
        long debtsBefore = count("customer_debts");

        assertThatThrownBy(() -> saleService.create(creditSale(f, "100", null, "500000", null, null)))
                .isInstanceOf(CustomerRequiredForCreditException.class)
                .satisfies(e -> assertThat(((CustomerRequiredForCreditException) e).getCode())
                        .isEqualTo("CUSTOMER_REQUIRED_FOR_CREDIT"));

        assertThat(stock(f.get(0))).isEqualByComparingTo(stockBefore);
        assertThat(count("sale_transactions")).isEqualTo(salesBefore);
        assertThat(count("customer_debts")).isEqualTo(debtsBefore);
    }

    @Test
    @DisplayName("amountPaid larger than the sale total → 400 INVALID_PAYMENT_AMOUNT")
    void amountPaidTooLarge() {
        Long customerId = customer(0, "2.00");
        List<Long> f = hundredKilos();

        assertThatThrownBy(() -> saleService.create(creditSale(f, "100", customerId, "2500000", null, null)))
                .isInstanceOf(InvalidPaymentAmountException.class)
                .satisfies(e -> assertThat(((InvalidPaymentAmountException) e).getCode())
                        .isEqualTo("INVALID_PAYMENT_AMOUNT"));
        assertThat(debtRepository.findByCustomerIdOrderByIdAsc(customerId)).isEmpty();
    }

    @Test
    @DisplayName("due date defaults to the sale date + the customer's grace days, snapshotted on the debt (D7)")
    void dueDateFromGraceDays() {
        Long customerId = customer(30, "2.00");
        List<Long> f = hundredKilos();

        SaleTransactionResponse sale = saleService.create(creditSale(f, "100", customerId, "0", null, null));

        assertThat(sale.dueDate()).isEqualTo(LocalDate.now().plusDays(30));
        CustomerDebt debt = onlyDebt(customerId);
        assertThat(debt.getDueDate()).isEqualTo(LocalDate.now().plusDays(30));
        assertThat(debt.getOpenedOn()).isEqualTo(LocalDate.now());
        assertThat(debt.getGraceDaysGranted()).isEqualTo(30);
    }

    @Test
    @DisplayName("an explicit due date wins and the grace days actually granted are snapshotted")
    void explicitDueDate() {
        Long customerId = customer(0, "2.00");
        List<Long> f = hundredKilos();
        LocalDate due = LocalDate.now().plusDays(7);

        SaleTransactionResponse sale = saleService.create(creditSale(f, "100", customerId, "0", due, null));

        assertThat(sale.dueDate()).isEqualTo(due);
        assertThat(onlyDebt(customerId).getGraceDaysGranted()).isEqualTo(7);
    }

    @Test
    @DisplayName("store credit is spent before any debt is created (D17): PREPAID_APPLIED + SALE_DEBT sum to the total")
    void storeCreditSpentFirst() {
        Long customerId = customer(0, "2.00");
        storeCredit(customerId, "300000.00");
        List<Long> f = hundredKilos();

        SaleTransactionResponse sale = saleService.create(creditSale(f, "100", customerId, "0", null, null));

        assertThat(sale.prepaidApplied()).isEqualByComparingTo("300000.00");
        assertThat(sale.debtAmount()).isEqualByComparingTo("1700000.00");
        assertTotalInvariant(sale);
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1700000.00");

        List<DebtLedgerEntry> entries = ledgerRepository.findByCustomerIdOrderByIdAsc(customerId);
        List<DebtLedgerEntry> saleEntries = entries.stream()
                .filter(e -> e.getEntryType() == DebtEntryType.PREPAID_APPLIED
                        || e.getEntryType() == DebtEntryType.SALE_DEBT)
                .toList();
        assertThat(saleEntries).hasSize(2);
        assertThat(saleEntries.get(0).getEntryType()).isEqualTo(DebtEntryType.PREPAID_APPLIED);
        assertThat(saleEntries.get(0).getPrepaidDelta()).isEqualByComparingTo("-300000.00");
        assertThat(saleEntries.get(1).getEntryType()).isEqualTo(DebtEntryType.SALE_DEBT);
        assertThat(saleEntries.stream().map(DebtLedgerEntry::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("2000000.00");
    }

    @Test
    @DisplayName("store credit larger than the sale leaves no debt and reduces the credit (D6, D17)")
    void storeCreditLargerThanSale() {
        Long customerId = customer(0, "2.00");
        storeCredit(customerId, "2500000.00");
        List<Long> f = hundredKilos();

        SaleTransactionResponse sale = saleService.create(creditSale(f, "100", customerId, null, null, null));

        assertThat(sale.prepaidApplied()).isEqualByComparingTo("2000000.00");
        assertThat(sale.amountPaid()).isEqualByComparingTo("0.00");
        assertThat(sale.debtAmount()).isEqualByComparingTo("0.00");
        assertTotalInvariant(sale);
        assertThat(cachedPrepaid(customerId)).isEqualByComparingTo("500000.00");
        assertThat(debtRepository.findByCustomerIdOrderByIdAsc(customerId)).isEmpty();
    }

    private CustomerDebt onlyDebt(Long customerId) {
        List<CustomerDebt> debts = debtRepository.findByCustomerIdOrderByIdAsc(customerId);
        assertThat(debts).hasSize(1);
        return debts.getFirst();
    }

    /** D16: {@code total = prepaidApplied + amountPaid + debtAmount}. */
    private static void assertTotalInvariant(SaleTransactionResponse sale) {
        assertThat(sale.prepaidApplied().add(sale.amountPaid()).add(sale.debtAmount()))
                .isEqualByComparingTo(sale.totalAmount());
    }
}
