package com.moneydance.modules.features.mcpserver.tools;

import com.infinitekind.moneydance.model.Account;
import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.CurrencyType;
import com.infinitekind.moneydance.model.ParentTxn;
import com.infinitekind.moneydance.model.Reminder;
import com.infinitekind.moneydance.model.SplitTxn;
import com.moneydance.apps.md.controller.FeatureModuleContext;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.utils.AccountHelper;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;
import com.moneydance.modules.features.mcpserver.utils.PageWindow;

import java.util.List;
import java.util.Set;

/**
 * Implementation of the 'get_reminders' tool.
 */
public class GetRemindersTool implements McpTool {

    private static final int DEFAULT_LIMIT = 500;
    private static final int MAX_LIMIT = 2000;

    /** Enough lookahead to find the next occurrence of any Moneydance repeat rule, including yearly. */
    static final int MAX_LOOKAHEAD_DAYS = 400;

    @Override
    public String getName() {
        return "get_reminders";
    }

    @Override
    public String getDescription() {
        return "Lists scheduled reminders (bills, transfers and notes), including ones that have never been "
            + "committed, are scheduled in the future, or have stopped. Returns the full recurrence rule rather "
            + "than a label, the next due date, the last committed date, auto-commit settings, and the "
            + "transaction template with its splits. Moneydance has no pause flag: a reminder that has stopped "
            + "is one with an end_date in the past, reported as is_active=false.";
    }

    @Override
    public String getInputSchema() {
        return "{" +
                "\"type\":\"object\"," +
                "\"properties\":{" +
                "\"as_of_date\":{\"type\":\"string\",\"description\":\"ISO date (YYYY-MM-DD) the next due date is calculated from. Defaults to today.\"}," +
                "\"account_id\":{\"type\":\"string\",\"description\":\"Only reminders whose transaction template touches this account or one of its children.\"}," +
                "\"include_notes\":{\"type\":\"boolean\",\"description\":\"Include note-only reminders (no transaction). Defaults to true.\"}," +
                "\"include_ended\":{\"type\":\"boolean\",\"description\":\"Include reminders whose end_date has passed. Defaults to true.\"}," +
                "\"limit\":{\"type\":\"integer\",\"description\":\"Maximum reminders to return. Defaults to " + DEFAULT_LIMIT + ", capped at " + MAX_LIMIT + ".\"}," +
                "\"offset\":{\"type\":\"integer\",\"description\":\"Zero-based index of the first reminder to return. Defaults to 0.\"}" +
                "}," +
                "\"description\":\"Returns {reminders, total_count, returned, offset, limit, has_more, truncated}. Each reminder has: id, name, memo, reminder_type (transaction|note), is_active, start_date, end_date, next_due_date, days_until_due, last_committed_date, auto_commit, auto_commit_days, frequency (structured rule plus raw stored values), payee, account, account_id, total_amount, currency and splits.\"" +
                "}";
    }

    @Override
    public String execute(String paramsJson, FeatureModuleContext ctx) {
        if (ctx == null) return errorResponse("Moneydance context not available");
        AccountBook book = ctx.getCurrentAccountBook();
        if (book == null) return errorResponse("No data file open");

        String isoDate = JsonParser.getString(paramsJson, "as_of_date");
        int asOfDate = isoDate != null ? DateUtil.decodeIsoDate(isoDate) : DateUtil.getToday();
        if (asOfDate <= 0) return errorResponse("Invalid as_of_date: " + isoDate);

        boolean includeNotes = boolParam(paramsJson, "include_notes", true);
        boolean includeEnded = boolParam(paramsJson, "include_ended", true);
        String accountId = JsonParser.getString(paramsJson, "account_id");

        Set<String> accountIds = null;
        if (accountId != null) {
            Account target = book.getAccountByUUID(accountId);
            accountIds = target != null
                ? AccountHelper.getAccountAndDescendants(target)
                : Set.of(accountId);
        }

        PageWindow page = PageWindow.fromParams(paramsJson, DEFAULT_LIMIT, MAX_LIMIT);

        JsonArrayBuilder reminders = new JsonArrayBuilder();
        int matched = 0;

        List<Reminder> all = book.getReminders().getAllReminders();
        for (Reminder reminder : all) {
            if (reminder == null) continue;
            if (!includeNotes && isNote(reminder)) continue;
            if (!includeEnded && !isActive(reminder, asOfDate)) continue;
            if (accountIds != null && !touchesAccount(reminder, accountIds)) continue;

            if (page.includes(matched)) {
                reminders.addObject(reminderToJson(reminder, asOfDate));
            }
            matched++;
        }

        String payload = new JsonObjectBuilder()
            .putArray("reminders", reminders)
            .put("total_count", matched)
            .put("returned", reminders.size())
            .put("offset", page.offset)
            .put("limit", page.limit)
            .put("has_more", page.hasMore(matched))
            .put("truncated", page.hasMore(matched))
            .put("as_of_date", DateUtil.encodeIsoDate(asOfDate))
            .build();

        return textResponse(payload);
    }

