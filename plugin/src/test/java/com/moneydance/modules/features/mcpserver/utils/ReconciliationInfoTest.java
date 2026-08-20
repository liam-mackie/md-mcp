package com.moneydance.modules.features.mcpserver.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class ReconciliationInfoTest {

    @Test
    void testNoneWhenNothingHasBeenReconciled() {
        ReconciliationInfo info = ReconciliationInfo.none();
        assertFalse(info.exists());
        assertEquals(0, info.reconciledDate);
        assertEquals(0, info.statementDate);
    }

    @Test
    void testRecordsASingleReconcile() {
        ReconciliationInfo info = ReconciliationInfo.none().including("20250421", "20250418");
        assertTrue(info.exists());
        assertEquals(20250421, info.reconciledDate);
        assertEquals(20250418, info.statementDate);
    }

    @Test
    void testKeepsTheMostRecentReconcile() {
        ReconciliationInfo info = ReconciliationInfo.none()
            .including("20240115", "20240110")
            .including("20250421", "20250418")
            .including("20250102", "20241231");

        assertEquals(20250421, info.reconciledDate);
        assertEquals(20250418, info.statementDate);
    }

    @Test
    void testIgnoresTransactionsThatWereNeverReconciled() {
        ReconciliationInfo info = ReconciliationInfo.none()
            .including(null, null)
            .including("", "")
            .including("  ", "20250418");

        assertFalse(info.exists());
    }

    @Test
    void testFallsBackToTheReconcileDateWhenNoStatementDateWasStored() {
        ReconciliationInfo info = ReconciliationInfo.none().including("20250421", null);
        assertEquals(20250421, info.reconciledDate);
        assertEquals(20250421, info.statementDate);
    }

    @Test
    void testIgnoresValuesThatAreNotDates() {
        ReconciliationInfo info = ReconciliationInfo.none().including("last tuesday", "whenever");
        assertFalse(info.exists());
    }
}
