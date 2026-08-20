package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.AbstractTxn;
import com.infinitekind.moneydance.model.Account;
import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.AccountUtil;
import com.infinitekind.moneydance.model.CurrencyType;
import com.infinitekind.moneydance.model.ParentTxn;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;
import com.moneydance.modules.features.mcpserver.utils.MoneyParser;

import java.util.List;
import java.util.Map;

/**
 * Implementation of the 'reconcile_account' tool.
 *
 * Compares an account against a statement and, if asked, posts the entry that
 * closes the gap. It does not mark transactions cleared — that is
 * set_transaction_status's job — and it does not write the reconcile stamps that
 * Moneydance's own reconcile window records.
 */
public class ReconcileAccountTool extends WriteTool {

    private static final String ADJUSTMENT_PAYEE = "Reconcile adjustment";

    @Override
    public String getName() {
        return "reconcile_account";
    }

    @Override
    public String getDescription() {
        return "Compares an account's cleared balance on a statement date against the statement's closing "
            + "balance and reports the difference. With create_adjustment true it also posts an entry for that "
            + "difference, which needs the confirmation_token from the preview. Marking transactions cleared is a "
            + "separate step: use set_transaction_status first, then reconcile.";
    }

    @Override
    public String getInputSchema() {
        return "{\"type\":\"object\",\"properties\":{"
            + "\"account_id\":{\"type\":\"string\",\"description\":\"Account to reconcile.\"},"
            + "\"statement_date\":{\"type\":\"string\",\"description\":\"Statement closing date, ISO (YYYY-MM-DD).\"},"
            + "\"statement_balance\":{\"type\":\"number\",\"description\":\"Closing balance on the statement, in the account's currency.\"},"
            + "\"create_adjustment\":{\"type\":\"boolean\",\"description\":\"Post an entry for whatever is left over. Defaults to false, which only reports the difference.\"},"
            + "\"adjustment_category_id\":{\"type\":\"string\",\"description\":\"Category the adjustment is booked against. Required when create_adjustment is true.\"},"
            + safetySchemaProperties()
            + "},\"required\":[\"account_id\",\"statement_date\",\"statement_balance\"],"
            + "\"description\":\"Returns {applied, cleared_balance, statement_balance, difference, adjustment_id}. A difference of 0 means the account agrees with the statement.\"}";
    }

    @Override
    @SuppressWarnings("unchecked")
    protected WritePlan plan(String paramsJson, AccountBook book) throws WriteException {
        Object parsed = JsonParser.parse(paramsJson);
        Map<String, Object> params = parsed instanceof Map ? (Map<String, Object>) parsed : Map.of();

        Account account = TransactionBuilder.requireAccount(book, requiredString(paramsJson, "account_id"), "account");
        int places = TransactionBuilder.decimalPlacesOf(account);

        int statementDate = DateUtil.decodeIsoDate(requiredString(paramsJson, "statement_date"));
        if (statementDate <= 0) {
            throw new WriteException("statement_date must be written as YYYY-MM-DD");
        }

        String balanceText = TransactionRequest.text(params, "statement_balance");
        if (balanceText == null || balanceText.trim().isEmpty()) {
            throw new WriteException("Missing required parameter: statement_balance");
        }
        long statementBalance;
        try {
            statementBalance = MoneyParser.toMinorUnits(balanceText, places);
        } catch (IllegalArgumentException e) {
            throw new WriteException("Could not read statement_balance: " + e.getMessage());
        }

        long clearedBalance = AccountUtil.getBalanceAsOfDate(book, account, statementDate, true);
        if (clearedBalance == Long.MIN_VALUE) {
            throw new WriteException("Moneydance could not work out a cleared balance for "
                + account.getFullAccountName() + " on " + DateUtil.encodeIsoDate(statementDate) + ".");
        }

        long difference = statementBalance - clearedBalance;
        boolean createAdjustment = boolParam(paramsJson, "create_adjustment", false);

        JsonArrayBuilder changes = new JsonArrayBuilder();
        changes.addObject(new JsonObjectBuilder()
            .put("action", "reconcile_report")
            .put("account", account.getFullAccountName())
            .put("statement_date", DateUtil.encodeIsoDate(statementDate))
            .put("cleared_balance", MoneyParser.format(clearedBalance, places))
            .put("statement_balance", MoneyParser.format(statementBalance, places))
            .put("difference", MoneyParser.format(difference, places)));

        if (createAdjustment && difference == 0) {
            throw new WriteException("The account already agrees with the statement, so there is nothing to "
                + "adjust. Call again without create_adjustment to see the figures.");
        }

        TransactionRequest adjustment = null;
        if (createAdjustment) {
            String categoryId = TransactionRequest.text(params, "adjustment_category_id");
            if (categoryId == null || categoryId.trim().isEmpty()) {
                throw new WriteException("create_adjustment needs adjustment_category_id: the category the "
                    + "balancing entry is booked against.");
            }
            Account category = TransactionBuilder.requireAccount(book, categoryId.trim(), "category");

            java.util.Map<String, Object> item = new java.util.HashMap<>();
            item.put("account_id", account.getUUID());
            item.put("date", DateUtil.encodeIsoDate(statementDate));
            item.put("payee", ADJUSTMENT_PAYEE);
            item.put("memo", "Balancing entry for the statement dated " + DateUtil.encodeIsoDate(statementDate));
            item.put("amount", MoneyParser.format(difference, places));
            item.put("category_id", category.getUUID());
            item.put("status", "Cleared");

            adjustment = TransactionRequest.parse(item, places, account.getUUID());
            changes.addObject(TransactionBuilder.describeCreate(book, adjustment, account));
        }

        String summary = createAdjustment
            ? "Post a " + MoneyParser.format(difference, places) + " adjustment to "
                + account.getFullAccountName() + " so it agrees with the statement dated "
                + DateUtil.encodeIsoDate(statementDate)
            : account.getFullAccountName() + " is out by " + MoneyParser.format(difference, places)
                + " against the statement dated " + DateUtil.encodeIsoDate(statementDate);

        final TransactionRequest toPost = adjustment;
        final long reportedDifference = difference;
        final long reportedCleared = clearedBalance;
        final long reportedStatement = statementBalance;

        return new WritePlan(summary, changes, createAdjustment, progress -> {
            JsonObjectBuilder result = new JsonObjectBuilder()
                .put("account", account.getFullAccountName())
                .put("account_id", account.getUUID())
                .put("statement_date", DateUtil.encodeIsoDate(statementDate))
                .put("cleared_balance", MoneyParser.format(reportedCleared, places))
                .put("statement_balance", MoneyParser.format(reportedStatement, places));

            CurrencyType currency = account.getCurrencyType();
            if (currency != null) result.put("currency", currency.getIDString());

            if (toPost == null) {
                result.put("difference", MoneyParser.format(reportedDifference, places));
                result.put("adjusted", false);
                return result;
            }

            ParentTxn posted = TransactionBuilder.create(book, toPost, account);
            progress.mark();
            UndoScope.recordCreations(book, List.of(posted));

            result.put("difference", MoneyParser.format(0L, places));
            result.put("difference_before_adjustment", MoneyParser.format(reportedDifference, places));
            result.put("adjusted", true);
            result.put("adjustment_id", posted.getUUID());
            return result;
        });
    }
}
