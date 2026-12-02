package com.agrostore.notification.service;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.notification.persistence.DebtAlertRule;
import com.agrostore.notification.persistence.DebtAlertRuleType;
import com.agrostore.notification.service.DebtAlertEvaluator.FiredAlert;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DebtAlertMessagesTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 19, 11, 40);

    private static Customer customer(String name, String phone, String creditLimit) {
        return new Customer(name, phone, null, new BigDecimal(creditLimit),
                BigDecimal.ZERO, 0, null, true);
    }

    private static DebtAlertRule limitRule(String name, Integer percent) {
        return new DebtAlertRule(name, DebtAlertRuleType.CREDIT_LIMIT, null, percent, true);
    }

    private static DebtAlertRule amountRule(String name, String amount) {
        return new DebtAlertRule(name, DebtAlertRuleType.ABSOLUTE_AMOUNT,
                new BigDecimal(amount), null, true);
    }

    @Test
    @DisplayName("Past the ceiling: the headline escalates and the real ratio is shown")
    void overTheCeilingShowsHowFarOver() {
        // The exact data from the alert that looked wrong in production: a 223.000đ limit
        // against a 6.002.000đ balance, reported as if the customer were merely "approaching".
        Customer customer = customer("test", "1", "223000");
        FiredAlert ninety = new FiredAlert(limitRule("Chạm hạn mức nợ", 90), customer,
                new BigDecimal("6002000"), new BigDecimal("200700"), LocalDate.of(2026, 11, 24));

        String message = DebtAlertMessages.creditLimit(List.of(ninety),
                LocalDate.of(2026, 11, 24), NOW, null);

        assertThat(message).contains("VƯỢT HẠN MỨC NỢ");
        assertThat(message).doesNotContain("SẮP CHẠM");
        assertThat(message).contains("6.002.000đ", "223.000đ", "+5.779.000đ", "2.691%");
        // The phrase that read as "over by 200.700đ" is gone for good.
        assertThat(message).doesNotContain("vượt ngưỡng");
        assertThat(message).contains("Hạn trả sớm nhất: 24/11/2026", "còn 5 ngày");
        assertThat(message).contains("11:40 19/11");
    }

    @Test
    @DisplayName("A one-character phone is left out instead of printed as \"— 1\"")
    void implausiblePhoneIsOmitted() {
        Customer customer = customer("test", "1", "223000");
        FiredAlert alert = new FiredAlert(limitRule("R", 90), customer,
                new BigDecimal("6002000"), new BigDecimal("200700"), null);

        assertThat(DebtAlertMessages.creditLimit(List.of(alert), null, NOW, null))
                .doesNotContain("📞");
    }

    @Test
    @DisplayName("Below the ceiling: it reports headroom, not an overshoot")
    void earlyWarningShowsHeadroom() {
        Customer customer = customer("Nguyễn Văn An", "0901234567", "10000000");
        FiredAlert eighty = new FiredAlert(limitRule("Sắp chạm hạn mức (80%)", 80), customer,
                new BigDecimal("8200000"), new BigDecimal("8000000"), null);

        String message = DebtAlertMessages.creditLimit(List.of(eighty), null, NOW, null);

        assertThat(message).contains("SẮP CHẠM HẠN MỨC", "82%", "Còn lại", "1.800.000đ");
        assertThat(message).doesNotContain("VƯỢT HẠN MỨC");
        assertThat(message).contains("📞 0901234567");
    }

    @Test
    @DisplayName("A shop-wide amount is its own message, and names the highest mark crossed")
    void watchAmountIsSeparateAndUsesTheHighestThreshold() {
        Customer customer = customer("test", "1", "223000");
        BigDecimal balance = new BigDecimal("6002000");
        List<FiredAlert> fired = List.of(
                new FiredAlert(amountRule("2 triệu", "2000000"), customer, balance,
                        new BigDecimal("2000000"), null),
                new FiredAlert(amountRule("5 triệu", "5000000"), customer, balance,
                        new BigDecimal("5000000"), null));

        String message = DebtAlertMessages.watchAmount(fired, null, NOW, null);

        assertThat(message).contains("NỢ VƯỢT MỨC THEO DÕI");
        // 5 triệu is the more serious mark, so it heads the block; both names still appear.
        assertThat(message).contains("5.000.000đ", "+1.002.000đ", "2 triệu", "5 triệu");
        // A customer's own limit has no business in a shop-wide alert.
        assertThat(message).doesNotContain("Hạn mức");
    }

    @Test
    @DisplayName("The link appears only when a base URL is configured")
    void linkIsOptional() {
        Customer customer = customer("test", "0901234567", "10000000");
        FiredAlert alert = new FiredAlert(limitRule("R", 80), customer,
                new BigDecimal("9000000"), new BigDecimal("8000000"), null);

        assertThat(DebtAlertMessages.creditLimit(List.of(alert), null, NOW, null))
                .doesNotContain("<a href");
        assertThat(DebtAlertMessages.creditLimit(List.of(alert), null, NOW,
                "https://shop.example.com/debt/customers/7"))
                .contains("<a href=\"https://shop.example.com/debt/customers/7\"");
    }

    @Test
    @DisplayName("An overdue debt is called out in bold, not left as a date to work out")
    void overdueIsSpelledOut() {
        Customer customer = customer("test", "0901234567", "10000000");
        FiredAlert alert = new FiredAlert(limitRule("R", 80), customer,
                new BigDecimal("9000000"), new BigDecimal("8000000"), LocalDate.of(2026, 11, 4));

        assertThat(DebtAlertMessages.creditLimit(List.of(alert), LocalDate.of(2026, 11, 4), NOW, null))
                .contains("<b>quá hạn 15 ngày</b>");
    }
}
