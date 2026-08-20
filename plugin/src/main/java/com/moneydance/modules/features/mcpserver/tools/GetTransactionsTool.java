package com.moneydance.modules.features.mcpserver.tools;

import com.moneydance.apps.md.controller.FeatureModuleContext;
import com.infinitekind.moneydance.model.*;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.utils.AccountHelper;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;
import com.moneydance.modules.features.mcpserver.utils.PageWindow;
import com.moneydance.modules.features.mcpserver.utils.PagedResult;

import java.util.ArrayList;
import java.util.List;

/**
 * Implementation of the 'get_transactions' tool.
 */
public class GetTransactionsTool implements McpTool {

    private static final int DEFAULT_LIMIT = 5000;
    private static final int MAX_LIMIT = 5000;

    /**
     * Parameter Moneydance writes on a transaction when it is marked cleared during
     * a reconcile; see AbstractTxn.TAG_RECON_DATE.
     */
    private static final String PARAM_RECONCILED_DATE = "rec_dt";
    private static final String PARAM_RECONCILED_AS_OF = "rec_asof";

    /**
     * A syncable item's own id lives under this parameter, so writing it sets the
     * transaction's UUID. Moneydance uses that to give an auto-committed reminder
     * transaction a deterministic id and thereby refuse to post one twice.
     */
    public static final String PARAM_ID = "id";

    /**
     * Parameter this plugin stamps on transactions it posts from a reminder.
     * Moneydance itself records no link from a committed transaction back to the
     * reminder that produced it, so this is only present on rows the MCP server wrote.
     */
    public static final String PARAM_REMINDER_ID = "mcp.reminder_id";

    @Override
    public String getName() {
        return "get_transactions";
    }

    @Override
    public String getDescription() {
        return "Queries historical transactions across accounts with optional filtering, returned oldest first "
            + "in pages. Includes splits, tags, clearing status, reconcile date, entry timestamp, and the "
            + "provenance fields source (downloaded|reminder|manual) and fitid. A reminder that Moneydance "
            + "auto-commits gives its transaction a deterministic id, so those report created_by_reminder_id and "
            + "reminder_occurrence_date; a reminder committed by hand from the notification window leaves no "
            + "trace, so the absence of those fields does not prove a person typed it.";
    }

    @Override
    public String getInputSchema() {
        return "{" +
                "\"type\":\"object\"," +
                "\"properties\":{" +
                "\"start_date\":{\"type\":\"string\",\"description\":\"ISO date (YYYY-MM-DD)\"}," +
                "\"end_date\":{\"type\":\"string\",\"description\":\"ISO date (YYYY-MM-DD)\"}," +
                "\"account_id\":{\"type\":\"string\",\"description\":\"Optional account UUID\"}," +
                "\"category_id\":{\"type\":\"string\",\"description\":\"Optional category UUID\"}," +
                "\"payee_match\":{\"type\":\"string\",\"description\":\"Optional substring match for payee\"}," +
                "\"limit\":{\"type\":\"integer\",\"description\":\"Maximum transactions to return. Defaults to " + DEFAULT_LIMIT + ", capped at " + MAX_LIMIT + ".\"}," +
                "\"offset\":{\"type\":\"integer\",\"description\":\"Zero-based index of the first transaction to return. Defaults to 0.\"}" +
                "}," +
                "\"required\":[\"start_date\",\"end_date\"]," +
                "\"description\":\"Returns {transactions, total_count, returned, offset, limit, has_more, truncated}. total_count is the number of matches in the whole ledger, not just this page. Each transaction has: id, date, amount, payee, memo, account, account_id, category, category_id, status (Uncleared, Reconciling, Cleared), tags, splits, cheque_number, date_entered, reconciled_date, source, fitid, created_by_reminder_id, reminder_occurrence_date.\"" +
                "}";
    }

