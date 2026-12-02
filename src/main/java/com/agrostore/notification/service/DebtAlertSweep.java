package com.agrostore.notification.service;

import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.notification.service.DebtAlertEvaluator.FiredAlert;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Re-checks every customer who owes something against the current rules, in one pass.
 *
 * <p>The event path only sees customers whose balance moved. That is the right trigger in
 * normal operation, but it leaves three cases uncovered: a threshold that was just lowered,
 * a rule that was just switched on, and balances loaded straight into the database (seed or
 * import) without a sale to announce them. This is the sweep for all three.
 *
 * <p>It lives apart from {@link DebtAlertEvaluator} because {@code evaluate} is
 * {@code REQUIRES_NEW}: calling it from a method on the same bean would bypass the proxy and
 * silently run without its own transaction.
 */
@Component
public class DebtAlertSweep {

    private static final Logger log = LoggerFactory.getLogger(DebtAlertSweep.class);

    private final DebtAlertEvaluator evaluator;
    private final CustomerDebtRepository debtRepository;
    private final TelegramNotifier notifier;

    public DebtAlertSweep(DebtAlertEvaluator evaluator,
                          CustomerDebtRepository debtRepository,
                          TelegramNotifier notifier) {
        this.evaluator = evaluator;
        this.debtRepository = debtRepository;
        this.notifier = notifier;
    }

    public SweepSummary run() {
        // Everyone carrying a non-zero cached balance; a customer at zero can cross nothing.
        List<Long> customerIds = debtRepository.findCustomerIdsWithCachedDebt();
        List<FiredAlert> fired = new ArrayList<>();
        int failed = 0;

        for (Long customerId : customerIds) {
            try {
                fired.addAll(evaluator.evaluate(customerId));
            } catch (RuntimeException e) {
                // One bad customer must not abort the sweep, same as the accrual run (D13).
                failed++;
                log.warn("debt_alert_sweep_customer_failed customerId={} type={}",
                        customerId, e.getClass().getSimpleName());
            }
        }

        boolean sent = !fired.isEmpty() && notifier.send(DebtAlertMessages.sweep(fired));
        log.info("debt_alert_sweep customers={} fired={} failed={} sent={}",
                customerIds.size(), fired.size(), failed, sent);
        return new SweepSummary(customerIds.size(), fired.size(), failed, sent);
    }

    public record SweepSummary(int customersChecked, int alertsFired, int failed, boolean sent) {
    }
}
