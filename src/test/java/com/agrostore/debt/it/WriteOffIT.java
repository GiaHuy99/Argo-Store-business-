package com.agrostore.debt.it;

import com.agrostore.debt.api.dto.DebtWriteOffResponse;
import com.agrostore.debt.api.dto.WriteOffRequest;
import com.agrostore.debt.exception.DebtNotFoundException;
import com.agrostore.debt.exception.DebtReasonRequiredException;
import com.agrostore.debt.exception.WriteOffExceedsRemainderException;
import com.agrostore.debt.persistence.CustomerDebt;
import com.agrostore.debt.persistence.DebtEntryType;
import com.agrostore.debt.persistence.DebtLedgerEntry;
import com.agrostore.debt.persistence.DebtStatus;
import com.agrostore.debt.persistence.WriteOffTarget;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * DEBT-12, STEP 7 (contracts §H row "Write-off"): the only deliberate path that removes money
 * owed without money arriving, and the only path that ever removes interest (D18). The target
 * is recorded by which delta the entry moves, so FIN-03 reports forgiven interest and
 * forgiven principal separately.
 */
class WriteOffIT extends DebtIntegrationTestBase {

    private static final LocalDate DUE = LocalDate.now().minusDays(30);

    private Long debtWithInterest(Long customerId, String principal, String interest) {
        Long debtId = openingBalance(customerId, principal, DUE.minusDays(1), DUE);
        accrue(customerId, debtId, interest, LocalDate.now().minusDays(1));
        return debtId;
    }

    private DebtWriteOffResponse writeOff(Long customerId, Long debtId, WriteOffTarget target,
                                          String amount, String reason) {
        return writeOffService.writeOff(customerId,
                new WriteOffRequest(debtId, target, bd(amount), reason), key()).body();
    }

    @Test
    @DisplayName("forgiving interest leaves the principal untouched and records the target")
    void forgiveInterestOnly() {
        Long customerId = customer(0, "2.00");
        Long debtId = debtWithInterest(customerId, "1000000.00", "50000.00");

        DebtWriteOffResponse response = writeOff(customerId, debtId, WriteOffTarget.INTEREST,
                "50000.00", "Bão mất mùa, miễn lãi");

        assertThat(response.target()).isEqualTo(WriteOffTarget.INTEREST);
        assertThat(response.amount()).isEqualByComparingTo("50000.00");
        assertThat(response.reason()).isEqualTo("Bão mất mùa, miễn lãi");
        CustomerDebt debt = debt(debtId);
        assertThat(debt.getInterestRemaining()).isEqualByComparingTo("0.00");
        assertThat(debt.getInterestAccrued()).isEqualByComparingTo("50000.00");
        assertThat(debt.getPrincipalRemaining()).isEqualByComparingTo("1000000.00");
        assertThat(debt.getStatus()).isEqualTo(DebtStatus.OPEN);
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("1000000.00");

        DebtLedgerEntry entry = writeOffEntries(debtId).getFirst();
        assertThat(entry.getInterestDelta()).isEqualByComparingTo("-50000.00");
        assertThat(entry.getPrincipalDelta()).isEqualByComparingTo("0.00");
        assertThat(DebtWriteOffResponse.targetOf(entry)).isEqualTo(WriteOffTarget.INTEREST);
    }

