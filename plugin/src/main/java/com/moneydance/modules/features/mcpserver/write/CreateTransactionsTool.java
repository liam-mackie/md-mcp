package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.AccountBook;
import com.moneydance.modules.features.mcpserver.json.JsonParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Implementation of the 'create_transactions' tool.
 */
public class CreateTransactionsTool extends WriteTool {

    /** Guards against a single request that would take the UI out for minutes. */
    private static final int MAX_ITEMS = 2000;

    @Override
    public String getName() {
        return "create_transactions";
    }

    @Override
    public String getDescription() {
        return "Records many transactions in one go, as a single undoable action. Every item is checked first: "
            + "if any of them is malformed nothing at all is written, so a backfill cannot leave the register "
            + "half done. Items whose external_id is already in the account are skipped rather than duplicated, "
            + "which makes an interrupted backfill safe to re-run. Returns a preview and changes nothing unless "
            + "dry_run is false.";
    }

    @Override
    public String getInputSchema() {
        return "{\"type\":\"object\",\"properties\":{"
            + "\"account_id\":{\"type\":\"string\",\"description\":\"Account for items that do not name one of their own.\"},"
            + "\"items\":{\"type\":\"array\",\"description\":\"The transactions, at most " + MAX_ITEMS + " per call.\",\"items\":{\"type\":\"object\",\"properties\":{"
            + CreateTransactionTool.TRANSACTION_PROPERTIES + "}}},"
            + safetySchemaProperties()
            + "},\"required\":[\"items\"],"
            + "\"description\":\"Returns {applied, summary, results:[{index, id, status, reason}], created_count, skipped_count, backup}. results is in the order the items were given.\"}";
    }

    @Override
    @SuppressWarnings("unchecked")
    protected WritePlan plan(String paramsJson, AccountBook book) throws WriteException {
        Object parsed = JsonParser.parse(paramsJson);
        if (!(parsed instanceof Map)) throw new WriteException("Expected an object with an items array");

        Map<String, Object> params = (Map<String, Object>) parsed;
        Object rawItems = params.get("items");
        if (!(rawItems instanceof List)) {
            throw new WriteException("Missing required parameter: items (an array of transactions)");
        }

        List<?> rawList = (List<?>) rawItems;
        if (rawList.size() > MAX_ITEMS) {
            throw new WriteException("That is " + rawList.size() + " transactions in one call; the limit is "
                + MAX_ITEMS + ". Split the backfill into smaller batches.");
        }

        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i < rawList.size(); i++) {
            Object item = rawList.get(i);
            if (!(item instanceof Map)) throw new WriteException("Item " + i + " is not an object");
            items.add((Map<String, Object>) item);
        }

        String defaultAccountId = TransactionRequest.text(params, "account_id");
        return TransactionCreatePlanner.plan(book, items, defaultAccountId);
    }
}
