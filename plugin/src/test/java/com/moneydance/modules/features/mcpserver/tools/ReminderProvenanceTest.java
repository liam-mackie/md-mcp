package com.moneydance.modules.features.mcpserver.tools;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Moneydance auto-commits a reminder by copying its template and giving the copy
 * a deterministic id: the reminder's UUID, a dot, and the occurrence date. That
 * is the only back-reference in the data model, and it is what separates a
 * transaction a reminder posted from one somebody typed.
 */
public class ReminderProvenanceTest {

    private static final String REMINDER = "b3f1c2a4-77de-4d1e-9c60-9a1f2e5d8c11";

    @Test
    void testAnAutoCommittedTransactionNamesItsReminder() {
        String txnId = REMINDER + ".20250513";
        assertEquals(REMINDER, GetTransactionsTool.reminderIdFromTxnId(txnId));
        assertEquals("2025-05-13", GetTransactionsTool.reminderOccurrenceFromTxnId(txnId));
    }

    @Test
    void testAnOrdinaryTransactionIdNamesNothing() {
        assertNull(GetTransactionsTool.reminderIdFromTxnId("7c9e6679-7425-40de-944b-e07fc1f90ae7"));
        assertNull(GetTransactionsTool.reminderOccurrenceFromTxnId("7c9e6679-7425-40de-944b-e07fc1f90ae7"));
    }

    @Test
    void testRubbishIsNotMistakenForAReminderId() {
        assertNull(GetTransactionsTool.reminderIdFromTxnId(null));
        assertNull(GetTransactionsTool.reminderIdFromTxnId(""));
        assertNull(GetTransactionsTool.reminderIdFromTxnId(".20250513"), "no reminder id");
        assertNull(GetTransactionsTool.reminderIdFromTxnId(REMINDER + "."), "no date");
        assertNull(GetTransactionsTool.reminderIdFromTxnId(REMINDER + ".2025051"), "too short");
        assertNull(GetTransactionsTool.reminderIdFromTxnId(REMINDER + ".202505133"), "too long");
        assertNull(GetTransactionsTool.reminderIdFromTxnId(REMINDER + ".notadate"));
        assertNull(GetTransactionsTool.reminderIdFromTxnId(REMINDER + ".20251345"), "month 13");
        assertNull(GetTransactionsTool.reminderIdFromTxnId(REMINDER + ".20250532"), "day 32");
        assertNull(GetTransactionsTool.reminderIdFromTxnId("a.b." + "20250513"), "two dots");
    }

    @Test
    void testTheIdIsBuiltTheSameWayMoneydanceBuildsIt() {
        assertEquals(REMINDER + ".20250513", GetTransactionsTool.txnIdForOccurrence(REMINDER, 20250513));
    }

    @Test
    void testSourceNamesTheReminderPath() {
        assertEquals("reminder", GetTransactionsTool.sourceName(false, REMINDER + ".20250513"));
        assertEquals("manual", GetTransactionsTool.sourceName(false, "7c9e6679-7425-40de-944b-e07fc1f90ae7"));
        assertEquals("downloaded", GetTransactionsTool.sourceName(true, "7c9e6679-7425-40de-944b-e07fc1f90ae7"));
        assertEquals("downloaded", GetTransactionsTool.sourceName(true, REMINDER + ".20250513"),
            "a downloaded transaction is a fact regardless of what it was matched to");
    }
}
