package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.AbstractTxn;
import com.infinitekind.moneydance.model.Account;
import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.DateRange;
import com.infinitekind.moneydance.model.MoneydanceSyncableItem;
import com.infinitekind.moneydance.model.TxnSet;
import com.infinitekind.moneydance.model.TxnUtil;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.tools.GetTransactionsTool;
import com.moneydance.modules.features.mcpserver.utils.AccountHelper;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;
import com.moneydance.modules.features.mcpserver.utils.MoneyParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Implementation of the 'set_transaction_status' tool.
 */
public class SetTransactionStatusTool extends WriteTool {

    /** How many individual rows the preview spells out before summarising. */
    private static final int PREVIEW_LIMIT = 50;

    @Override
    public String getName() {
        return "set_transaction_status";
    }

    @Override
    public String getDescription() {
        return "Marks transactions Uncleared, Cleared or Reconciling, either by id or by account and date range, "
            + "as one undoable action. Transactions already in the requested status are left alone and reported "
            + "as unchanged. Returns a preview and changes nothing unless dry_run is false; a batch of more than "
            + BULK_CONFIRMATION_THRESHOLD + " needs the confirmation_token from that preview.";
    }

    @Override
    public String getInputSchema() {
        return "{\"type\":\"object\",\"properties\":{"
            + "\"status\":{\"type\":\"string\",\"description\":\"Uncleared, Cleared or Reconciling.\"},"
            + "\"ids\":{\"type\":\"array\",\"items\":{\"type\":\"string\"},\"description\":\"Transaction UUIDs. Use this or the account and date range.\"},"
            + "\"account_id\":{\"type\":\"string\",\"description\":\"Account whose transactions should be marked, children included.\"},"
            + "\"start_date\":{\"type\":\"string\",\"description\":\"ISO date (YYYY-MM-DD), required with account_id.\"},"
            + "\"end_date\":{\"type\":\"string\",\"description\":\"ISO date (YYYY-MM-DD), required with account_id.\"},"
            + "\"current_status\":{\"type\":\"string\",\"description\":\"Only touch transactions currently in this status.\"},"
            + safetySchemaProperties()
            + "},\"required\":[\"status\"],"
            + "\"description\":\"Returns {applied, summary, changed_count, unchanged_count, backup}.\"}";
    }

    @Override
    @SuppressWarnings("unchecked")
    protected WritePlan plan(String paramsJson, AccountBook book) throws WriteException {
        byte status = TransactionRequest.parseStatus(requiredString(paramsJson, "status"));

        Byte currentStatus = null;
        String currentStatusText = JsonParser.getString(paramsJson, "current_status");
        if (currentStatusText != null && !currentStatusText.trim().isEmpty()) {
            currentStatus = TransactionRequest.parseStatus(currentStatusText);
        }

        List<AbstractTxn> targets = resolveTargets(paramsJson, book);

        List<AbstractTxn> toChange = new ArrayList<>();
        int unchanged = 0;
        for (AbstractTxn txn : targets) {
            if (currentStatus != null && txn.getStatus() != currentStatus) continue;
            if (txn.getStatus() == status) {
                unchanged++;
                continue;
            }
            toChange.add(txn);
        }

        if (toChange.isEmpty()) {
            throw new WriteException("Nothing to change: " + targets.size() + " transaction"
                + (targets.size() == 1 ? " is" : "s are") + " already " + GetTransactionsTool.statusName(status) + ".");
        }

        toChange.sort((a, b) -> Integer.compare(a.getDateInt(), b.getDateInt()));

        JsonArrayBuilder changes = new JsonArrayBuilder();
        for (int i = 0; i < Math.min(toChange.size(), PREVIEW_LIMIT); i++) {
            AbstractTxn txn = toChange.get(i);
            Account account = txn.getAccount();
            changes.addObject(new JsonObjectBuilder()
                .put("action", "set_status")
                .put("id", txn.getUUID())
                .put("date", DateUtil.encodeIsoDate(txn.getDateInt()))
                .put("payee", payeeOf(txn))
                .put("account", account.getFullAccountName())
                .put("amount", MoneyParser.format(txn.getValue(), TransactionBuilder.decimalPlacesOf(account)))
                .put("from", GetTransactionsTool.statusName(txn.getStatus()))
                .put("to", GetTransactionsTool.statusName(status)));
        }
        if (toChange.size() > PREVIEW_LIMIT) {
            changes.addObject(new JsonObjectBuilder()
                .put("action", "set_status")
                .put("note", "and " + (toChange.size() - PREVIEW_LIMIT) + " more, not listed"));
        }

        final byte newStatus = status;
        final int unchangedCount = unchanged;
        String summary = "Mark " + toChange.size() + " transaction" + (toChange.size() == 1 ? "" : "s")
            + " as " + GetTransactionsTool.statusName(status)
            + (unchanged > 0 ? ", leaving " + unchanged + " already at that status" : "");

        return new WritePlan(summary, changes, false, progress -> {
            List<MoneydanceSyncableItem> before = new ArrayList<>();
            List<MoneydanceSyncableItem> after = new ArrayList<>();
            int unsaved = 0;

            for (AbstractTxn txn : toChange) {
                before.add(UndoScope.snapshot(txn));
                txn.setStatus(newStatus);
                // Marked from the first one onward: a batch that stops half way
                // through has still changed the file, and must not read as untouched.
                progress.mark();
                if (!syncQuietly(txn)) unsaved++;
                book.getTransactionSet().txnModified(txn);
                after.add(txn);
            }
            UndoScope.recordModifications(book, before, after);

            JsonObjectBuilder result = new JsonObjectBuilder()
                .put("changed_count", toChange.size())
                .put("unchanged_count", unchangedCount)
                .put("status", GetTransactionsTool.statusName(newStatus));
            notePersistenceFailure(result, unsaved == 0);
            if (unsaved > 0) result.put("unsaved_count", unsaved);
            return result;
        });
    }

