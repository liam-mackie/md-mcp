package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.AbstractTxn;
import com.infinitekind.moneydance.model.Account;
import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.MoneydanceSyncableItem;
import com.infinitekind.moneydance.model.ParentTxn;
import com.infinitekind.moneydance.model.SplitTxn;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.tools.GetTransactionsTool;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;
import com.moneydance.modules.features.mcpserver.utils.MoneyParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Implementation of the 'update_transaction' tool.
 */
public class UpdateTransactionTool extends WriteTool {

    @Override
    public String getName() {
        return "update_transaction";
    }

    @Override
    public String getDescription() {
        return "Changes fields on an existing transaction, leaving anything not mentioned alone. To change the "
            + "money side, pass amount together with category_id or splits; on a transaction with a single split, "
            + "amount on its own is enough. Amounts follow the same rule as create_transaction: the effect on the "
            + "account the transaction sits in. Returns a preview and changes nothing unless dry_run is false.";
    }

    @Override
    public String getInputSchema() {
        return "{\"type\":\"object\",\"properties\":{"
            + "\"id\":{\"type\":\"string\",\"description\":\"UUID of the transaction, as returned by get_transactions.\"},"
            + "\"date\":{\"type\":\"string\",\"description\":\"ISO date (YYYY-MM-DD).\"},"
            + "\"payee\":{\"type\":\"string\"},"
            + "\"memo\":{\"type\":\"string\"},"
            + "\"cheque_number\":{\"type\":\"string\"},"
            + "\"status\":{\"type\":\"string\",\"description\":\"Uncleared, Cleared or Reconciling.\"},"
            + "\"amount\":{\"type\":\"number\",\"description\":\"New effect on the account. Negative for money leaving it.\"},"
            + "\"category_id\":{\"type\":\"string\"},"
            + "\"splits\":{\"type\":\"array\",\"items\":{\"type\":\"object\",\"properties\":{"
            + "\"category_id\":{\"type\":\"string\"},\"amount\":{\"type\":\"number\"},\"memo\":{\"type\":\"string\"}}}},"
            + "\"tags\":{\"type\":\"array\",\"items\":{\"type\":\"string\"}},"
            + safetySchemaProperties()
            + "},\"required\":[\"id\"],"
            + "\"description\":\"Returns {applied, summary, id, updated_fields, backup}.\"}";
    }

    @Override
    @SuppressWarnings("unchecked")
    protected WritePlan plan(String paramsJson, AccountBook book) throws WriteException {
        Object parsed = JsonParser.parse(paramsJson);
        if (!(parsed instanceof Map)) throw new WriteException("Expected an object of fields to change");
        Map<String, Object> params = (Map<String, Object>) parsed;

        String id = requiredString(paramsJson, "id");
        AbstractTxn found = book.getTransactionSet().getTxnByID(id);
        if (found == null) {
            throw new WriteException("No transaction with id " + id
                + ". Ids come from get_transactions; they are not the same as a cheque number.");
        }
        if (!(found instanceof ParentTxn)) {
            ParentTxn owner = found.getParentTxn();
            throw new WriteException("That id belongs to a split line, not a transaction. Update the "
                + "transaction instead: " + (owner != null ? owner.getUUID() : "see get_transactions"));
        }

        ParentTxn txn = (ParentTxn) found;
        Account account = txn.getAccount();
        int places = TransactionBuilder.decimalPlacesOf(account);

        JsonArrayBuilder changes = new JsonArrayBuilder();
        List<String> updatedFields = new ArrayList<>();
        List<Runnable> edits = new ArrayList<>();

        Integer newDate = null;
        if (params.containsKey("date")) {
            String dateText = TransactionRequest.text(params, "date");
            int dateInt = DateUtil.decodeIsoDate(dateText == null ? null : dateText.trim());
            if (dateInt <= 0) throw new WriteException("Date must be written as YYYY-MM-DD, got: " + dateText);
            newDate = dateInt;
            record(changes, updatedFields, "date", DateUtil.encodeIsoDate(txn.getDateInt()),
                DateUtil.encodeIsoDate(dateInt));
            final int applied = dateInt;
            edits.add(() -> {
                txn.setDateInt(applied);
                txn.setTaxDateInt(applied);
            });
        }

        if (params.containsKey("payee")) {
            String payee = String.valueOf(params.get("payee"));
            record(changes, updatedFields, "payee", txn.getDescription(), payee);
            edits.add(() -> txn.setDescription(payee));
        }

        if (params.containsKey("memo")) {
            String memo = String.valueOf(params.get("memo"));
            record(changes, updatedFields, "memo", txn.getMemo(), memo);
            edits.add(() -> txn.setMemo(memo));
        }

        if (params.containsKey("cheque_number")) {
            String cheque = String.valueOf(params.get("cheque_number"));
            record(changes, updatedFields, "cheque_number", txn.getCheckNumber(), cheque);
            edits.add(() -> txn.setCheckNumber(cheque));
        }

        byte status = txn.getStatus();
        if (params.containsKey("status")) {
            byte newStatus = TransactionRequest.parseStatus(TransactionRequest.text(params, "status"));
            record(changes, updatedFields, "status", GetTransactionsTool.statusName(txn.getStatus()),
                GetTransactionsTool.statusName(newStatus));
            status = newStatus;
            final byte applied = newStatus;
            edits.add(() -> txn.setStatus(applied));
        }

        if (params.containsKey("tags")) {
            List<String> tags = new ArrayList<>();
            Object raw = params.get("tags");
            if (raw instanceof List) {
                for (Object tag : (List<?>) raw) if (tag != null) tags.add(String.valueOf(tag).trim());
            }
            record(changes, updatedFields, "tags", String.join(", ", safe(txn.getKeywords())),
                String.join(", ", tags));
            edits.add(() -> txn.setKeywords(tags));
        }

        List<TransactionRequest.SplitRequest> newSplits =
            moneySideOf(params, txn, places, status, changes, updatedFields);

        if (updatedFields.isEmpty()) {
            throw new WriteException("Nothing to change. Pass at least one of date, payee, memo, "
                + "cheque_number, status, tags, or amount with category_id or splits.");
        }

        final int splitDate = newDate != null ? newDate : txn.getDateInt();
        final byte splitStatus = status;
        String summary = "Update " + txn.getDescription() + " on " + DateUtil.encodeIsoDate(txn.getDateInt())
            + " (" + String.join(", ", updatedFields) + ")";

        return new WritePlan(summary, changes, false, progress -> {
            MoneydanceSyncableItem before = UndoScope.snapshot(txn);
            for (Runnable edit : edits) edit.run();
            if (newSplits != null) {
                TransactionBuilder.replaceSplits(book, txn, account, newSplits, splitStatus, splitDate);
            }
            progress.mark();
            boolean persisted = syncQuietly(txn);
            book.getTransactionSet().txnModified(txn);
            UndoScope.recordModification(book, before, txn);

            JsonArrayBuilder fields = new JsonArrayBuilder();
            for (String field : updatedFields) fields.add(field);
            JsonObjectBuilder result = new JsonObjectBuilder()
                .put("id", txn.getUUID()).putArray("updated_fields", fields);
            notePersistenceFailure(result, persisted);
            return result;
        });
    }

