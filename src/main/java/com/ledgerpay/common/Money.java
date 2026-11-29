package com.ledgerpay.common;

import java.util.Locale;

/** Human-readable formatting of minor-unit amounts, for messages only. Never used in calculations. */
public final class Money {

    private Money() {
    }

    public static String format(long minor, String currency) {
        String symbol = switch (currency) {
            case "INR" -> "₹";
            case "USD" -> "$";
            default -> currency + " ";
        };
        long abs = Math.abs(minor);
        return (minor < 0 ? "-" : "") + symbol + String.format(Locale.US, "%,d.%02d", abs / 100, abs % 100);
    }
}
