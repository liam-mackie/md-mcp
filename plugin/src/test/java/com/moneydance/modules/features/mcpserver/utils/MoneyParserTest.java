package com.moneydance.modules.features.mcpserver.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class MoneyParserTest {

    @Test
    void testParsesPlainDecimals() {
        assertEquals(1299L, MoneyParser.toMinorUnits("12.99", 2));
        assertEquals(-5000L, MoneyParser.toMinorUnits("-50", 2));
        assertEquals(0L, MoneyParser.toMinorUnits("0", 2));
        assertEquals(5L, MoneyParser.toMinorUnits("0.05", 2));
    }

    @Test
    void testParsesLargeAmountsWrittenInExponentForm() {
        // JSON numbers arrive as doubles, and Java renders big ones as 1.2345678E7
        assertEquals(1234567800L, MoneyParser.toMinorUnits("1.2345678E7", 2));
    }

    @Test
    void testRespectsTheCurrencyDecimalPlaces() {
        assertEquals(1299L, MoneyParser.toMinorUnits("1299", 0));
        assertEquals(12990L, MoneyParser.toMinorUnits("12.99", 3));
    }

    @Test
    void testRoundsHalfAwayFromZero() {
        assertEquals(1L, MoneyParser.toMinorUnits("0.005", 2));
        assertEquals(-1L, MoneyParser.toMinorUnits("-0.005", 2));
        assertEquals(1300L, MoneyParser.toMinorUnits("12.999", 2));
    }

    @Test
    void testAcceptsSurroundingWhitespaceAndPlusSign() {
        assertEquals(1299L, MoneyParser.toMinorUnits("  12.99 ", 2));
        assertEquals(1299L, MoneyParser.toMinorUnits("+12.99", 2));
    }

    @Test
    void testRejectsAmountsItCannotRead() {
        assertThrows(IllegalArgumentException.class, () -> MoneyParser.toMinorUnits(null, 2));
        assertThrows(IllegalArgumentException.class, () -> MoneyParser.toMinorUnits("", 2));
        assertThrows(IllegalArgumentException.class, () -> MoneyParser.toMinorUnits("about fifty", 2));
        assertThrows(IllegalArgumentException.class, () -> MoneyParser.toMinorUnits("12.99.99", 2));
        assertThrows(IllegalArgumentException.class, () -> MoneyParser.toMinorUnits("1,299.00", 2));
    }

    @Test
    void testRejectsNonFiniteAmounts() {
        assertThrows(IllegalArgumentException.class, () -> MoneyParser.toMinorUnits("NaN", 2));
        assertThrows(IllegalArgumentException.class, () -> MoneyParser.toMinorUnits("Infinity", 2));
    }

    @Test
    void testFormatsBackToADecimalString() {
        assertEquals("12.99", MoneyParser.format(1299L, 2));
        assertEquals("-50.00", MoneyParser.format(-5000L, 2));
        assertEquals("1299", MoneyParser.format(1299L, 0));
    }
}