    /**
     * Converts a single reminder to JSON.
     * Extracted for unit testing without a FeatureModuleContext.
     */
    public JsonObjectBuilder reminderToJson(Reminder reminder, int asOfDate) {
        int endDate = reminder.getLastDateInt();
        int acknowledged = reminder.getDateAcknowledgedInt();
        int autoCommitDays = reminder.getAutoCommitDays();

        JsonObjectBuilder obj = new JsonObjectBuilder()
            .put("id", reminder.getUUID())
            .put("legacy_id", reminder.getId())
            .put("name", reminder.getDescription())
            .put("reminder_type", isNote(reminder) ? "note" : "transaction")
            .put("is_active", isActive(reminder, asOfDate))
            .put("start_date", DateUtil.encodeIsoDate(reminder.getInitialDateInt()))
            .put("auto_commit", autoCommitDays > 0)
            .put("auto_commit_days", autoCommitDays);

        String memo = reminder.getMemo();
        if (memo != null && !memo.trim().isEmpty()) obj.put("memo", memo);
        if (endDate > 0) obj.put("end_date", DateUtil.encodeIsoDate(endDate));
        if (acknowledged > 0) obj.put("last_committed_date", DateUtil.encodeIsoDate(acknowledged));
        if (reminder.isLoanReminder()) obj.put("is_loan_reminder", true);

        int nextDue = nextOccurrence(reminder, asOfDate);
        if (nextDue > 0) {
            obj.put("next_due_date", DateUtil.encodeIsoDate(nextDue));
            obj.put("days_until_due", DateUtil.daysBetween(asOfDate, nextDue));
        }

        obj.putObject("frequency", ReminderFormatter.frequencyToJson(
            reminder.getRepeatDaily(),
            reminder.getRepeatWeeklyModifier(),
            reminder.getRepeatWeeklyDays(),
            reminder.getRepeatMonthlyModifier(),
            reminder.getRepeatMonthly(),
            reminder.getRepeatYearly(),
            reminder.getInitialDateInt()));

        addTransactionTemplate(obj, reminder);
        return obj;
    }

    /**
     * The next date this reminder falls due on or after the given date,
     * or 0 if it has none left.
     *
     * Moneydance's own {@code getNextOccurance} anchors on the reminder's start
     * date rather than on a date the caller supplies, so occurrences are walked
     * here instead. A year and a bit of lookahead covers every repeat mode
     * Moneydance can express, the longest being yearly.
     */
    public static int nextOccurrence(Reminder reminder, int fromDate) {
        int endDate = reminder.getLastDateInt();
        int start = Math.max(fromDate, reminder.getInitialDateInt());
        if (endDate > 0 && start > endDate) return 0;

        java.util.Calendar cursor = DateUtil.toLocalCalendar(start);
        if (cursor == null) return 0;

        for (int day = 0; day <= MAX_LOOKAHEAD_DAYS; day++) {
            int date = DateUtil.toDateInt(cursor);
            if (endDate > 0 && date > endDate) return 0;
            try {
                if (reminder.occursOnDate(cursor)) return date;
            } catch (Exception e) {
                return 0;
            }
            cursor.add(java.util.Calendar.DAY_OF_MONTH, 1);
        }
        return 0;
    }

    private void addTransactionTemplate(JsonObjectBuilder obj, Reminder reminder) {
        ParentTxn txn = reminder.getTransaction();
        if (txn == null) return;

        Account account = txn.getAccount();
        CurrencyType currency = account != null ? account.getCurrencyType() : null;

        obj.put("payee", txn.getDescription());
        if (account != null) {
            obj.put("account", account.getFullAccountName());
            obj.put("account_id", account.getUUID());
        }
        obj.put("total_amount", CurrencyFormatter.toDecimal(txn.getValue(), currency));
        if (currency != null) obj.put("currency", currency.getIDString());

        String txnMemo = txn.getMemo();
        if (txnMemo != null && !txnMemo.trim().isEmpty()) obj.put("transaction_memo", txnMemo);

        String checkNumber = txn.getCheckNumber();
        if (checkNumber != null && !checkNumber.trim().isEmpty()) obj.put("cheque_number", checkNumber);

        JsonArrayBuilder splits = new JsonArrayBuilder();
        for (int i = 0; i < txn.getSplitCount(); i++) {
            SplitTxn split = txn.getSplit(i);
            Account category = split.getAccount();
            JsonObjectBuilder splitObj = new JsonObjectBuilder()
                .put("amount", CurrencyFormatter.toDecimal(split.getValue(),
                    category != null ? category.getCurrencyType() : currency));
            if (category != null) {
                splitObj.put("category", category.getFullAccountName());
                splitObj.put("category_id", category.getUUID());
            }
            String splitMemo = split.getDescription();
            if (splitMemo != null && !splitMemo.trim().isEmpty()) splitObj.put("memo", splitMemo);
            splits.addObject(splitObj);
        }
        if (splits.size() > 0) obj.putArray("splits", splits);
    }

    private boolean touchesAccount(Reminder reminder, Set<String> accountIds) {
        ParentTxn txn = reminder.getTransaction();
        if (txn == null) return false;

        Account account = txn.getAccount();
        if (account != null && accountIds.contains(account.getUUID())) return true;

        for (int i = 0; i < txn.getSplitCount(); i++) {
            Account category = txn.getSplit(i).getAccount();
            if (category != null && accountIds.contains(category.getUUID())) return true;
        }
        return false;
    }

    private static boolean isNote(Reminder reminder) {
        return reminder.getReminderType() == Reminder.Type.NOTE;
    }

    private static boolean isActive(Reminder reminder, int asOfDate) {
        int endDate = reminder.getLastDateInt();
        return endDate <= 0 || endDate >= asOfDate;
    }

    private static boolean boolParam(String paramsJson, String key, boolean fallback) {
        String raw = JsonParser.getString(paramsJson, key);
        return raw == null ? fallback : Boolean.parseBoolean(raw);
    }
}
