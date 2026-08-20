package com.moneydance.modules.features.mcpserver.tools;

import com.infinitekind.moneydance.model.AbstractTxn;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class GetTransactionsToolFieldsTest {

    @Test
    void testSchemaExposesPaging() {
        String schema = new GetTransactionsTool().getInputSchema();
        assertTrue(schema.contains("\"limit\""), "should support limit");
        assertTrue(schema.contains("\"offset\""), "should support offset");
        assertTrue(schema.contains("total_count"), "callers must be told the full match count");
        assertTrue(schema.contains("truncated"), "callers must be told when a result was cut short");
    }

    @Test
    void testDescriptionDocumentsProvenanceFields() {
        String description = new GetTransactionsTool().getDescription();
        assertTrue(description.contains("source"), "callers need to tell imported rows from hand-keyed ones");
        assertTrue(description.toLowerCase().contains("reminder"),
            "the absence of a reminder back-reference has to be stated");
    }

    @Test
    void testStatusNames() {
        assertEquals("Cleared", GetTransactionsTool.statusName(AbstractTxn.STATUS_CLEARED));
        assertEquals("Reconciling", GetTransactionsTool.statusName(AbstractTxn.STATUS_RECONCILING));
        assertEquals("Uncleared", GetTransactionsTool.statusName(AbstractTxn.STATUS_UNRECONCILED));
        assertEquals("Uncleared", GetTransactionsTool.statusName((byte) 0));
    }

    @Test
    void testReconciledDateIsNormalisedWhenStoredAsADateInt() {
        assertEquals("2025-04-21", GetTransactionsTool.reconciledDate("20250421"));
    }

    @Test
    void testReconciledDateIsPassedThroughWhenStoredInAnotherShape() {
        assertEquals("21/04/2025", GetTransactionsTool.reconciledDate("21/04/2025"));
    }

    @Test
    void testReconciledDateIsAbsentWhenNeverReconciled() {
        assertNull(GetTransactionsTool.reconciledDate(null));
        assertNull(GetTransactionsTool.reconciledDate(""));
        assertNull(GetTransactionsTool.reconciledDate("  "));
        assertNull(GetTransactionsTool.reconciledDate("0"));
    }

    @Test
    void testSourceDistinguishesDownloadedFromHandKeyed() {
        String ordinaryId = "7c9e6679-7425-40de-944b-e07fc1f90ae7";
        assertEquals("downloaded", GetTransactionsTool.sourceName(true, ordinaryId));
        assertEquals("manual", GetTransactionsTool.sourceName(false, ordinaryId));
    }
}
