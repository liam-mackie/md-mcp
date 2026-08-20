package com.moneydance.modules.features.mcpserver.write;

import com.moneydance.modules.features.mcpserver.json.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class TransactionRequestTest {

    @SuppressWarnings("unchecked")
    private TransactionRequest parse(String json) throws WriteException {
        return TransactionRequest.parse((Map<String, Object>) JsonParser.parse(json), 2, null);
    }

    private static final String SIMPLE =
        "{\"account_id\":\"acct-1\",\"date\":\"2025-04-21\",\"payee\":\"Woolworths\","
        + "\"amount\":-52.40,\"category_id\":\"cat-groceries\"}";

    @Test
    void testReadsASimpleTransaction() throws Exception {
        TransactionRequest request = parse(SIMPLE);

        assertEquals("acct-1", request.accountId);
        assertEquals(20250421, request.dateInt);
        assertEquals("Woolworths", request.payee);
        assertEquals(-5240L, request.amountMinor);
        assertEquals(1, request.splits.size());
        assertEquals("cat-groceries", request.splits.get(0).categoryId);
        assertEquals(-5240L, request.splits.get(0).amountMinor);
    }

    @Test
    void testAmountsMayBeWrittenAsStrings() throws Exception {
        TransactionRequest request = parse(
            "{\"account_id\":\"a\",\"date\":\"2025-04-21\",\"payee\":\"P\",\"amount\":\"-52.40\",\"category_id\":\"c\"}");
        assertEquals(-5240L, request.amountMinor);
    }

    @Test
    void testReadsSplits() throws Exception {
        TransactionRequest request = parse(
            "{\"account_id\":\"a\",\"date\":\"2025-04-21\",\"payee\":\"Costco\",\"amount\":-100.00,\"splits\":["
            + "{\"category_id\":\"groceries\",\"amount\":-70.00,\"memo\":\"food\"},"
            + "{\"category_id\":\"household\",\"amount\":-30.00}]}");

        assertEquals(2, request.splits.size());
        assertEquals(-7000L, request.splits.get(0).amountMinor);
        assertEquals("food", request.splits.get(0).memo);
        assertEquals(-3000L, request.splits.get(1).amountMinor);
    }

    @Test
    void testASplitCanCarryItsOwnTags() throws Exception {
        TransactionRequest request = parse(
            "{\"account_id\":\"a\",\"date\":\"2025-04-21\",\"payee\":\"Costco\",\"amount\":-100.00,\"splits\":["
            + "{\"category_id\":\"groceries\",\"amount\":-70.00,\"tags\":[\"shared\"]},"
            + "{\"category_id\":\"household\",\"amount\":-30.00}]}");

        assertEquals(java.util.List.of("shared"), request.splits.get(0).tags);
        assertTrue(request.splits.get(1).tags.isEmpty());
    }

    @Test
    void testSplitsMustAddUpToTheTransactionAmount() {
        WriteException e = assertThrows(WriteException.class, () -> parse(
            "{\"account_id\":\"a\",\"date\":\"2025-04-21\",\"payee\":\"Costco\",\"amount\":-100.00,\"splits\":["
            + "{\"category_id\":\"groceries\",\"amount\":-70.00},"
            + "{\"category_id\":\"household\",\"amount\":-20.00}]}"));

        assertTrue(e.getMessage().contains("-90"), e.getMessage());
        assertTrue(e.getMessage().contains("-100"), e.getMessage());
    }

    @Test
    void testASplitWithTheWrongSignIsRejectedRatherThanPosted() {
        WriteException e = assertThrows(WriteException.class, () -> parse(
            "{\"account_id\":\"a\",\"date\":\"2025-04-21\",\"payee\":\"Woolworths\",\"amount\":-52.40,"
            + "\"splits\":[{\"category_id\":\"groceries\",\"amount\":52.40}]}"));

        assertTrue(e.getMessage().toLowerCase().contains("amount"), e.getMessage());
    }

    @Test
    void testCategoryAndSplitsCannotBothBeGiven() {
        assertThrows(WriteException.class, () -> parse(
            "{\"account_id\":\"a\",\"date\":\"2025-04-21\",\"payee\":\"P\",\"amount\":-1.00,"
            + "\"category_id\":\"c\",\"splits\":[{\"category_id\":\"c\",\"amount\":-1.00}]}"));
    }

    @Test
    void testSomewhereForTheMoneyToGoIsRequired() {
        assertThrows(WriteException.class, () -> parse(
            "{\"account_id\":\"a\",\"date\":\"2025-04-21\",\"payee\":\"P\",\"amount\":-1.00}"));
    }

    @Test
    void testRequiredFields() {
        assertThrows(WriteException.class, () -> parse(
            "{\"date\":\"2025-04-21\",\"payee\":\"P\",\"amount\":-1.00,\"category_id\":\"c\"}"));
        assertThrows(WriteException.class, () -> parse(
            "{\"account_id\":\"a\",\"payee\":\"P\",\"amount\":-1.00,\"category_id\":\"c\"}"));
        assertThrows(WriteException.class, () -> parse(
            "{\"account_id\":\"a\",\"date\":\"2025-04-21\",\"amount\":-1.00,\"category_id\":\"c\"}"));
        assertThrows(WriteException.class, () -> parse(
            "{\"account_id\":\"a\",\"date\":\"2025-04-21\",\"payee\":\"P\",\"category_id\":\"c\"}"));
    }

    @Test
    void testABadDateIsRejected() {
        WriteException e = assertThrows(WriteException.class, () -> parse(
            "{\"account_id\":\"a\",\"date\":\"21/04/2025\",\"payee\":\"P\",\"amount\":-1.00,\"category_id\":\"c\"}"));
        assertTrue(e.getMessage().contains("YYYY-MM-DD"), e.getMessage());
    }

    @Test
    void testStatusDefaultsToUnclearedAndAcceptsTheRegisterNames() throws Exception {
        assertEquals(com.infinitekind.moneydance.model.AbstractTxn.STATUS_UNRECONCILED, parse(SIMPLE).status);

        TransactionRequest cleared = parse(SIMPLE.replace("}", ",\"status\":\"Cleared\"}"));
        assertEquals(com.infinitekind.moneydance.model.AbstractTxn.STATUS_CLEARED, cleared.status);

        TransactionRequest reconciling = parse(SIMPLE.replace("}", ",\"status\":\"reconciling\"}"));
        assertEquals(com.infinitekind.moneydance.model.AbstractTxn.STATUS_RECONCILING, reconciling.status);
    }

    @Test
    void testAnUnknownStatusIsRejected() {
        WriteException e = assertThrows(WriteException.class,
            () -> parse(SIMPLE.replace("}", ",\"status\":\"pending\"}")));
        assertTrue(e.getMessage().contains("Cleared"), e.getMessage());
    }

    @Test
    void testOptionalFields() throws Exception {
        TransactionRequest request = parse(
            "{\"account_id\":\"a\",\"date\":\"2025-04-21\",\"payee\":\"P\",\"amount\":-1.00,\"category_id\":\"c\","
            + "\"memo\":\"note\",\"cheque_number\":\"1042\",\"external_id\":\"csv-row-17\","
            + "\"tags\":[\"holiday\",\"reimbursable\"]}");

        assertEquals("note", request.memo);
        assertEquals("1042", request.chequeNumber);
        assertEquals("csv-row-17", request.externalId);
        assertEquals(java.util.List.of("holiday", "reimbursable"), request.tags);
    }

    @Test
    void testTheBatchAccountIsUsedWhenAnItemOmitsOne() throws Exception {
        TransactionRequest request = TransactionRequest.parse(
            (Map<String, Object>) JsonParser.parse(
                "{\"date\":\"2025-04-21\",\"payee\":\"P\",\"amount\":-1.00,\"category_id\":\"c\"}"),
            2, "batch-account");
        assertEquals("batch-account", request.accountId);
    }

    @Test
    void testAnItemAccountBeatsTheBatchAccount() throws Exception {
        TransactionRequest request = TransactionRequest.parse(
            (Map<String, Object>) JsonParser.parse(SIMPLE), 2, "batch-account");
        assertEquals("acct-1", request.accountId);
    }

    @Test
    void testZeroAmountIsAllowedForACorrectingEntry() throws Exception {
        TransactionRequest request = parse(
            "{\"account_id\":\"a\",\"date\":\"2025-04-21\",\"payee\":\"P\",\"amount\":0,\"category_id\":\"c\"}");
        assertEquals(0L, request.amountMinor);
    }
}
