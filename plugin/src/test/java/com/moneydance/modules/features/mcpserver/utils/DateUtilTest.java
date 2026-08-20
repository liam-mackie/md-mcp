package com.moneydance.modules.features.mcpserver.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class DateUtilTest {

    @Test
    void testDecodeIsoDate() {
        assertEquals(20250421, DateUtil.decodeIsoDate("2025-04-21"));
        assertEquals(0, DateUtil.decodeIsoDate("not-a-date"));
        assertEquals(0, DateUtil.decodeIsoDate(null));
    }

    @Test
    void testEncodeIsoDate() {
        assertEquals("2025-04-21", DateUtil.encodeIsoDate(20250421));
        assertEquals("", DateUtil.encodeIsoDate(0));
    }

    @Test
    void testEncodeIsoDateTimeUsesUtc() {
        assertEquals("1970-01-01T00:00:00Z", DateUtil.encodeIsoDateTime(0L));
        assertEquals("2025-04-21T09:15:30Z", DateUtil.encodeIsoDateTime(1745226930000L));
    }

    @Test
    void testEncodeIsoDateTimeReturnsEmptyForUnsetTimestamps() {
        assertEquals("", DateUtil.encodeIsoDateTime(-1L));
    }

    @Test
    void testAddDaysCrossesMonthAndYearBoundaries() {
        assertEquals(20250201, DateUtil.addDays(20250131, 1));
        assertEquals(20250101, DateUtil.addDays(20241231, 1));
        assertEquals(20250228, DateUtil.addDays(20250301, -1));
        assertEquals(20240229, DateUtil.addDays(20240228, 1));
    }

    @Test
    void testAddDaysOnInvalidDateReturnsInput() {
        assertEquals(0, DateUtil.addDays(0, 1));
    }

    @Test
    void testDaysBetween() {
        assertEquals(0, DateUtil.daysBetween(20250421, 20250421));
        assertEquals(1, DateUtil.daysBetween(20250421, 20250422));
        assertEquals(-1, DateUtil.daysBetween(20250422, 20250421));
        assertEquals(31, DateUtil.daysBetween(20250101, 20250201));
    }
}
