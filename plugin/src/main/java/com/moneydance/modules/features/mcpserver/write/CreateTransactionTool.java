package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.AccountBook;
import com.moneydance.modules.features.mcpserver.json.JsonParser;

import java.util.List;
import java.util.Map;

/**
 * Implementation of the 'create_transaction' tool.
 */
public class CreateTransactionTool extends WriteTool {

    /** Shared with create_transactions so both describe the same rules. */
    static final String TRANSACTION_PROPERTIES =
        "\"account_id\":{\"type\":\"string\",\"description\":\"UUID of the account to post to.\"},"
        + "\"date\":{\"type\":\"string\",\"description\":\"ISO date (YYYY-MM-DD).\"},"
        + "\"payee\":{\"type\":\"string\",\"description\":\"Who the transaction is with.\"},"
        + "\"amount\":{\"type\":\"number\",\"description\":\"Effect on account_id. Negative for money leaving the account.\"},"
        + "\"category_id\":{\"type\":\"string\",\"description\":\"Category or account the other side goes to. Use this or splits, not both.\"},"
        + "\"splits\":{\"type\":\"array\",\"description\":\"Split lines. Each amount is also stated as its effect on account_id, and they must add up to amount.\",\"items\":{\"type\":\"object\",\"properties\":{"
        + "\"category_id\":{\"type\":\"string\"},"
        + "\"amount\":{\"type\":\"number\"},"
        + "\"category_amount\":{\"type\":\"number\",\"description\":\"Amount in the category's own currency. Only needed when it differs from the account's currency and the converted figure is not what you want.\"},"
        + "\"memo\":{\"type\":\"string\"},"
        + "\"tags\":{\"type\":\"array\",\"items\":{\"type\":\"string\"}}}}},"
        + "\"memo\":{\"type\":\"string\"},"
        + "\"cheque_number\":{\"type\":\"string\"},"
        + "\"status\":{\"type\":\"string\",\"description\":\"Uncleared (default), Cleared or Reconciling.\"},"
        + "\"tags\":{\"type\":\"array\",\"items\":{\"type\":\"string\"}},"
        + "\"external_id\":{\"type\":\"string\",\"description\":\"Your own id for this transaction, unique within the account. A second write with the same external_id is skipped rather than duplicated.\"}";

    @Override
    public String getName() {
        return "create_transaction";
    }

    @Override
    public String getDescription() {
        return "Records one transaction. Amounts are stated as their effect on the account being posted to, so "
            + "money leaving an account is negative, and split amounts must add up to the transaction amount. "
            + "Returns a preview and changes nothing unless dry_run is false. Pass external_id to make the write "
            + "safe to retry. For more than a handful of transactions use create_transactions instead.";
    }

    @Override
    public String getInputSchema() {
        return "{\"type\":\"object\",\"properties\":{"
            + TRANSACTION_PROPERTIES + "," + safetySchemaProperties()
            + "},\"required\":[\"account_id\",\"date\",\"payee\",\"amount\"],"
            + "\"description\":\"Returns {applied, summary, results:[{index, id, status}], created_count, skipped_count, backup}.\"}";
    }

    @Override
    @SuppressWarnings("unchecked")
    protected WritePlan plan(String paramsJson, AccountBook book) throws WriteException {
        Object parsed = JsonParser.parse(paramsJson);
        if (!(parsed instanceof Map)) throw new WriteException("Expected an object of transaction fields");
        return TransactionCreatePlanner.plan(book, List.of((Map<String, Object>) parsed), null);
    }
}