    @Test
    @DisplayName("forgiving principal leaves the interest untouched")
    void forgivePrincipalOnly() {
        Long customerId = customer(0, "2.00");
        Long debtId = debtWithInterest(customerId, "1000000.00", "50000.00");

        DebtWriteOffResponse response = writeOff(customerId, debtId, WriteOffTarget.PRINCIPAL,
                "400000.00", "Thương lượng xoá một phần gốc");

        assertThat(response.target()).isEqualTo(WriteOffTarget.PRINCIPAL);
        CustomerDebt debt = debt(debtId);
        assertThat(debt.getPrincipalRemaining()).isEqualByComparingTo("600000.00");
        assertThat(debt.getInterestRemaining()).isEqualByComparingTo("50000.00");
        assertThat(debt.getStatus()).isEqualTo(DebtStatus.OPEN);
        DebtLedgerEntry entry = writeOffEntries(debtId).getFirst();
        assertThat(entry.getPrincipalDelta()).isEqualByComparingTo("-400000.00");
        assertThat(entry.getInterestDelta()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("FIN-03: forgiven interest and forgiven principal are reported separately")
    void finThreeReportsBothTargetsSeparately() {
        Long customerId = customer(0, "2.00");
        Long debtId = debtWithInterest(customerId, "1000000.00", "50000.00");
        writeOff(customerId, debtId, WriteOffTarget.INTEREST, "20000.00", "miễn một phần lãi");
        writeOff(customerId, debtId, WriteOffTarget.PRINCIPAL, "300000.00", "xoá một phần gốc");

        BigDecimal forgivenInterest = BigDecimal.ZERO;
        BigDecimal forgivenPrincipal = BigDecimal.ZERO;
        for (DebtLedgerEntry entry : writeOffEntries(debtId)) {
            forgivenInterest = forgivenInterest.add(entry.getInterestDelta().negate());
            forgivenPrincipal = forgivenPrincipal.add(entry.getPrincipalDelta().negate());
        }

        assertThat(forgivenInterest).isEqualByComparingTo("20000.00");
        assertThat(forgivenPrincipal).isEqualByComparingTo("300000.00");
        assertThat(writeOffEntries(debtId)).hasSize(2);
    }

    @Test
    @DisplayName("a write-off without a reason is rejected (400)")
    void reasonIsMandatory() {
        Long customerId = customer(0, "2.00");
        Long debtId = debtWithInterest(customerId, "1000000.00", "50000.00");

        assertThatThrownBy(() -> writeOff(customerId, debtId, WriteOffTarget.INTEREST,
                "10000.00", "   "))
                .isInstanceOf(DebtReasonRequiredException.class)
                .hasFieldOrPropertyWithValue("code", "REASON_REQUIRED");
        assertThat(writeOffEntries(debtId)).isEmpty();
    }

    @Test
    @DisplayName("writing off more than the remainder is rejected (400) and nothing moves")
    void cannotForgiveMoreThanIsOwed() {
        Long customerId = customer(0, "2.00");
        Long debtId = debtWithInterest(customerId, "1000000.00", "50000.00");

        assertThatThrownBy(() -> writeOff(customerId, debtId, WriteOffTarget.INTEREST,
                "50000.01", "quá tay"))
                .isInstanceOf(WriteOffExceedsRemainderException.class)
                .hasFieldOrPropertyWithValue("code", "WRITE_OFF_EXCEEDS_REMAINDER");
        assertThatThrownBy(() -> writeOff(customerId, debtId, WriteOffTarget.PRINCIPAL,
                "1000000.01", "quá tay"))
                .isInstanceOf(WriteOffExceedsRemainderException.class);

        assertThat(debt(debtId).getInterestRemaining()).isEqualByComparingTo("50000.00");
        assertThat(debt(debtId).getPrincipalRemaining()).isEqualByComparingTo("1000000.00");
        assertThat(writeOffEntries(debtId)).isEmpty();
    }

    @Test
    @DisplayName("a debt of another customer is not found (404)")
    void debtMustBelongToTheCustomer() {
        Long owner = customer(0, "2.00");
        Long other = customer(0, "2.00");
        Long debtId = debtWithInterest(owner, "1000000.00", "50000.00");

        assertThatThrownBy(() -> writeOff(other, debtId, WriteOffTarget.INTEREST, "1000.00", "sai khách"))
                .isInstanceOf(DebtNotFoundException.class);
    }

    @Test
    @DisplayName("forgiving both remainders settles the debt; a replayed key writes nothing twice")
    void forgivingEverythingSettlesAndReplaysSafely() {
        Long customerId = customer(0, "2.00");
        Long debtId = debtWithInterest(customerId, "1000000.00", "50000.00");
        String idempotencyKey = key();
        WriteOffRequest request = new WriteOffRequest(debtId, WriteOffTarget.INTEREST,
                bd("50000.00"), "miễn toàn bộ lãi");

        DebtWriteOffResponse first = writeOffService.writeOff(customerId, request, idempotencyKey).body();
        var replay = writeOffService.writeOff(customerId, request, idempotencyKey);

        assertThat(replay.replayed()).isTrue();
        assertThat(replay.body().ledgerEntryId()).isEqualTo(first.ledgerEntryId());
        assertThat(writeOffEntries(debtId)).hasSize(1);

        writeOff(customerId, debtId, WriteOffTarget.PRINCIPAL, "1000000.00", "xoá nốt gốc");
        assertThat(debt(debtId).getStatus()).isEqualTo(DebtStatus.SETTLED);
        assertThat(cachedPrincipal(customerId)).isEqualByComparingTo("0.00");
        assertThat(cachedInterest(customerId)).isEqualByComparingTo("0.00");
    }

    private List<DebtLedgerEntry> writeOffEntries(Long debtId) {
        return ledgerRepository.findByDebtIdAndEntryTypeOrderByIdAsc(debtId,
                DebtEntryType.WRITE_OFF);
    }
}
