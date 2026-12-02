package com.agrostore.notification.service;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.customers.repository.CustomerRepository;
import com.agrostore.debt.domain.Money;
import com.agrostore.debt.repository.CustomerDebtRepository;
import com.agrostore.notification.persistence.DebtAlertRule;
import com.agrostore.notification.persistence.DebtAlertState;
import com.agrostore.notification.repository.DebtAlertRuleRepository;
import com.agrostore.notification.repository.DebtAlertStateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * NOTIF-01/02: decides which enabled rules a customer has just crossed.
 *
 * <p>Latch semantics, and the reason for the {@code debt_alert_states} table: a rule fires on
 * the transition under → over, not on every write while the customer stays over. Falling back
 * under the threshold clears the latch and re-arms the rule.
 *
 * <p>Reads the {@code customers} balance caches rather than re-projecting the ledger under a
 * lock. D5 reserves the locked projection for writes that must be exact; this is a
 * notification, it runs after the sale has committed, and the caches are what every read
 * screen already shows — a lock here would serialise the alert behind the next sale.
 */
@Service
public class DebtAlertEvaluator {

    private static final Logger log = LoggerFactory.getLogger(DebtAlertEvaluator.class);

    private final DebtAlertRuleRepository ruleRepository;
    private final DebtAlertStateRepository stateRepository;
    private final CustomerRepository customerRepository;
    private final CustomerDebtRepository debtRepository;
    private final Clock clock;

    public DebtAlertEvaluator(DebtAlertRuleRepository ruleRepository,
                              DebtAlertStateRepository stateRepository,
                              CustomerRepository customerRepository,
                              CustomerDebtRepository debtRepository,
                              Clock clock) {
        this.ruleRepository = ruleRepository;
        this.stateRepository = stateRepository;
        this.customerRepository = customerRepository;
        this.debtRepository = debtRepository;
        this.clock = clock;
    }

    /**
     * Evaluates every enabled rule against one customer.
     *
     * @return the rules crossed by this change — empty when nothing crossed, which is the
     *         overwhelmingly common case
     */
    // REQUIRES_NEW, not REQUIRED: the usual caller is an AFTER_COMMIT listener, where the
    // original transaction is already completing — joining it would write the latch rows
    // into a transaction that never commits again, and every alert would re-fire forever.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<FiredAlert> evaluate(Long customerId) {
        if (customerId == null) {
            return List.of();
        }
        List<DebtAlertRule> rules = ruleRepository.findByEnabledTrueOrderByIdAsc();
        if (rules.isEmpty()) {
            return List.of();
        }
        Customer customer = customerRepository.findById(customerId).orElse(null);
        if (customer == null) {
            return List.of();
        }

        BigDecimal balance = balanceOf(customer);
        LocalDateTime now = LocalDateTime.now(clock);
        List<FiredAlert> fired = new ArrayList<>();
        LocalDate oldestDueDate = null;

        for (DebtAlertRule rule : rules) {
            BigDecimal threshold = rule.thresholdFor(customer.getCreditLimit());
            if (threshold == null || !Money.isPositive(threshold)) {
                continue; // rule does not apply to this customer (no credit limit configured)
            }
            Optional<DebtAlertState> latch =
                    stateRepository.findByRuleIdAndCustomerId(rule.getId(), customer.getId());
            boolean over = balance.compareTo(threshold) >= 0;

            if (over && latch.isEmpty()) {
                stateRepository.save(
                        new DebtAlertState(rule, customer, balance, threshold, now));
                if (oldestDueDate == null) {
                    // Looked up lazily: a crossing is rare, and the overwhelmingly common
                    // path through this loop finds nothing and must stay at zero extra queries.
                    oldestDueDate = debtRepository.findOldestOpenDueDate(customer.getId());
                }
                fired.add(new FiredAlert(rule, customer, balance, threshold, oldestDueDate));
                log.info("debt_alert_fired ruleId={} rule={} customerId={} balance={} threshold={}",
                        rule.getId(), rule.getName(), customer.getId(),
                        balance.toPlainString(), threshold.toPlainString());
            } else if (!over && latch.isPresent()) {
                stateRepository.delete(latch.get());
                log.info("debt_alert_rearmed ruleId={} customerId={} balance={} threshold={}",
                        rule.getId(), customer.getId(),
                        balance.toPlainString(), threshold.toPlainString());
            }
        }
        return fired;
    }

    /**
     * What the customer owes net of any store credit, floored at zero — the same figure the
     * debt list shows, so an alert never disagrees with the screen the shop then opens.
     */
    private static BigDecimal balanceOf(Customer customer) {
        BigDecimal balance = Money.of(customer.getDebtPrincipal()
                .add(customer.getDebtInterest())
                .subtract(customer.getDebtPrepaid()));
        return Money.isNegative(balance) ? Money.ZERO : balance;
    }

    /**
     * One crossing, ready to be rendered into a message.
     *
     * @param oldestDueDate the due date of the customer's oldest unpaid debt, or null. Carried
     *                      here rather than looked up by the renderer so the messages stay pure
     *                      text with no repository of their own.
     */
    public record FiredAlert(DebtAlertRule rule, Customer customer, BigDecimal balance,
                             BigDecimal threshold, LocalDate oldestDueDate) {
    }
}
