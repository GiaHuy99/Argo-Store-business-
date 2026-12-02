package com.agrostore.notification.service;

import com.agrostore.customers.persistence.Customer;
import com.agrostore.notification.api.dto.OverThresholdRow;
import com.agrostore.notification.persistence.DebtAlertRuleType;
import com.agrostore.notification.service.DebtAlertEvaluator.FiredAlert;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.agrostore.notification.service.TelegramNotifier.escape;

/**
 * Renders alerts into the HTML subset Telegram accepts. Pure text, no I/O.
 *
 * <p>Two things drive the layout. First, the figures go in a {@code <pre>} block so the
 * balance sits directly above the limit in a monospace column — the shop compares them by
 * eye instead of parsing a sentence. Second, the headline is fixed text chosen from the
 * rule's own numbers, never the rule's name: a name is typed by a person and drifts out of
 * date (a rule called "Chạm hạn mức nợ" that someone later set to 90%), so the name is
 * demoted to a footnote and the meaning comes from the data.
 *
 * <p>An earlier version wrote "vượt ngưỡng 200.700đ", which reads as "over by 200,700" when
 * it meant "past the 200,700 mark". Beside a balance of 6,002,000đ that looked like a
 * miscalculation. The threshold now gets its own labelled row and that phrasing is gone.
 */
public final class DebtAlertMessages {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private DebtAlertMessages() {
    }

    /* ─────────────────── tin A: hạn mức riêng của khách ─────────────────── */

    /**
     * The customer has crossed one or more of their own credit-limit thresholds.
     *
     * @param fired only {@code CREDIT_LIMIT} alerts, all for the same customer
     */
    public static String creditLimit(List<FiredAlert> fired, LocalDate oldestDueDate,
                                     LocalDateTime now, String customerUrl) {
        FiredAlert first = fired.getFirst();
        Customer customer = first.customer();
        BigDecimal balance = first.balance();
        BigDecimal limit = customer.getCreditLimit();

        // Past the ceiling is a different instruction from approaching it: stop selling on
        // credit, versus keep an eye on it. The icons carry that before any number is read.
        boolean overCeiling = balance.compareTo(limit) >= 0;

        StringBuilder sb = new StringBuilder();
        sb.append(overCeiling ? "🚨 <b>VƯỢT HẠN MỨC NỢ</b>\n\n" : "⚠️ <b>SẮP CHẠM HẠN MỨC</b>\n\n");
        sb.append(who(customer));

        Table table = new Table();
        table.add("Dư nợ", VndFormat.of(balance));
        table.add("Hạn mức", VndFormat.of(limit));
        if (overCeiling) {
            table.add("Vượt", "+" + VndFormat.of(balance.subtract(limit)));
            table.add("Tỉ lệ", percentOf(balance, limit));
        } else {
            table.add("Đã dùng", percentOf(balance, limit));
            table.add("Còn lại", VndFormat.of(limit.subtract(balance)));
        }
        sb.append(table.render());

        sb.append(dueLine(oldestDueDate, now.toLocalDate()));
        sb.append(rulesLine(fired));
        sb.append(link(customerUrl));
        sb.append("🕐 ").append(TIME.format(now)).append('\n');
        return sb.toString();
    }

    /* ─────────────────── tin B: mức theo dõi chung ──────────────────────── */

    /**
     * The customer has crossed one or more shop-wide amounts. Sent as its own message rather
     * than appended to the credit-limit alert: the two answer different questions ("this
     * customer is past the credit you granted them" versus "anyone owing this much is worth
     * looking at"), and a rule that applies to every customer should not be read as a fact
     * about this one's limit.
     *
     * @param fired only {@code ABSOLUTE_AMOUNT} alerts, all for the same customer
     */
    public static String watchAmount(List<FiredAlert> fired, LocalDate oldestDueDate,
                                     LocalDateTime now, String customerUrl) {
        FiredAlert first = fired.getFirst();
        BigDecimal balance = first.balance();
        // Several shop-wide rules can fire at once; the highest one crossed is the headline.
        BigDecimal highest = fired.stream().map(FiredAlert::threshold)
                .max(BigDecimal::compareTo).orElse(first.threshold());

        StringBuilder sb = new StringBuilder("⚠️ <b>NỢ VƯỢT MỨC THEO DÕI</b>\n\n");
        sb.append(who(first.customer()));

        Table table = new Table();
        table.add("Dư nợ", VndFormat.of(balance));
        table.add("Mức theo dõi", VndFormat.of(highest));
        table.add("Vượt", "+" + VndFormat.of(balance.subtract(highest)));
        sb.append(table.render());

        sb.append(dueLine(oldestDueDate, now.toLocalDate()));
        sb.append(rulesLine(fired));
        sb.append(link(customerUrl));
        sb.append("🕐 ").append(TIME.format(now)).append('\n');
        return sb.toString();
    }

