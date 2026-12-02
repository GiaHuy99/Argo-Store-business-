package com.agrostore.debt.service;

import com.agrostore.debt.domain.Money;
import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.debt.service.IInterestAccrualService.CustomerAccrual;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/**
 * DEBT-06: the nightly interest run at 00:05 Asia/Ho_Chi_Minh (D13).
 *
 * <p>The loop lives here, not in the service, on purpose: every customer is accrued through
 * the Spring proxy, so each one gets <b>its own transaction</b> (D13). A customer that fails
 * is logged and skipped — its own transaction rolls back and the rest of the run continues.
 * Time comes from the injected {@link Clock}, so a test can move the whole run.
 */
@Component
public class DebtInterestScheduler {

    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private static final Logger log = LoggerFactory.getLogger(DebtInterestScheduler.class);

    private final IInterestAccrualService accrualService;
    private final CustomerDebtRepository debtRepository;
    private final CurrentActor currentActor;
    private final Clock clock;

    public DebtInterestScheduler(IInterestAccrualService accrualService,
                                 CustomerDebtRepository debtRepository,
                                 CurrentActor currentActor,
                                 Clock clock) {
        this.accrualService = accrualService;
        this.debtRepository = debtRepository;
        this.currentActor = currentActor;
        this.clock = clock;
    }

    @Scheduled(cron = "0 5 0 * * ?", zone = "Asia/Ho_Chi_Minh")
    public void nightlyAccrual() {
        runFor(LocalDate.now(clock.withZone(ZONE)));
    }

    /** Accrues every customer who needs it, one transaction each. Exposed for tests and ops. */
    public RunSummary runFor(LocalDate today) {
        // HIGH-S4: the job has no request context, so it names itself on every row it writes
        // rather than being recorded as "system" alongside genuine unattributed rows.
        return currentActor.callAs(CurrentActor.ACCRUAL_JOB, () -> accrueEveryCustomer(today));
    }

    private RunSummary accrueEveryCustomer(LocalDate today) {
        return accrue(today, debtRepository.findCustomerIdsNeedingAccrual(today));
    }

    /**
     * The same loop over an explicit set of customers. Ops uses it to re-run one farmer after
     * fixing their data, and {@code InterestAccrualIT} uses it to assert D13's failure
     * isolation without accruing every customer that happens to share the test container
     * (MEDIUM-10).
     */
    public RunSummary runFor(LocalDate today, List<Long> customerIds) {
        return currentActor.callAs(CurrentActor.ACCRUAL_JOB, () -> accrue(today, customerIds));
    }

    private RunSummary accrue(LocalDate today, List<Long> customerIds) {
        int succeeded = 0;
        int failed = 0;
        BigDecimal charged = Money.ZERO;
        for (Long customerId : customerIds) {
            try {
                CustomerAccrual accrual = accrualService.accrueForCustomer(customerId, today);
                charged = Money.of(charged.add(accrual.interestCharged()));
                succeeded++;
            } catch (RuntimeException e) {
                // D13: one customer's failure must not roll back or stop the rest. The detail
                // goes to the log, never to a client.
                failed++;
                log.error("interest_accrual_failed customerId={} today={}", customerId, today, e);
            }
        }
        log.info("interest_accrual_run today={} customers={} succeeded={} failed={} charged={}",
                today, customerIds.size(), succeeded, failed, charged.toPlainString());
        return new RunSummary(today, customerIds.size(), succeeded, failed, charged);
    }

    public record RunSummary(LocalDate today, int customersConsidered, int succeeded, int failed,
                             BigDecimal interestCharged) {
    }
}
