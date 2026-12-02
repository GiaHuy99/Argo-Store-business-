package com.agrostore.debt.it;

import com.agrostore.debt.api.dto.CreateInterestWaiverRequest;
import com.agrostore.debt.api.dto.InterestWaiverResponse;
import com.agrostore.debt.api.dto.RevokeWaiverRequest;
import com.agrostore.debt.exception.DebtReasonRequiredException;
import com.agrostore.debt.exception.InvalidWaiverException;
import com.agrostore.debt.exception.WaiverAlreadyRevokedException;
import com.agrostore.debt.exception.WaiverConfirmationRequiredException;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.InterestWaiver;
import com.agrostore.debt.persistence.WaiverScope;
import com.agrostore.debt.service.IInterestAccrualService.CustomerAccrual;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * DEBT-13, STEP 7 (contracts §H row "Interest waiver", D19). A waiver is a date-range row:
 * the job skips the days it has not reached yet, a backdated window is neutralised by a
 * {@code WRITE_OFF} instead of an edit, and revoking is forward-only.
 */
class InterestWaiverIT extends DebtIntegrationTestBase {

    private static final LocalDate FEB_28 = LocalDate.of(2026, 2, 28);
    private static final LocalDate MAR_01 = LocalDate.of(2026, 3, 1);
    private static final LocalDate MAR_31 = LocalDate.of(2026, 3, 31);

    private Long marchDebt(Long customerId) {
        return openingBalance(customerId, "1000000.00", FEB_28.minusDays(5), FEB_28);
    }

    private InterestWaiverResponse waive(WaiverScope scope, Long customerId, Long debtId,
                                         LocalDate from, LocalDate to, String reason,
                                         Boolean confirmAll) {
        return waiverService.create(new CreateInterestWaiverRequest(scope, customerId, debtId,
                from, to, reason, null, confirmAll), key()).body();
    }

    /**
     * HIGH-S3 / MEDIUM-1: writing off interest that was already charged is now opt-in, so a
     * test that wants it has to ask for it — exactly like a client.
     */
    private InterestWaiverResponse waiveWritingOff(WaiverScope scope, Long customerId, Long debtId,
                                                   LocalDate from, LocalDate to, String reason) {
        return waiverService.create(new CreateInterestWaiverRequest(scope, customerId, debtId,
                from, to, reason, Boolean.TRUE, null), key()).body();
    }

    private InterestWaiver stored(Long waiverId) {
        return waiverRepository.findById(waiverId).orElseThrow();
    }

    @Test
    @DisplayName("a whole waived month accrues nothing, the watermark still advances (D8), interest_forgone holds it")
    void wholeMonthWaived() {
        Long customerId = customer(0, "2.00");
        Long debtId = marchDebt(customerId);
        InterestWaiverResponse waiver = waive(WaiverScope.DEBT, customerId, debtId, MAR_01, MAR_31,
                "Mất mùa cả tháng 3", null);
        assertThat(waiver.interestWrittenOff()).isEqualByComparingTo("0.00");

        CustomerAccrual run = accrualService.accrueForCustomer(customerId, MAR_31);

        assertThat(run.entriesWritten()).isZero();
        assertThat(run.interestCharged()).isEqualByComparingTo("0.00");
        assertThat(run.interestWaived()).isEqualByComparingTo("20000.00");
        assertThat(accrualEntries(debtId)).isEmpty();
        assertThat(debt(debtId).getLastAccrualDate()).isEqualTo(MAR_31);
        assertThat(debt(debtId).getInterestRemaining()).isEqualByComparingTo("0.00");
        assertThat(stored(waiver.id()).getInterestForgone()).isEqualByComparingTo("20000.00");
    }

