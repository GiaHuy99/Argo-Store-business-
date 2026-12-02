package com.agrostore.notification.persistence;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * NOTIF-01/02: {@code thresholdFor} is the whole decision — everything else is plumbing, so
 * the per-type and no-limit cases are pinned here rather than behind a database.
 */
class DebtAlertRuleTest {

    @Test
    @DisplayName("A CREDIT_LIMIT rule measures against the customer's own limit")
    void creditLimitRuleUsesTheCustomersLimit() {
        DebtAlertRule rule = new DebtAlertRule("Chạm hạn mức", DebtAlertRuleType.CREDIT_LIMIT,
                null, null, true);

        assertThat(rule.thresholdFor(new BigDecimal("10000000.00")))
                .isEqualByComparingTo("10000000.00");
    }

    @Test
    @DisplayName("threshold_percent warns early, before the ceiling")
    void percentScalesTheLimit() {
        DebtAlertRule rule = new DebtAlertRule("80%", DebtAlertRuleType.CREDIT_LIMIT,
                null, 80, true);

        assertThat(rule.thresholdFor(new BigDecimal("10000000.00")))
                .isEqualByComparingTo("8000000.00");
    }

    @Test
    @DisplayName("A customer with no credit limit is not a CREDIT_LIMIT rule's business")
    void noLimitMeansNoThreshold() {
        DebtAlertRule rule = new DebtAlertRule("Chạm hạn mức", DebtAlertRuleType.CREDIT_LIMIT,
                null, null, true);

        // Zero is how the sale path spells "no limit configured" (SaleDebtServiceImpl.exceeds).
        assertThat(rule.thresholdFor(BigDecimal.ZERO)).isNull();
        assertThat(rule.thresholdFor(null)).isNull();
    }

    @Test
    @DisplayName("An ABSOLUTE_AMOUNT rule ignores the customer's limit entirely")
    void absoluteRuleIsTheSameForEveryone() {
        DebtAlertRule rule = new DebtAlertRule("Nợ trên 20 triệu",
                DebtAlertRuleType.ABSOLUTE_AMOUNT, new BigDecimal("20000000"), null, true);

        assertThat(rule.thresholdFor(BigDecimal.ZERO)).isEqualByComparingTo("20000000.00");
        assertThat(rule.thresholdFor(new BigDecimal("5000000"))).isEqualByComparingTo("20000000.00");
    }

    @Test
    @DisplayName("Switching a rule's type clears the column that no longer applies")
    void switchingTypeDropsTheStaleColumn() {
        DebtAlertRule rule = new DebtAlertRule("Nợ trên 20 triệu",
                DebtAlertRuleType.ABSOLUTE_AMOUNT, new BigDecimal("20000000"), null, true);

        rule.update("Chạm hạn mức", DebtAlertRuleType.CREDIT_LIMIT, new BigDecimal("20000000"),
                90, true);

        // Keeping the old amount would leave two sources of truth, and chk_dar_amount would reject it.
        assertThat(rule.getThresholdAmount()).isNull();
        assertThat(rule.getThresholdPercent()).isEqualTo(90);
    }
}
