package com.moneydance.modules.features.mcpserver.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class PageWindowTest {

    @Test
    void testDefaultsWhenParamsAbsent() {
        PageWindow page = PageWindow.fromParams("{}", 500, 5000);
        assertEquals(500, page.limit);
        assertEquals(0, page.offset);
    }

    @Test
    void testNullParamsUseDefaults() {
        PageWindow page = PageWindow.fromParams(null, 500, 5000);
        assertEquals(500, page.limit);
        assertEquals(0, page.offset);
    }

    @Test
    void testExplicitLimitAndOffset() {
        PageWindow page = PageWindow.fromParams("{\"limit\":25,\"offset\":100}", 500, 5000);
        assertEquals(25, page.limit);
        assertEquals(100, page.offset);
    }

    @Test
    void testLimitIsCappedAtMax() {
        PageWindow page = PageWindow.fromParams("{\"limit\":999999}", 500, 5000);
        assertEquals(5000, page.limit);
    }

    @Test
    void testNonPositiveLimitFallsBackToDefault() {
        assertEquals(500, PageWindow.fromParams("{\"limit\":0}", 500, 5000).limit);
        assertEquals(500, PageWindow.fromParams("{\"limit\":-3}", 500, 5000).limit);
    }

    @Test
    void testNegativeOffsetIsClampedToZero() {
        assertEquals(0, PageWindow.fromParams("{\"offset\":-10}", 500, 5000).offset);
    }

    @Test
    void testUnparseableValuesFallBackToDefaults() {
        PageWindow page = PageWindow.fromParams("{\"limit\":\"lots\",\"offset\":\"later\"}", 500, 5000);
        assertEquals(500, page.limit);
        assertEquals(0, page.offset);
    }

    @Test
    void testSelectsOnlyRowsInsideTheWindow() {
        PageWindow page = PageWindow.fromParams("{\"limit\":2,\"offset\":3}", 500, 5000);
        assertFalse(page.includes(2));
        assertTrue(page.includes(3));
        assertTrue(page.includes(4));
        assertFalse(page.includes(5));
    }

    @Test
    void testIsPastWindowStopsIterationEarly() {
        PageWindow page = PageWindow.fromParams("{\"limit\":2,\"offset\":3}", 500, 5000);
        assertFalse(page.isPastWindow(4));
        assertTrue(page.isPastWindow(5));
    }

    @Test
    void testHasMoreReflectsRemainingRows() {
        PageWindow page = PageWindow.fromParams("{\"limit\":2,\"offset\":0}", 500, 5000);
        assertTrue(page.hasMore(10));
        assertFalse(page.hasMore(2));
        assertFalse(page.hasMore(1));
    }
}
