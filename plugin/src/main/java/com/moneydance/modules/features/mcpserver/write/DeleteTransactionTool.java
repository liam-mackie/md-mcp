package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.AbstractTxn;
import com.infinitekind.moneydance.model.Account;
import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.ParentTxn;
import com.infinitekind.moneydance.model.SplitTxn;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.tools.GetTransactionsTool;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;
import com.moneydance.modules.features.mcpserver.utils.MoneyParser;

import java.util.List;

/**
 * Implementation of the 'delete_transaction' tool.
 */
public class DeleteTransactionTool extends WriteTool {

    @Override
    public String getName() {
        return "delete_transaction";
    }

    @Override
    public String getDescription() {
        return "Removes a transaction from the register. Always needs confirming: call it once to see exactly "
            + "what would go, then again with dry_run false and the confirmation_token from the preview. The "
            + "deletion is one undoable action in Moneydance.";
    }

    @Override
    public String getInputSchema() {
        return "{\"type\":\"object\",\"properties\":{"
            + "\"id\":{\"type\":\"string\",\"description\":\"UUID of the transaction, as returned by get_transactions.\"},"
            + safetySchemaProperties()
            + "},\"required\":[\"id\"],"
            + "\"description\":\"Returns {applied, summary, id, backup}.\"}";
    }

    @Override
    protected WritePlan plan(String paramsJson, AccountBook book) throws WriteException {
        String id = requiredString(paramsJson, "id");

        AbstractTxn found = book.getTransactionSet().getTxnByID(id);
        if (found == null) throw new WriteException("No transaction with id " + id);
        if (!(found instanceof ParentTxn)) {
            ParentTxn owner = found.getParentTxn();
            throw new WriteException("That id belongs to a split line. Deleting a single split is not "
                + "supported; update the transaction instead, or delete "
                + (owner != null ? owner.getUUID() : "the transaction it belongs to") + ".");
        }

        ParentTxn txn = (ParentTxn) found;
        Account account = txn.getAccount();
        int places = TransactionBuilder.decimalPlacesOf(account);

        JsonObjectBuilder change = new JsonObjectBuilder()
            .put("action", "delete")
            .put("id", txn.getUUID())
            .put("account", account.getFullAccountName())
            .put("date", DateUtil.encodeIsoDate(txn.getDateInt()))
            .put("payee", txn.getDescription())
            .put("amount", MoneyParser.format(txn.getValue(), places))
            .put("status", GetTransactionsTool.statusName(txn.getStatus()));

        String memo = txn.getMemo();
        if (memo != null && !memo.trim().isEmpty()) change.put("memo", memo);

        JsonArrayBuilder splits = new JsonArrayBuilder();
        for (int i = 0; i < txn.getSplitCount(); i++) {
            SplitTxn split = txn.getSplit(i);
            splits.addObject(new JsonObjectBuilder()
                .put("category", split.getAccount().getFullAccountName())
                .put("amount", MoneyParser.format(-split.getParentAmount(), places)));
        }
        change.putArray("splits", splits);

        String summary = "Delete " + txn.getDescription() + " for "
            + MoneyParser.format(txn.getValue(), places) + " on " + DateUtil.encodeIsoDate(txn.getDateInt())
            + " from " + account.getFullAccountName();

        return new WritePlan(summary, new JsonArrayBuilder().addObject(change), true, progress -> {
            book.getTransactionSet().removeTxn(txn);
            progress.mark();
            UndoScope.recordDeletions(book, List.of(txn));
            return new JsonObjectBuilder().put("id", id).put("deleted", true);
        });
    }
}