    @Override
    public String execute(String paramsJson, FeatureModuleContext ctx) {
        if (ctx == null) return errorResponse("No Moneydance context");
        AccountBook book = ctx.getCurrentAccountBook();
        if (book == null) return errorResponse("No data file open");

        int startDate = DateUtil.decodeIsoDate(JsonParser.getString(paramsJson, "start_date"));
        int endDate = DateUtil.decodeIsoDate(JsonParser.getString(paramsJson, "end_date"));
        String accountId = JsonParser.getString(paramsJson, "account_id");
        String categoryId = JsonParser.getString(paramsJson, "category_id");
        String payeeMatch = JsonParser.getString(paramsJson, "payee_match");
        if (payeeMatch != null) payeeMatch = payeeMatch.toLowerCase();

        // If accountId is provided, get all its descendants to include in the filter
        java.util.Set<String> accountIds = null;
        if (accountId != null) {
            Account targetAcct = book.getAccountByUUID(accountId);
            if (targetAcct != null) {
                accountIds = AccountHelper.getAccountAndDescendants(targetAcct);
            } else {
                // If ID is invalid, only match the ID itself (which will likely result in 0 matches)
                accountIds = new java.util.HashSet<>();
                accountIds.add(accountId);
            }
        }

        PageWindow page = PageWindow.fromParams(paramsJson, DEFAULT_LIMIT, MAX_LIMIT);

        DateRange range = new DateRange(startDate, endDate);
        TxnSearch search = TxnUtil.getSearch(range);

        TransactionSet txnSet = book.getTransactionSet();
        TxnSet txns = txnSet.getTransactions(search);

        List<AbstractTxn> matches = new ArrayList<>();
        for (AbstractTxn txn : txns) {
            if (matchesFilters(txn, accountIds, categoryId, payeeMatch)) {
                matches.add(txn);
            }
        }

        // Paging is only meaningful over a stable order, and chronological is the
        // order a ledger is read in.
        matches.sort(GetTransactionsTool::compareForPaging);

        JsonArrayBuilder txnsArray = new JsonArrayBuilder();
        for (int i = page.offset; i < matches.size() && !page.isPastWindow(i); i++) {
            txnsArray.addObject(txnToJson(matches.get(i)));
        }

        return textResponse(PagedResult.of("transactions", txnsArray, matches.size(), page).build());
    }

    private boolean matchesFilters(AbstractTxn txn, java.util.Set<String> accountIds,
                                   String categoryId, String payeeMatch) {
        if (accountIds != null && !accountIds.contains(txn.getAccount().getUUID())) {
            return false;
        }

        // Category filter usually applies to the 'other' side of a ParentTxn
        if (categoryId != null) {
            boolean matchesCategory = false;
            if (txn instanceof ParentTxn) {
                ParentTxn p = (ParentTxn) txn;
                for (int i = 0; i < p.getSplitCount(); i++) {
                    if (categoryId.equals(p.getSplit(i).getAccount().getUUID())) {
                        matchesCategory = true;
                        break;
                    }
                }
            } else if (txn instanceof SplitTxn) {
                if (categoryId.equals(((SplitTxn) txn).getParentTxn().getAccount().getUUID())) {
                    matchesCategory = true;
                }
            }
            if (!matchesCategory) return false;
        }

        if (payeeMatch != null) {
            String payee = payeeOf(txn);
            if (payee == null || !payee.toLowerCase().contains(payeeMatch)) return false;
        }
        return true;
    }