    /* ─────────────────── rà soát nhiều khách một lượt ───────────────────── */

    /** The sweep message: several customers at once, so it groups by customer, not by rule. */
    public static String sweep(List<FiredAlert> fired) {
        StringBuilder sb = new StringBuilder("📋 <b>Rà soát cảnh báo nợ</b>\n\n")
                .append(fired.size()).append(" cảnh báo mới:\n");
        for (FiredAlert alert : fired) {
            sb.append("\n• <b>").append(escape(alert.customer().getFullName())).append("</b>\n")
              .append("  dư nợ ").append(VndFormat.of(alert.balance()))
              .append(" · qua mốc ").append(VndFormat.of(alert.threshold()));
            if (alert.rule().getRuleType() == DebtAlertRuleType.CREDIT_LIMIT) {
                sb.append(" (").append(percentOf(alert.balance(), alert.customer().getCreditLimit()))
                  .append(" hạn mức)");
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /* ─────────────────── toàn bộ danh sách đang vượt ────────────────────── */

    /**
     * Everyone currently over a threshold, worst first.
     *
     * <p>This is the one report that does not depend on having witnessed the crossing. The
     * realtime alerts, the sweep and the digest all speak of events: a customer who crossed
     * before a rule was switched on, or whose balance was loaded straight into the database,
     * never produced one and so appears in none of them. This list is recomputed from the
     * balances, so it answers "who is over the line right now" rather than "what happened".
     *
     * @param rows  the page to print, already sorted by severity
     * @param total how many are over in all, so a truncated list says so
     */
    public static String overThresholdList(List<OverThresholdRow> rows, long total,
                                           LocalDateTime now) {
        if (rows.isEmpty()) {
            return "✅ <b>Không có khách nào đang vượt ngưỡng</b>\n🕐 " + TIME.format(now) + "\n";
        }
        StringBuilder sb = new StringBuilder("📋 <b>ĐANG VƯỢT NGƯỠNG</b> — ")
                .append(total).append(" khách\n");

        for (OverThresholdRow row : rows) {
            sb.append("\n• <b>").append(escape(row.fullName())).append("</b>  ")
              .append(VndFormat.of(row.balance()));
            if (row.percentOfLimit() != null) {
                sb.append("  (").append(groupDigits(row.percentOfLimit())).append("% hạn mức)");
            } else {
                // No limit of their own is why they are here at all: a shop-wide mark caught them.
                sb.append("  (chưa đặt hạn mức)");
            }
            if (row.daysOverdue() != null && row.daysOverdue() > 0) {
                sb.append("\n  <b>quá hạn ").append(row.daysOverdue()).append(" ngày</b>");
            }
            // No newline per row: each row already opens with one. Appending here too left a
            // blank line between every entry, doubling the length of a fifteen-row message.
        }
        sb.append('\n');

        if (total > rows.size()) {
            sb.append("… và ").append(total - rows.size()).append(" khách khác.\n");
        }
        sb.append("\n🕐 ").append(TIME.format(now)).append('\n');
        return sb.toString();
    }

    /* ─────────────────── tổng hợp buổi sáng ─────────────────────────────── */

    /**
     * The 07:00 digest: who is over a threshold this morning, and who is past due.
     *
     * <p>It reports the <b>current</b> list rather than the crossings witnessed since the last
     * run. A crossing-based report goes quiet exactly when it matters most — once every rule
     * is latched, nothing is "new" and the shop hears nothing, while the same customers are
     * still over the line. {@code overdueLines} comes from the debt module's own overdue
     * query, so one message answers "who is over" and "who is late".
     */
    public static String digest(List<OverThresholdRow> overThreshold, long totalOverThreshold,
                                List<String> overdueLines, LocalDateTime now) {
        StringBuilder sb = new StringBuilder("📋 <b>Tổng hợp công nợ</b>\n");

        if (overThreshold.isEmpty()) {
            sb.append("\n✅ Không có khách nào đang vượt ngưỡng.\n");
        } else {
            sb.append("\n<b>Đang vượt ngưỡng (").append(totalOverThreshold).append(")</b>\n");
            for (OverThresholdRow row : overThreshold) {
                sb.append("• ").append(escape(row.fullName()))
                  .append(" — <b>").append(VndFormat.of(row.balance())).append("</b>");
                if (row.percentOfLimit() != null) {
                    sb.append(" (").append(groupDigits(row.percentOfLimit())).append("% hạn mức)");
                }
                if (row.daysOverdue() != null && row.daysOverdue() > 0) {
                    sb.append(" · quá hạn ").append(row.daysOverdue()).append(" ngày");
                }
                sb.append('\n');
            }
            if (totalOverThreshold > overThreshold.size()) {
                sb.append("… và ").append(totalOverThreshold - overThreshold.size())
                  .append(" khách khác.\n");
            }
        }

        if (!overdueLines.isEmpty()) {
            sb.append("\n<b>Quá hạn</b>\n");
            overdueLines.forEach(line -> sb.append("• ").append(line).append("\n"));
        }
        sb.append("\n🕐 ").append(TIME.format(now)).append('\n');
        return sb.toString();
    }

    /* ─────────────────── phần dùng chung ────────────────────────────────── */

    private static String who(Customer customer) {
        StringBuilder sb = new StringBuilder("👤 <b>")
                .append(escape(customer.getFullName())).append("</b>\n");
        // Test rows carry a phone like "1". Printing "— 1" next to a name reads as a bug, so
        // anything too short to dial is left out rather than shown.
        String phone = customer.getPhone();
        if (phone != null && phone.replaceAll("\\D", "").length() >= 8) {
            sb.append("📞 ").append(escape(phone)).append('\n');
        }
        return sb.toString();
    }

    private static String dueLine(LocalDate oldestDueDate, LocalDate today) {
        if (oldestDueDate == null) {
            return "";
        }
        long days = ChronoUnit.DAYS.between(today, oldestDueDate);
        String when;
        if (days > 0) {
            when = "còn " + days + " ngày";
        } else if (days == 0) {
            when = "đến hạn hôm nay";
        } else {
            when = "<b>quá hạn " + (-days) + " ngày</b>";
        }
        return "Hạn trả sớm nhất: " + DAY.format(oldestDueDate) + " (" + when + ")\n";
    }

    /** The rule names, last and small: they are user-typed and may say nothing useful. */
    private static String rulesLine(List<FiredAlert> fired) {
        String names = fired.stream()
                .map(alert -> escape(alert.rule().getName()))
                .distinct()
                .reduce((a, b) -> a + ", " + b)
                .orElse("");
        return names.isEmpty() ? "" : "<i>Quy tắc: " + names + "</i>\n";
    }

    private static String link(String customerUrl) {
        return customerUrl == null || customerUrl.isBlank()
                ? ""
                : "\n<a href=\"" + escape(customerUrl) + "\">Mở sổ nợ của khách →</a>\n";
    }

    /** "2.691" — Vietnamese thousands grouping for a plain integer. */
    private static String groupDigits(long value) {
        // Locale.ROOT, not the JVM default: the container's locale decides whether "%,d"
        // groups with a comma, a dot or a space, and the replace below only corrects the first.
        return String.format(Locale.ROOT, "%,d", value).replace(',', '.');
    }

    /** "2.691%" — whole percent, Vietnamese grouping. Zero limit yields no ratio. */
    private static String percentOf(BigDecimal amount, BigDecimal reference) {
        if (reference == null || reference.signum() <= 0) {
            return "—";
        }
        BigDecimal percent = amount.multiply(BigDecimal.valueOf(100))
                .divide(reference, 0, RoundingMode.HALF_UP);
        return groupDigits(percent.longValue()) + "%";
    }

    /**
     * A two-column monospace block. Widths come from the longest label and the longest value
     * actually present, so the numbers line up whichever rows a message happens to carry —
     * hard-coded widths were what made one message's column drift out of alignment.
     */
    private static final class Table {

        private final List<String[]> rows = new ArrayList<>();

        void add(String label, String value) {
            rows.add(new String[] {label, value});
        }

        String render() {
            int labelWidth = rows.stream().mapToInt(r -> r[0].length()).max().orElse(0);
            int valueWidth = rows.stream().mapToInt(r -> r[1].length()).max().orElse(0);
            StringBuilder sb = new StringBuilder("<pre>");
            for (int i = 0; i < rows.size(); i++) {
                String[] row = rows.get(i);
                sb.append(String.format(Locale.ROOT, "%-" + labelWidth + "s  %"
                        + valueWidth + "s", row[0], row[1]));
                // No trailing newline on the last row: it would render as a blank line inside
                // the block. The break after </pre> keeps the next line off the closing tag.
                if (i < rows.size() - 1) {
                    sb.append('\n');
                }
            }
            return sb.append("</pre>\n").toString();
        }
    }
}
