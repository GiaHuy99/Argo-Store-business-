package com.agrostore.notification.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** "8.500.000đ" — the shop reads dots, not {@code BigDecimal.toPlainString()}. */
public final class VndFormat {

    private VndFormat() {
    }

    public static String of(BigDecimal amount) {
        if (amount == null) {
            return "0đ";
        }
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.ROOT);
        symbols.setGroupingSeparator('.');
        // Dong is not quoted in cents on a notification; the ledger keeps the exact figure.
        return new DecimalFormat("#,##0", symbols).format(amount.setScale(0, RoundingMode.HALF_UP))
                + "đ";
    }
}
