package com.agrostore.debt.it;

import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.DebtStatus;
import com.agrostore.inventory.api.dto.CreateReturnRequest;
import com.agrostore.inventory.api.dto.CreateSaleRequest;
import com.agrostore.inventory.api.dto.SaleReturnResponse;
import com.agrostore.inventory.api.dto.SaleTransactionResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DEBT-08, STEP 7 (contracts §H row "Returns"): a return reduces the sale's debt
 * <b>principal</b> before any cash leaves the drawer, and never touches interest — not even
 * a full return (D18). There is no {@code INTEREST_CANCELLED} entry type and no automatic
 * path that zeroes interest; only DEBT-12 ever removes interest.
 */
class ReturnOnCreditSaleIT extends DebtIntegrationTestBase {

    /** 100 kg of fertilizer at 20 000 đ/kg = exactly 2 000 000 đ. */
    private SaleTransactionResponse creditSale(List<Long> f, String qty, Long customerId,
                                               String amountPaid) {
        return saleService.create(new CreateSaleRequest(List.of(line(f.get(0), f.get(2), qty)),
                customerId, bd(amountPaid), null, LocalDate.now().minusDays(40), null));
    }

    private SaleReturnResponse returnKilos(SaleTransactionResponse sale, String qty) {
        return returnService.create(new CreateReturnRequest(sale.id(),
                sale.lineItems().getFirst().id(), bd(qty), 0, "IT return"));
    }

    private CustomerDebt debtOfSale(Long saleId) {
        return debtRepository.findByOriginSaleId(saleId).orElseThrow();
    }