    /**
     * Converts a single transaction to JSON.
     * Extracted for unit testing without a FeatureModuleContext.
     */
    public JsonObjectBuilder txnToJson(AbstractTxn txn) {
        JsonObjectBuilder txnObj = new JsonObjectBuilder()
            .put("id", txn.getUUID())
            .put("date", DateUtil.encodeIsoDate(txn.getDateInt()))
            .put("amount", CurrencyFormatter.toDecimal(txn.getValue(), txn.getAccount().getCurrencyType()))
            .put("account", txn.getAccount().getFullAccountName())
            .put("account_id", txn.getAccount().getUUID())
            .put("status", statusName(txn.getStatus()))
            .put("source", sourceName(txn.wasDownloaded(), txn.getUUID()));

        // Tags
        java.util.List<String> keywords = txn.getKeywords();
        if (keywords != null && !keywords.isEmpty()) {
            JsonArrayBuilder tagArray = new JsonArrayBuilder();
            for (String kw : keywords) tagArray.add(kw);
            txnObj.putArray("tags", tagArray);
        }

        String checkNum = txn.getCheckNumber();
        if (checkNum != null && !checkNum.trim().isEmpty()) {
            txnObj.put("cheque_number", checkNum);
        }

        addAuditFields(txnObj, txn);

        if (txn instanceof ParentTxn) {
            ParentTxn p = (ParentTxn) txn;
            txnObj.put("payee", p.getDescription());
            txnObj.put("memo", p.getMemo());

            if (p.getSplitCount() > 0) {
                JsonArrayBuilder splitsArray = new JsonArrayBuilder();
                for (int i = 0; i < p.getSplitCount(); i++) {
                    SplitTxn split = p.getSplit(i);
                    splitsArray.addObject(new JsonObjectBuilder()
                        .put("category", split.getAccount().getFullAccountName())
                        .put("category_id", split.getAccount().getUUID())
                        .put("amount", CurrencyFormatter.toDecimal(split.getValue(), split.getAccount().getCurrencyType()))
                        .put("memo", split.getDescription()));
                }
                txnObj.putArray("splits", splitsArray);

                if (p.getSplitCount() == 1) {
                    txnObj.put("category", p.getSplit(0).getAccount().getFullAccountName());
                    txnObj.put("category_id", p.getSplit(0).getAccount().getUUID());
                } else {
                    txnObj.put("category", "-- Split --");
                }
            }
        } else if (txn instanceof SplitTxn) {
            SplitTxn sTxn = (SplitTxn) txn;
            txnObj.put("payee", sTxn.getParentTxn().getDescription());
            txnObj.put("memo", sTxn.getDescription());
            txnObj.put("category", sTxn.getParentTxn().getAccount().getFullAccountName());
            txnObj.put("category_id", sTxn.getParentTxn().getAccount().getUUID());
        }

        return txnObj;
    }

    /**
     * Adds the fields that answer "where did this row come from and when was it touched".
     */
    private void addAuditFields(JsonObjectBuilder txnObj, AbstractTxn txn) {
        long entered = txn.getDateEntered();
        if (entered > 0) txnObj.put("date_entered", DateUtil.encodeIsoDateTime(entered));

        long modified = txn.getSyncTimestamp();
        if (modified > 0) txnObj.put("last_modified", DateUtil.encodeIsoDateTime(modified));

        String reconciled = reconciledDate(txn.getParameter(PARAM_RECONCILED_DATE, null));
        if (reconciled != null) txnObj.put("reconciled_date", reconciled);

        String reconciledAsOf = reconciledDate(txn.getParameter(PARAM_RECONCILED_AS_OF, null));
        if (reconciledAsOf != null) txnObj.put("reconciled_as_of_date", reconciledAsOf);

        String fitid = txn.getFiTxnId(0);
        if (fitid != null && !fitid.trim().isEmpty()) txnObj.put("fitid", fitid);

        String fiId = txn.getFIID();
        if (fiId != null && !fiId.trim().isEmpty()) txnObj.put("fi_id", fiId);

        // Either Moneydance's own deterministic id, or the stamp this server writes
        // when it posts from a reminder.
        String reminderId = reminderIdFromTxnId(txn.getUUID());
        if (reminderId == null) {
            String stamped = txn.getParameter(PARAM_REMINDER_ID, null);
            if (stamped != null && !stamped.trim().isEmpty()) reminderId = stamped.trim();
        }
        if (reminderId != null) {
            txnObj.put("created_by_reminder_id", reminderId);
        }

        String occurrence = reminderOccurrenceFromTxnId(txn.getUUID());
        if (occurrence != null) txnObj.put("reminder_occurrence_date", occurrence);
    }