    /**
     * Works out the replacement split lines, if the caller is changing the money side.
     * Returns null when the amount and categories are being left alone.
     */
    private List<TransactionRequest.SplitRequest> moneySideOf(Map<String, Object> params, ParentTxn txn,
                                                              int places, byte status,
                                                              JsonArrayBuilder changes, List<String> updatedFields)
            throws WriteException {
        boolean hasAmount = params.containsKey("amount");
        boolean hasCategory = params.containsKey("category_id");
        boolean hasSplits = params.containsKey("splits");
        if (!hasAmount && !hasCategory && !hasSplits) return null;

        if (!hasAmount) {
            throw new WriteException("Changing the categories needs the amount as well, so the split lines "
                + "can be checked against it.");
        }
        if (!hasCategory && !hasSplits && txn.getSplitCount() != 1) {
            throw new WriteException("This transaction has " + txn.getSplitCount() + " split lines, so an "
                + "amount on its own is ambiguous. Pass splits with the new breakdown.");
        }

        Map<String, Object> item = new java.util.HashMap<>(params);
        item.put("date", DateUtil.encodeIsoDate(txn.getDateInt()));
        item.put("payee", txn.getDescription() == null || txn.getDescription().isEmpty() ? "-" : txn.getDescription());
        item.put("account_id", txn.getAccount().getUUID());
        if (!hasCategory && !hasSplits) {
            item.put("category_id", txn.getSplit(0).getAccount().getUUID());
        }

        TransactionRequest request = TransactionRequest.parse(item, places, txn.getAccount().getUUID());

        record(changes, updatedFields, "amount", MoneyParser.format(txn.getValue(), places),
            MoneyParser.format(request.amountMinor, places));

        JsonArrayBuilder splitLines = new JsonArrayBuilder();
        for (TransactionRequest.SplitRequest split : request.splits) {
            Account category = txn.getBook().getAccountByUUID(split.categoryId);
            splitLines.addObject(new JsonObjectBuilder()
                .put("category", category != null ? category.getFullAccountName() : split.categoryId)
                .put("category_id", split.categoryId)
                .put("amount", MoneyParser.format(split.amountMinor, places)));
        }
        changes.addObject(new JsonObjectBuilder()
            .put("action", "update")
            .put("id", txn.getUUID())
            .put("field", "splits")
            .putArray("from", existingSplits(txn, places))
            .putArray("to", splitLines));
        updatedFields.add("splits");

        return request.splits;
    }

    private JsonArrayBuilder existingSplits(ParentTxn txn, int places) {
        JsonArrayBuilder splits = new JsonArrayBuilder();
        for (int i = 0; i < txn.getSplitCount(); i++) {
            SplitTxn split = txn.getSplit(i);
            splits.addObject(new JsonObjectBuilder()
                .put("category", split.getAccount().getFullAccountName())
                .put("category_id", split.getAccount().getUUID())
                .put("amount", MoneyParser.format(-split.getParentAmount(), places)));
        }
        return splits;
    }

    private static void record(JsonArrayBuilder changes, List<String> fields, String field, String from, String to) {
        changes.addObject(new JsonObjectBuilder()
            .put("action", "update")
            .put("field", field)
            .put("from", from == null ? "" : from)
            .put("to", to == null ? "" : to));
        fields.add(field);
    }

    private static List<String> safe(List<String> values) {
        return values == null ? List.of() : values;
    }

}