    @Test
    @DisplayName("D18: a partial return reduces principal only and leaves the interest untouched")
    void partialReturnLeavesInterestUntouched() {
        Long customerId = customer(0, "2.00");
        List<Long> f = fertilizer(3);
        SaleTransactionResponse sale = creditSale(f, "100", customerId, "0");
        Long debtId = debtOfSale(sale.id()).getId();
        accrue(customerId, debtId, "40000.00", LocalDate.now().minusDays(1));

        SaleReturnResponse ret = returnKilos(sale, "25");          // 25 x 20 000 = 500 000

        assertThat(ret.refundAmount()).isEqualByComparingTo("500000.00");
        assertThat(ret.debtReduced()).isEqualByComparingTo("500000.00");
        assertThat(ret.cashRefund()).isEqualByComparingTo("0.00");
        assertThat(ret.interestStillOwed()).isEqualByComparingTo("40000.00");

        CustomerDebt debt = debt(debtId);
        assertThat(debt.getPrincipalRemaining()).isEqualByComparingTo("1500000.00");
        assertThat(debt.getInterestRemaining()).isEqualByComparingTo("40000.00");
        assertThat(debt.getInterestAccrued()).isEqualByComparingTo("40000.00");
        assertThat(debt.getStatus()).isEqualTo(DebtStatus.OPEN);
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1500000.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("40000.00");

        List<DebtLedgerEntry> credits = ledgerRepository.findByDebtIdAndEntryTypeOrderByIdAsc(
                debtId, DebtEntryType.RETURN_CREDIT);
        assertThat(credits).hasSize(1);
        assertThat(credits.getFirst().getPrincipalDelta()).isEqualByComparingTo("-500000.00");
        assertThat(credits.getFirst().getInterestDelta()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("D18: a FULL return leaves the interest owed in full and the debt OPEN")
    void fullReturnLeavesInterestOwedInFull() {
        Long customerId = customer(0, "2.00");
        List<Long> f = fertilizer(3);
        SaleTransactionResponse sale = creditSale(f, "100", customerId, "0");
        Long debtId = debtOfSale(sale.id()).getId();
        accrue(customerId, debtId, "40000.00", LocalDate.now().minusDays(1));

        SaleReturnResponse ret = returnKilos(sale, "100");

        assertThat(ret.debtReduced()).isEqualByComparingTo("2000000.00");
        assertThat(ret.cashRefund()).isEqualByComparingTo("0.00");
        assertThat(ret.interestStillOwed()).isEqualByComparingTo("40000.00");

        CustomerDebt debt = debt(debtId);
        assertThat(debt.getPrincipalRemaining()).isEqualByComparingTo("0.00");
        assertThat(debt.getInterestRemaining()).isEqualByComparingTo("40000.00");
        assertThat(debt.getInterestAccrued()).isEqualByComparingTo("40000.00");
        assertThat(debt.getStatus()).isEqualTo(DebtStatus.OPEN);
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("40000.00");
        // No code path zeroes interest except DEBT-12: the ledger holds no such entry.
        assertThat(ledgerRepository.findByCustomerIdOrderByIdAsc(customerId))
                .noneMatch(e -> e.getEntryType() == DebtEntryType.WRITE_OFF);
    }

    @Test
    @DisplayName("that debt stops accruing but is still collectable, and settles once the interest is paid")
    void zeroPrincipalStopsAccruingButStaysCollectable() {
        Long customerId = customer(0, "2.00");
        List<Long> f = fertilizer(3);
        SaleTransactionResponse sale = creditSale(f, "100", customerId, "0");
        Long debtId = debtOfSale(sale.id()).getId();
        accrue(customerId, debtId, "40000.00", LocalDate.now().minusDays(1));
        returnKilos(sale, "100");

        accrualService.accrueForCustomer(customerId, LocalDate.now().plusDays(10));

        assertThat(debt(debtId).getInterestRemaining()).isEqualByComparingTo("40000.00");
        assertThat(debt(debtId).getStatus()).isEqualTo(DebtStatus.OPEN);

        pay(customerId, "40000.00", false);
        assertThat(debt(debtId).getStatus()).isEqualTo(DebtStatus.SETTLED);
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("the refund is capped at that sale's remaining principal; the excess is cash")
    void excessRefundIsPaidAsCash() {
        Long customerId = customer(0, "2.00");
        List<Long> f = fertilizer(3);
        // 1 500 000 paid in cash, only 500 000 left on the books.
        SaleTransactionResponse sale = creditSale(f, "100", customerId, "1500000");
        Long debtId = debtOfSale(sale.id()).getId();
        assertThat(debt(debtId).getPrincipalRemaining()).isEqualByComparingTo("500000.00");

        SaleReturnResponse ret = returnKilos(sale, "50");          // refund 1 000 000

        assertThat(ret.refundAmount()).isEqualByComparingTo("1000000.00");
        assertThat(ret.debtReduced()).isEqualByComparingTo("500000.00");
        assertThat(ret.cashRefund()).isEqualByComparingTo("500000.00");
        assertThat(debt(debtId).getPrincipalRemaining()).isEqualByComparingTo("0.00");
        assertThat(debt(debtId).getStatus()).isEqualTo(DebtStatus.SETTLED);
    }

    @Test
    @DisplayName("interest already paid is never refunded by a return")
    void interestAlreadyPaidIsNotRefunded() {
        Long customerId = customer(0, "2.00");
        List<Long> f = fertilizer(3);
        SaleTransactionResponse sale = creditSale(f, "100", customerId, "0");
        Long debtId = debtOfSale(sale.id()).getId();
        accrue(customerId, debtId, "40000.00", LocalDate.now().minusDays(1));
        pay(customerId, "40000.00", false);                        // pays the interest first
        assertThat(debt(debtId).getInterestRemaining()).isEqualByComparingTo("0.00");

        SaleReturnResponse ret = returnKilos(sale, "100");

        assertThat(ret.debtReduced()).isEqualByComparingTo("2000000.00");
        assertThat(ret.cashRefund()).isEqualByComparingTo("0.00");
        assertThat(ret.interestStillOwed()).isEqualByComparingTo("0.00");
        assertThat(debt(debtId).getInterestAccrued()).isEqualByComparingTo("40000.00");
        assertThat(debt(debtId).getStatus()).isEqualTo(DebtStatus.SETTLED);
    }

    @Test
    @DisplayName("a walk-in sale's return is all cash and writes no ledger entry")
    void walkInReturnIsAllCash() {
        List<Long> f = fertilizer(3);
        SaleTransactionResponse sale = saleService.create(sale(line(f.get(0), f.get(2), "10")));
        long entriesBefore = ledgerRepository.count();

        SaleReturnResponse ret = returnKilos(sale, "10");

        assertThat(ret.debtReduced()).isEqualByComparingTo("0.00");
        assertThat(ret.cashRefund()).isEqualByComparingTo(ret.refundAmount());
        assertThat(ret.interestStillOwed()).isEqualByComparingTo("0.00");
        assertThat(ledgerRepository.count()).isEqualTo(entriesBefore);
    }

    @Test
    @DisplayName("the stored effect is read back on findById, not recomputed")
    void effectIsReadBackFromTheLedger() {
        Long customerId = customer(0, "2.00");
        List<Long> f = fertilizer(3);
        SaleTransactionResponse sale = creditSale(f, "100", customerId, "0");
        SaleReturnResponse created = returnKilos(sale, "25");

        SaleReturnResponse reloaded = returnService.findById(created.id());

        assertThat(reloaded.debtReduced()).isEqualByComparingTo("500000.00");
        assertThat(reloaded.cashRefund()).isEqualByComparingTo("0.00");
        assertThat(reloaded.interestStillOwed()).isEqualByComparingTo("0.00");
    }
}
