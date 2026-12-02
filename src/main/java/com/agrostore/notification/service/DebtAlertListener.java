package com.agrostore.notification.service;

import com.agrostore.debt.event.DebtBalanceChangedEvent;
import com.agrostore.notification.config.TelegramProperties;
import com.agrostore.notification.persistence.DebtAlertRuleType;
import com.agrostore.notification.service.DebtAlertEvaluator.FiredAlert;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Turns a committed balance change into Telegram messages.
 *
 * <p>{@code AFTER_COMMIT} is the whole point: the shop must never lose a sale because
 * Telegram was slow, and a customer must never be warned about a debt that then rolled back.
 * {@code fallbackExecution = true} keeps the same path working for callers that publish
 * outside any transaction.
 *
 * <p>The two kinds of rule are sent as two messages, not one. They answer different
 * questions — "this customer is past the credit you granted them" against "anyone owing this
 * much is worth a look" — and a shop-wide amount shown under a credit-limit headline reads as
 * a fact about that customer's limit, which it is not.
 */
@Component
public class DebtAlertListener {

    private static final Logger log = LoggerFactory.getLogger(DebtAlertListener.class);

    private final DebtAlertEvaluator evaluator;
    private final TelegramNotifier notifier;
    private final TelegramProperties properties;
    private final Clock clock;

    public DebtAlertListener(DebtAlertEvaluator evaluator, TelegramNotifier notifier,
                             TelegramProperties properties, Clock clock) {
        this.evaluator = evaluator;
        this.notifier = notifier;
        this.properties = properties;
        this.clock = clock;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onBalanceChanged(DebtBalanceChangedEvent event) {
        try {
            List<FiredAlert> fired = evaluator.evaluate(event.customerId());
            if (fired.isEmpty()) {
                return;
            }
            LocalDateTime now = LocalDateTime.now(clock);
            String url = properties.customerDebtUrl(event.customerId());

            send(fired, DebtAlertRuleType.CREDIT_LIMIT, now, url);
            send(fired, DebtAlertRuleType.ABSOLUTE_AMOUNT, now, url);
        } catch (RuntimeException e) {
            // Last line of defence. The sale is committed and the customer has their goods;
            // a failure to notify is an operational problem, not a business one.
            log.warn("debt_alert_evaluation_failed customerId={} reason={} type={}",
                    event.customerId(), event.reason(), e.getClass().getSimpleName(), e);
        }
    }

    private void send(List<FiredAlert> fired, DebtAlertRuleType type, LocalDateTime now,
                      String url) {
        List<FiredAlert> ofType = fired.stream()
                .filter(alert -> alert.rule().getRuleType() == type)
                .toList();
        if (ofType.isEmpty()) {
            return;
        }
        // Every alert in one evaluation belongs to one customer, so any of them carries the
        // due date the message needs.
        var dueDate = ofType.getFirst().oldestDueDate();
        String message = type == DebtAlertRuleType.CREDIT_LIMIT
                ? DebtAlertMessages.creditLimit(ofType, dueDate, now, url)
                : DebtAlertMessages.watchAmount(ofType, dueDate, now, url);
        notifier.send(message);
    }
}
