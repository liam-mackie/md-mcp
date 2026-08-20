package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.AbstractTxn;
import com.infinitekind.moneydance.model.Account;
import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.CurrencyType;
import com.infinitekind.moneydance.model.CurrencyUtil;
import com.infinitekind.moneydance.model.ParentTxn;
import com.infinitekind.moneydance.model.SplitTxn;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.tools.GetTransactionsTool;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;
import com.moneydance.modules.features.mcpserver.utils.MoneyParser;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns a checked {@link TransactionRequest} into Moneydance objects.
 *
 * Sign convention: a request states amounts as their effect on the account being
 * posted to. Moneydance wants the opposite for the parent side — makeSplitTxn's
 * parentAmount has a negative effect on the parent account — so the amounts are
 * negated on the way in, and the split side is converted if the category keeps a
 * different currency.
 */
public final class TransactionBuilder {

    /** Parameter carrying the caller's own id for a transaction, used to make writes idempotent. */
    public static final String PARAM_EXTERNAL_ID = "mcp.external_id";

    private TransactionBuilder() {
    }

    public static Account requireAccount(AccountBook book, String uuid, String what) throws WriteException {
        Account account = book.getAccountByUUID(uuid);
        if (account == null) {
            throw new WriteException("No " + what + " with id " + uuid
                + ". Use get_accounts or get_categories to find the right id.");
        }
        return account;
    }

    public static int decimalPlacesOf(Account account) {
        CurrencyType currency = account.getCurrencyType();
        return currency == null ? 2 : currency.getDecimalPlaces();
    }

    /**
     * Every external id already recorded against an account, mapped to the
     * transaction that carries it, so a repeated write can be spotted before it
     * doubles the register.
     */
    public static Map<String, String> externalIdsIn(AccountBook book, Account account) {
        Map<String, String> ids = new HashMap<>();
        for (AbstractTxn txn : book.getTransactionSet().getTxnsForAccount(account)) {
            String id = txn.getParameter(PARAM_EXTERNAL_ID, null);
            if (id != null && !id.trim().isEmpty()) ids.putIfAbsent(id.trim(), txn.getUUID());
        }
        return ids;
    }

    /**
     * Builds the transaction and adds it to the book. Must run on the Swing thread.
     */
    public static ParentTxn create(AccountBook book, TransactionRequest request, Account account)
            throws WriteException {
        ParentTxn parent = buildTxn(book, request, account);
        book.getTransactionSet().addNewTxn(parent);
        return parent;
    }

    /**
     * Builds a transaction without putting it in the register. Used for reminder
     * templates, which live inside the reminder rather than in the ledger.
     */
    public static ParentTxn buildTxn(AccountBook book, TransactionRequest request, Account account)
            throws WriteException {
        ParentTxn parent = ParentTxn.makeParentTxn(book, request.dateInt, request.dateInt,
            System.currentTimeMillis(), request.chequeNumber == null ? "" : request.chequeNumber,
            account, request.payee, request.memo == null ? "" : request.memo, -1L, request.status);

        for (TransactionRequest.SplitRequest split : request.splits) {
            Account category = requireAccount(book, split.categoryId, "category or account");
            long parentAmount = -split.amountMinor;
            long splitAmount = splitAmountFor(split, parentAmount, account, category, request.dateInt);

            SplitTxn splitTxn = SplitTxn.makeSplitTxn(parent, parentAmount, splitAmount, 1.0, category,
                split.memo == null ? "" : split.memo, -1L, request.status);
            if (!split.tags.isEmpty()) splitTxn.setKeywords(split.tags);
            parent.addSplit(splitTxn);
        }

        if (request.externalId != null) parent.setParameter(PARAM_EXTERNAL_ID, request.externalId);
        if (!request.tags.isEmpty()) parent.setKeywords(request.tags);

        return parent;
    }

    private static long splitAmountFor(TransactionRequest.SplitRequest split, long parentAmount,
                                       Account account, Account category, int dateInt) throws WriteException {
        if (split.categoryAmountText != null) {
            try {
                return MoneyParser.toMinorUnits(split.categoryAmountText, decimalPlacesOf(category));
            } catch (IllegalArgumentException e) {
                throw new WriteException("Could not read category_amount: " + e.getMessage());
            }
        }

        CurrencyType from = account.getCurrencyType();
        CurrencyType to = category.getCurrencyType();
        if (from == null || to == null || from.equals(to)) return parentAmount;
        return CurrencyUtil.convertValue(parentAmount, from, to, dateInt);
    }

