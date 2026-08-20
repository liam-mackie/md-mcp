package com.moneydance.modules.features.mcpserver.utils;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Converts amounts written as decimal text into the minor units Moneydance stores.
 *
 * Amounts arrive from JSON either as numbers (which Java renders back as
 * "12.99", or "1.2345678E7" once they get large) or as strings. Both are read
 * exactly, through BigDecimal rather than double arithmetic, so that no cent is
 * lost on the way into the ledger.
 */
public final class MoneyParser {

    private MoneyParser() {
    }

    /**
     * @param amount decimal text, e.g. "-12.99"
     * @param decimalPlaces the currency's decimal places, from CurrencyType.getDecimalPlaces()
     * @return the amount in minor units, e.g. -1299
     * @throws IllegalArgumentException if the text is not an amount
     */
    public static long toMinorUnits(String amount, int decimalPlaces) {
        if (amount == null) throw new IllegalArgumentException("Amount is required");

        String trimmed = amount.trim();
        if (trimmed.isEmpty()) throw new IllegalArgumentException("Amount is required");
        if (trimmed.startsWith("+")) trimmed = trimmed.substring(1);

        BigDecimal value;
        try {
            value = new BigDecimal(trimmed);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Amount is not a number: " + amount
                + ". Use a plain decimal such as -12.99, with no currency symbol or thousands separator.");
        }

        try {
            return value.movePointRight(decimalPlaces).setScale(0, RoundingMode.HALF_UP).longValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Amount is too large to record: " + amount);
        }
    }

    /**
     * Renders minor units back as decimal text, for diffs and error messages.
     */
    public static String format(long minorUnits, int decimalPlaces) {
        return BigDecimal.valueOf(minorUnits).movePointLeft(decimalPlaces).toPlainString();
    }
}