    /** Chronological, with stable tie-breaks so that offset paging is repeatable. */
    private static int compareForPaging(AbstractTxn a, AbstractTxn b) {
        int byDate = Integer.compare(a.getDateInt(), b.getDateInt());
        if (byDate != 0) return byDate;
        int byEntered = Long.compare(a.getDateEntered(), b.getDateEntered());
        if (byEntered != 0) return byEntered;
        return String.valueOf(a.getUUID()).compareTo(String.valueOf(b.getUUID()));
    }

    private static String payeeOf(AbstractTxn txn) {
        if (txn instanceof ParentTxn) return ((ParentTxn) txn).getDescription();
        if (txn instanceof SplitTxn) return ((SplitTxn) txn).getParentTxn().getDescription();
        return null;
    }

    /** Maps Moneydance's stored clearing status to the names used in the register. */
    public static String statusName(byte status) {
        if (status == AbstractTxn.STATUS_CLEARED) return "Cleared";
        if (status == AbstractTxn.STATUS_RECONCILING) return "Reconciling";
        return "Uncleared";
    }

    public static String sourceName(boolean wasDownloaded, String txnId) {
        if (wasDownloaded) return "downloaded";
        return reminderIdFromTxnId(txnId) != null ? "reminder" : "manual";
    }

    /**
     * The reminder that auto-committed this transaction, or null if none did.
     *
     * Moneydance commits a reminder by copying its template and stamping the copy
     * with a deterministic id — the reminder's UUID, a dot, and the occurrence
     * date — which doubles as its guard against posting the same occurrence twice.
     * Reminders committed by hand from the notification window get an ordinary
     * random id and leave no trace, so a null here does not prove a transaction
     * was typed by a person.
     */
    public static String reminderIdFromTxnId(String txnId) {
        return splitReminderTxnId(txnId, 0);
    }

    /** The occurrence date an auto-committed transaction was posted for, as an ISO date. */
    public static String reminderOccurrenceFromTxnId(String txnId) {
        String date = splitReminderTxnId(txnId, 1);
        return date == null ? null : DateUtil.encodeIsoDate(Integer.parseInt(date));
    }

    /** Builds an id the way Moneydance does, so a commit cannot post the same occurrence twice. */
    public static String txnIdForOccurrence(String reminderId, int occurrenceDate) {
        return reminderId + "." + occurrenceDate;
    }

    private static String splitReminderTxnId(String txnId, int part) {
        if (txnId == null) return null;

        int dot = txnId.indexOf('.');
        if (dot <= 0 || dot != txnId.lastIndexOf('.')) return null;

        String reminderId = txnId.substring(0, dot);
        String date = txnId.substring(dot + 1);
        if (date.length() != 8 || !date.chars().allMatch(Character::isDigit)) return null;

        int month = Integer.parseInt(date.substring(4, 6));
        int day = Integer.parseInt(date.substring(6, 8));
        if (month < 1 || month > 12 || day < 1 || day > 31) return null;

        return part == 0 ? reminderId : date;
    }

    /**
     * Normalises the reconcile date Moneydance stores as a free-form string.
     * Values that are plain YYYYMMDD dates become ISO dates; anything else is
     * returned untouched rather than guessed at.
     */
    public static String reconciledDate(String stored) {
        if (stored == null) return null;
        String trimmed = stored.trim();
        if (trimmed.isEmpty() || "0".equals(trimmed)) return null;

        if (trimmed.length() == 8 && trimmed.chars().allMatch(Character::isDigit)) {
            String iso = DateUtil.encodeIsoDate(Integer.parseInt(trimmed));
            if (!iso.isEmpty()) return iso;
        }
        return trimmed;
    }
}