    /**
     * Replaces a transaction's split lines with new ones. Must run on the Swing thread.
     */
    public static void replaceSplits(AccountBook book, ParentTxn parent, Account account,
                                     List<TransactionRequest.SplitRequest> splits, byte status, int dateInt)
            throws WriteException {
        for (int i = parent.getSplitCount() - 1; i >= 0; i--) {
            parent.removeSplit(i);
        }
        for (TransactionRequest.SplitRequest split : splits) {
            Account category = requireAccount(book, split.categoryId, "category or account");
            long parentAmount = -split.amountMinor;
            long splitAmount = splitAmountFor(split, parentAmount, account, category, dateInt);
            SplitTxn splitTxn = SplitTxn.makeSplitTxn(parent, parentAmount, splitAmount, 1.0, category,
                split.memo == null ? "" : split.memo, -1L, status);
            if (!split.tags.isEmpty()) splitTxn.setKeywords(split.tags);
            parent.addSplit(splitTxn);
        }
    }

    /**
     * Describes what the transaction would do, for the preview. Deterministic:
     * the same request against the same book always renders identically, which is
     * what a confirmation token is checked against.
     */
    public static JsonObjectBuilder describeCreate(AccountBook book, TransactionRequest request, Account account) {
        int places = decimalPlacesOf(account);
        JsonObjectBuilder change = new JsonObjectBuilder()
            .put("action", "create")
            .put("account", account.getFullAccountName())
            .put("account_id", account.getUUID())
            .put("date", DateUtil.encodeIsoDate(request.dateInt))
            .put("payee", request.payee)
            .put("amount", MoneyParser.format(request.amountMinor, places))
            .put("status", GetTransactionsTool.statusName(request.status));

        CurrencyType currency = account.getCurrencyType();
        if (currency != null) change.put("currency", currency.getIDString());
        if (request.memo != null) change.put("memo", request.memo);
        if (request.chequeNumber != null) change.put("cheque_number", request.chequeNumber);
        if (request.externalId != null) change.put("external_id", request.externalId);
        if (!request.tags.isEmpty()) {
            JsonArrayBuilder tags = new JsonArrayBuilder();
            for (String tag : request.tags) tags.add(tag);
            change.putArray("tags", tags);
        }

        JsonArrayBuilder splits = new JsonArrayBuilder();
        StringBuilder ledger = new StringBuilder(account.getFullAccountName())
            .append(' ').append(MoneyParser.format(request.amountMinor, places));

        for (TransactionRequest.SplitRequest split : request.splits) {
            Account category = book.getAccountByUUID(split.categoryId);
            String categoryName = category != null ? category.getFullAccountName() : split.categoryId;
            JsonObjectBuilder splitObj = new JsonObjectBuilder()
                .put("category", categoryName)
                .put("category_id", split.categoryId)
                .put("amount", MoneyParser.format(split.amountMinor, places));
            if (split.memo != null) splitObj.put("memo", split.memo);
            splits.addObject(splitObj);

            ledger.append(", ").append(categoryName).append(' ')
                  .append(MoneyParser.format(-split.amountMinor, places));
        }
        change.putArray("splits", splits);
        change.put("ledger", ledger.toString());
        return change;
    }

    /**
     * Applies a batch that has already been checked, as one undoable action.
     *
     * @return the ids of the transactions created, in the order given
     */
    public static List<ParentTxn> createAll(AccountBook book, List<TransactionRequest> requests,
                                            List<Account> accounts) throws WriteException {
        // Everything is built before anything is added, so a batch that turns out
        // to be unbuildable leaves the register untouched rather than half done.
        java.util.List<ParentTxn> built = new java.util.ArrayList<>();
        for (int i = 0; i < requests.size(); i++) {
            built.add(buildTxn(book, requests.get(i), accounts.get(i)));
        }

        for (ParentTxn txn : built) {
            book.getTransactionSet().addNewTxn(txn);
        }
        UndoScope.recordCreations(book, built);
        return built;
    }
}
