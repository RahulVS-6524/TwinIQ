package com.twiniq.service;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;

public final class CurrencyFormatUtil {

    private static final Map<String, String> SYMBOLS = Map.of(
            "INR", "₹",
            "USD", "$",
            "EUR", "€",
            "GBP", "£",
            "JPY", "¥",
            "AED", "AED ",
            "CAD", "CA$",
            "AUD", "A$",
            "SGD", "S$",
            "SAR", "SAR "
    );

    private CurrencyFormatUtil() {}

    public static String resolveCode(String code) {
        if (code == null || code.isBlank()) return "INR";
        return code.trim().toUpperCase(Locale.ROOT);
    }

    public static String symbolFor(String currencyCode) {
        String code = resolveCode(currencyCode);
        return SYMBOLS.getOrDefault(code, code + " ");
    }

    public static String formatMoney(BigDecimal amount, String currencyCode) {
        String code = resolveCode(currencyCode);
        String sym = symbolFor(code);
        return sym + (amount != null ? amount.toPlainString() : "0");
    }
}