    @Test
    @DisplayName("a partial window skips only its own days and interest_forgone accumulates")
    void partialWindowSkipsOnlyItsDays() {
        Long customerId = customer(0, "2.00");
        Long debtId = marchDebt(customerId);
        InterestWaiverResponse waiver = waive(WaiverScope.DEBT, customerId, debtId, MAR_01,
                LocalDate.of(2026, 3, 10), "Miễn 10 ngày đầu tháng", null);

        CustomerAccrual run = accrualService.accrueForCustomer(customerId, MAR_31);

        // 21 charged days of a 31-day month at 2 % of 1 000 000 = 13 548.39; the 10 waived
        // days are worth 6 451.61 and together they are exactly the monthly 20 000.
        assertThat(run.interestCharged()).isEqualByComparingTo("13548.39");
        assertThat(run.interestWaived()).isEqualByComparingTo("6451.61");
        assertThat(accrualEntries(debtId)).hasSize(1);
        assertThat(accrualEntries(debtId).getFirst().getDaysAccrued()).isEqualTo(21);
        assertThat(stored(waiver.id()).getInterestForgone()).isEqualByComparingTo("6451.61");

        // A second waived stretch adds to the same row's interest_forgone.
        waiverService.create(new CreateInterestWaiverRequest(WaiverScope.DEBT, customerId, debtId,
                LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 30), "Tháng 4", null, null), key());
        accrualService.accrueForCustomer(customerId, LocalDate.of(2026, 4, 30));
        assertThat(stored(waiver.id()).getInterestForgone()).isEqualByComparingTo("6451.61");
    }

    @Test
    @DisplayName("D19: two overlapping waivers skip a day once, and neither claims the same money twice")
    void overlappingWaiversSkipADayOnce() {
        Long customerId = customer(0, "2.00");
        Long debtId = marchDebt(customerId);
        InterestWaiverResponse first = waive(WaiverScope.DEBT, customerId, debtId, MAR_01,
                LocalDate.of(2026, 3, 10), "Đợt 1", null);
        InterestWaiverResponse second = waive(WaiverScope.DEBT, customerId, debtId,
                LocalDate.of(2026, 3, 5), LocalDate.of(2026, 3, 15), "Đợt 2", null);

        CustomerAccrual run = accrualService.accrueForCustomer(customerId, MAR_31);

        // The union is 15 days (1-15), not 21: charged 16 days = 20 000 x 16 / 31.
        assertThat(accrualEntries(debtId).getFirst().getDaysAccrued()).isEqualTo(16);
        assertThat(run.interestCharged()).isEqualByComparingTo("10322.58");
        assertThat(run.interestWaived()).isEqualByComparingTo("9677.42");
        BigDecimal forgoneFirst = stored(first.id()).getInterestForgone();
        BigDecimal forgoneSecond = stored(second.id()).getInterestForgone();
        assertThat(forgoneFirst.add(forgoneSecond)).isEqualByComparingTo("9677.42");
        assertThat(forgoneFirst).isPositive();
        assertThat(forgoneSecond).isPositive();
    }

    @Test
    @DisplayName("CUSTOMER scope covers every debt of that customer")
    void customerScopeCoversEveryDebt() {
        Long customerId = customer(0, "2.00");
        Long first = marchDebt(customerId);
        Long second = marchDebt(customerId);
        waive(WaiverScope.CUSTOMER, customerId, null, MAR_01, MAR_31, "Miễn cả khách", null);

        CustomerAccrual run = accrualService.accrueForCustomer(customerId, MAR_31);

        assertThat(run.debtsProcessed()).isEqualTo(2);
        assertThat(run.entriesWritten()).isZero();
        assertThat(run.interestWaived()).isEqualByComparingTo("40000.00");
        assertThat(accrualEntries(first)).isEmpty();
        assertThat(accrualEntries(second)).isEmpty();
        assertThat(debt(first).getLastAccrualDate()).isEqualTo(MAR_31);
        assertThat(debt(second).getLastAccrualDate()).isEqualTo(MAR_31);
    }

    @Test
    @DisplayName("scope=ALL without confirmAll is rejected (400) and writes no row")
    void allScopeNeedsConfirmation() {
        long before = waiverRepository.count();

        assertThatThrownBy(() -> waive(WaiverScope.ALL, null, null, MAR_01, MAR_31,
                "Miễn cả làng", null))
                .isInstanceOf(WaiverConfirmationRequiredException.class)
                .hasFieldOrPropertyWithValue("code", "WAIVER_CONFIRMATION_REQUIRED");

        assertThat(waiverRepository.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("a waiver without a reason is rejected (400)")
    void reasonIsMandatory() {
        Long customerId = customer(0, "2.00");
        Long debtId = marchDebt(customerId);

        assertThatThrownBy(() -> waive(WaiverScope.DEBT, customerId, debtId, MAR_01, MAR_31,
                "  ", null))
                .isInstanceOf(DebtReasonRequiredException.class)
                .hasFieldOrPropertyWithValue("code", "REASON_REQUIRED");
    }

    @Test
    @DisplayName("D19: a backdated window writes a WRITE_OFF and leaves the INTEREST_ACCRUED entries as they were")
    void backdatedWindowWritesAWriteOff() {
        Long customerId = customer(0, "2.00");
        Long debtId = marchDebt(customerId);
        accrualService.accrueForCustomer(customerId, MAR_31);
        DebtLedgerEntry accrued = accrualEntries(debtId).getFirst();
        Long accruedId = accrued.getId();

        InterestWaiverResponse waiver = waiveWritingOff(WaiverScope.DEBT, customerId, debtId,
                MAR_01, MAR_31, "Quyết định miễn lãi tháng 3 sau khi đã tính");

        assertThat(waiver.interestWrittenOff()).isEqualByComparingTo("20000.00");
        assertThat(waiver.writeOffEntryId()).isNotNull();

        // The accrual entry is untouched: same amount, same day count, same id (D4).
        DebtLedgerEntry reloaded = ledgerRepository.findById(accruedId).orElseThrow();
        assertThat(reloaded.getInterestDelta()).isEqualByComparingTo("20000.00");
        assertThat(reloaded.getDaysAccrued()).isEqualTo(31);
        assertThat(accrualEntries(debtId)).hasSize(1);

        // The correction is a new WRITE_OFF entry with the waiver's reason.
        List<DebtLedgerEntry> writeOffs = ledgerRepository.findByDebtIdAndEntryTypeOrderByIdAsc(
                debtId, DebtEntryType.WRITE_OFF);
        assertThat(writeOffs).hasSize(1);
        assertThat(writeOffs.getFirst().getInterestDelta()).isEqualByComparingTo("-20000.00");
        assertThat(writeOffs.getFirst().getPrincipalDelta()).isEqualByComparingTo("0.00");
        assertThat(writeOffs.getFirst().getNote()).contains("miễn lãi tháng 3");
        assertThat(writeOffs.getFirst().getId()).isEqualTo(waiver.writeOffEntryId());

        assertThat(debt(debtId).getInterestRemaining()).isEqualByComparingTo("0.00");
        assertThat(debt(debtId).getInterestAccrued()).isEqualByComparingTo("20000.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("a backdated window never forgives the same interest twice")
    void backdatedWindowDoesNotDoubleForgive() {
        Long customerId = customer(0, "2.00");
        Long debtId = marchDebt(customerId);
        accrualService.accrueForCustomer(customerId, MAR_31);
        waiveWritingOff(WaiverScope.DEBT, customerId, debtId, MAR_01, MAR_31, "Lần 1");

        InterestWaiverResponse again = waiveWritingOff(WaiverScope.DEBT, customerId, debtId,
                MAR_01, MAR_31, "Lần 2 — cùng khoảng ngày");

        assertThat(again.interestWrittenOff()).isEqualByComparingTo("0.00");
        assertThat(ledgerRepository.findByDebtIdAndEntryTypeOrderByIdAsc(debtId,
                DebtEntryType.WRITE_OFF)).hasSize(1);
        assertThat(debt(debtId).getInterestRemaining()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("revoking is forward-only: earlier days stay waived, later days accrue again")
    void revokeIsForwardOnly() {
        LocalDate today = LocalDate.now();
        Long customerId = customer(0, "2.00");
        // Due 10 days ago, so a 15-day run ending in 5 days' time charges 15 days in total.
        Long debtId = openingBalance(customerId, "1000000.00", today.minusDays(11), today.minusDays(10));
        InterestWaiverResponse waiver = waive(WaiverScope.DEBT, customerId, debtId,
                today.minusDays(5), today.plusDays(10), "Miễn tạm thời", null);

        InterestWaiverResponse revoked = waiverService.revoke(waiver.id(),
                new RevokeWaiverRequest("Khách đã bán được hàng"));

        assertThat(revoked.revokedOn()).isEqualTo(today);
        assertThat(revoked.effectiveToDate()).isEqualTo(today.minusDays(1));

        accrualService.accrueForCustomer(customerId, today.plusDays(5));

        // 15 days in the range, 5 of them (today-4 … today) waived before the revocation…
        // the revocation makes today and later chargeable again, so 5 days stay waived.
        assertThat(accrualEntries(debtId)).hasSize(1);
        assertThat(accrualEntries(debtId).getFirst().getDaysAccrued()).isEqualTo(10);
        assertThat(stored(waiver.id()).getInterestForgone()).isPositive();

        assertThatThrownBy(() -> waiverService.revoke(waiver.id(),
                new RevokeWaiverRequest("lần nữa")))
                .isInstanceOf(WaiverAlreadyRevokedException.class);
    }

    @Test
    @DisplayName("revoking without a reason is rejected (400)")
    void revokeNeedsAReason() {
        Long customerId = customer(0, "2.00");
        Long debtId = marchDebt(customerId);
        InterestWaiverResponse waiver = waive(WaiverScope.DEBT, customerId, debtId, MAR_01, MAR_31,
                "Miễn", null);

        assertThatThrownBy(() -> waiverService.revoke(waiver.id(), new RevokeWaiverRequest(" ")))
                .isInstanceOf(DebtReasonRequiredException.class);
        assertThat(stored(waiver.id()).getRevokedOn()).isNull();
    }

    // ── HIGH-S3 / MEDIUM-1: the destructive flag and the window bounds ─────────

    @Test
    @DisplayName("HIGH-S3: an omitted writeOffAlreadyAccrued leaves the interest already charged on the books")
    void omittedWriteOffFlagDestroysNothing() {
        Long customerId = customer(0, "2.00");
        Long debtId = marchDebt(customerId);
        accrualService.accrueForCustomer(customerId, MAR_31);
        assertThat(debt(debtId).getInterestRemaining()).isEqualByComparingTo("20000.00");

        // The field is simply absent, exactly as a client that does not ask for it sends it.
        InterestWaiverResponse waiver = waive(WaiverScope.DEBT, customerId, debtId, MAR_01,
                MAR_31, "Miễn lãi tháng 3, nhưng lãi đã ghi sổ vẫn thu", null);

        assertThat(waiver.interestWrittenOff()).isEqualByComparingTo("0.00");
        assertThat(waiver.writeOffEntryId()).isNull();
        assertThat(ledgerRepository.findByDebtIdAndEntryTypeOrderByIdAsc(debtId,
                DebtEntryType.WRITE_OFF)).isEmpty();
        assertThat(debt(debtId).getInterestRemaining()).isEqualByComparingTo("20000.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("20000.00");
    }

    @Test
    @DisplayName("HIGH-S3: the waiver window is bounded — 1900-01-01 … 9999-12-31 is refused")
    void theWindowIsBounded() {
        Long customerId = customer(0, "2.00");
        LocalDate today = LocalDate.now();

        assertThatThrownBy(() -> waive(WaiverScope.CUSTOMER, customerId, null,
                LocalDate.of(1900, 1, 1), LocalDate.of(9999, 12, 31), "Miễn hết", null))
                .isInstanceOf(InvalidWaiverException.class)
                .hasFieldOrPropertyWithValue("code", "INVALID_WAIVER");

        assertThatThrownBy(() -> waive(WaiverScope.CUSTOMER, customerId, null,
                today.minusDays(1), today.plusYears(3), "Miễn mãi mãi", null))
                .isInstanceOf(InvalidWaiverException.class);

        // The same waiver inside the bounds is accepted.
        assertThat(waive(WaiverScope.CUSTOMER, customerId, null, today.minusYears(1),
                today.plusMonths(6), "Miễn lãi một năm qua và nửa năm tới", null).id())
                .isNotNull();
    }

    @Test
    @DisplayName("HIGH-S4: the waiver records who granted it and who revoked it")
    void theWaiverRecordsItsActor() {
        Long customerId = customer(0, "2.00");
        InterestWaiverResponse waiver = waive(WaiverScope.CUSTOMER, customerId, null, MAR_01,
                MAR_31, "Mất mùa", null);

        assertThat(stored(waiver.id()).getCreatedBy()).isNotBlank();
        assertThat(stored(waiver.id()).getRevokedBy()).isNull();

        waiverService.revoke(waiver.id(), new RevokeWaiverRequest("Khách đã bán được lúa"));
        assertThat(stored(waiver.id()).getRevokedBy()).isNotBlank();
    }
}
