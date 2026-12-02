package com.agrostore.debt.service;

import com.agrostore.debt.exception.DebtLedgerInvariantException;
import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.debt.service.IInterestAccrualService.CustomerAccrual;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * DEBT-06 / D13: the scheduler's two jobs are picking the right day on the injected
 * {@link Clock} and surviving a customer that fails. The accrual itself is covered by
 * {@code InterestAccrualIT} against a real database.
 */
@ExtendWith(MockitoExtension.class)
class DebtInterestSchedulerTest {

    @Mock private IInterestAccrualService accrualService;
    @Mock private CustomerDebtRepository debtRepository;

    private static CustomerAccrual nothing(Long customerId) {
        return new CustomerAccrual(customerId, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    @Test
    @DisplayName("the nightly run uses today in Asia/Ho_Chi_Minh, not the JVM zone")
    void nightlyRunUsesTheVietnamDay() {
        // 2026-03-30 17:30 UTC is already 2026-03-31 00:30 in Asia/Ho_Chi_Minh (UTC+7).
        Clock fixed = Clock.fixed(Instant.parse("2026-03-30T17:30:00Z"), ZoneOffset.UTC);
        when(debtRepository.findCustomerIdsNeedingAccrual(any())).thenReturn(List.of(7L));
        when(accrualService.accrueForCustomer(eq(7L), any())).thenReturn(nothing(7L));

        new DebtInterestScheduler(accrualService, debtRepository, new CurrentActor(), fixed).nightlyAccrual();

        LocalDate vietnamToday = LocalDate.of(2026, 3, 31);
        verify(debtRepository).findCustomerIdsNeedingAccrual(vietnamToday);
        verify(accrualService).accrueForCustomer(7L, vietnamToday);
    }

    @Test
    @DisplayName("D13: a customer that throws is logged and skipped; the rest still run")
    void oneFailureDoesNotStopTheRun() {
        LocalDate today = LocalDate.of(2026, 3, 31);
        Clock fixed = Clock.fixed(Instant.parse("2026-03-31T00:05:00Z"), ZoneOffset.UTC);
        when(debtRepository.findCustomerIdsNeedingAccrual(today)).thenReturn(List.of(1L, 2L, 3L));
        when(accrualService.accrueForCustomer(1L, today))
                .thenReturn(new CustomerAccrual(1L, 1, 1, new BigDecimal("20000.00"), BigDecimal.ZERO));
        when(accrualService.accrueForCustomer(2L, today))
                .thenThrow(new DebtLedgerInvariantException("seeded divergence"));
        when(accrualService.accrueForCustomer(3L, today))
                .thenReturn(new CustomerAccrual(3L, 1, 1, new BigDecimal("5000.00"), BigDecimal.ZERO));

        DebtInterestScheduler.RunSummary summary =
                new DebtInterestScheduler(accrualService, debtRepository, new CurrentActor(), fixed).runFor(today);

        assertThat(summary.customersConsidered()).isEqualTo(3);
        assertThat(summary.succeeded()).isEqualTo(2);
        assertThat(summary.failed()).isEqualTo(1);
        assertThat(summary.interestCharged()).isEqualByComparingTo("25000.00");
        verify(accrualService).accrueForCustomer(3L, today);
    }

    @Test
    @DisplayName("HIGH-S4: the job runs under its own actor, so the rows it writes are attributable")
    void theRunNamesItself() {
        LocalDate today = LocalDate.of(2026, 3, 31);
        Clock fixed = Clock.fixed(Instant.parse("2026-03-31T00:05:00Z"), ZoneOffset.UTC);
        CurrentActor actor = new CurrentActor();
        List<String> actorsSeen = new java.util.ArrayList<>();
        when(debtRepository.findCustomerIdsNeedingAccrual(today)).thenReturn(List.of(1L, 2L));
        when(accrualService.accrueForCustomer(any(), eq(today))).thenAnswer(invocation -> {
            actorsSeen.add(actor.name());
            return nothing(invocation.getArgument(0));
        });

        new DebtInterestScheduler(accrualService, debtRepository, actor, fixed).runFor(today);

        assertThat(actorsSeen).containsExactly(CurrentActor.ACCRUAL_JOB, CurrentActor.ACCRUAL_JOB);
        // And the override is gone once the run is over.
        assertThat(actor.name()).isEqualTo(CurrentActor.SYSTEM);
    }
}