    @SuppressWarnings("unchecked")
    private List<AbstractTxn> resolveTargets(String paramsJson, AccountBook book) throws WriteException {
        Object parsed = JsonParser.parse(paramsJson);
        Map<String, Object> params = parsed instanceof Map ? (Map<String, Object>) parsed : Map.of();
        Object rawIds = params.get("ids");
        String accountId = TransactionRequest.text(params, "account_id");

        boolean hasIds = rawIds instanceof List && !((List<?>) rawIds).isEmpty();
        boolean hasAccount = accountId != null && !accountId.trim().isEmpty();

        if (hasIds == hasAccount) {
            throw new WriteException("Say which transactions to mark: either ids, or account_id with "
                + "start_date and end_date.");
        }

        List<AbstractTxn> targets = new ArrayList<>();

        if (hasIds) {
            for (Object rawId : (List<?>) rawIds) {
                String id = String.valueOf(rawId).trim();
                AbstractTxn txn = book.getTransactionSet().getTxnByID(id);
                if (txn == null) throw new WriteException("No transaction with id " + id);
                targets.add(txn);
            }
            return targets;
        }

        int startDate = DateUtil.decodeIsoDate(TransactionRequest.text(params, "start_date"));
        int endDate = DateUtil.decodeIsoDate(TransactionRequest.text(params, "end_date"));
        if (startDate <= 0 || endDate <= 0) {
            throw new WriteException("account_id needs start_date and end_date, both as YYYY-MM-DD.");
        }

        Account account = TransactionBuilder.requireAccount(book, accountId.trim(), "account");
        Set<String> accountIds = AccountHelper.getAccountAndDescendants(account);

        TxnSet found = book.getTransactionSet().getTransactions(TxnUtil.getSearch(new DateRange(startDate, endDate)));
        for (AbstractTxn txn : found) {
            if (accountIds.contains(txn.getAccount().getUUID())) targets.add(txn);
        }

        if (targets.isEmpty()) {
            throw new WriteException("No transactions in " + account.getFullAccountName() + " between "
                + DateUtil.encodeIsoDate(startDate) + " and " + DateUtil.encodeIsoDate(endDate) + ".");
        }
        return targets;
    }

    private static String payeeOf(AbstractTxn txn) {
        String payee = txn.getDescription();
        if ((payee == null || payee.isEmpty()) && txn.getParentTxn() != null) {
            payee = txn.getParentTxn().getDescription();
        }
        return payee == null ? "" : payee;
    }
}
