package com.moneydance.modules.features.mcpserver.tools;

import com.infinitekind.moneydance.model.Account;
import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.CurrencyType;
import com.infinitekind.moneydance.model.ParentTxn;
import com.infinitekind.moneydance.model.Reminder;
import com.moneydance.apps.md.controller.FeatureModuleContext;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.utils.AccountHelper;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Implementation of the 'get_reminders_projection' tool.
 *
 * Answers what the reminders are going to post over a window without committing
 * anything. Nothing here writes to the data file.
 */
public class GetRemindersProjectionTool implements McpTool {

    /** Longest window that can be projected, to keep a single call bounded. */
    static final int MAX_WINDOW_DAYS = 730;

    private static final int DEFAULT_WINDOW_DAYS = 90;

    @Override
    public String getName() {
        return "get_reminders_projection";
    }

    @Override
    public String getDescription() {
        return "Projects what the scheduled reminders will post over a date window, without committing anything. "
            + "Returns one row per occurrence with its date, amount and account, plus totals per account, so "
            + "upcoming outgoings can be compared against current balances. Occurrences that have already been "
            + "committed or skipped are marked, and excluded unless asked for.";
    }

    @Override
    public String getInputSchema() {
        return "{" +
                "\"type\":\"object\"," +
                "\"properties\":{" +
                "\"start_date\":{\"type\":\"string\",\"description\":\"ISO date (YYYY-MM-DD). Defaults to today.\"}," +
                "\"end_date\":{\"type\":\"string\",\"description\":\"ISO date (YYYY-MM-DD). Defaults to " + DEFAULT_WINDOW_DAYS + " days after the start date. The window is capped at " + MAX_WINDOW_DAYS + " days.\"}," +
                "\"account_id\":{\"type\":\"string\",\"description\":\"Only reminders whose transaction template touches this account or one of its children.\"}," +
                "\"include_notes\":{\"type\":\"boolean\",\"description\":\"Include note-only reminders, which post nothing. Defaults to false.\"}," +
                "\"include_committed\":{\"type\":\"boolean\",\"description\":\"Include occurrences already committed or skipped. Defaults to false.\"}" +
                "}," +
                "\"description\":\"Returns {occurrences, totals_by_account, occurrence_count, start_date, end_date}. Each occurrence has: date, reminder_id, name, reminder_type, payee, account, account_id, amount, currency, auto_commit, already_committed.\"" +
                "}";
    }

    @Override
    public String execute(String paramsJson, FeatureModuleContext ctx) {
        if (ctx == null) return errorResponse("Moneydance context not available");
        AccountBook book = ctx.getCurrentAccountBook();
        if (book == null) return errorResponse("No data file open");

        String startParam = JsonParser.getString(paramsJson, "start_date");
        int startDate = startParam != null ? DateUtil.decodeIsoDate(startParam) : DateUtil.getToday();
        if (startDate <= 0) return errorResponse("Invalid start_date: " + startParam);

        String endParam = JsonParser.getString(paramsJson, "end_date");
        int endDate = endParam != null ? DateUtil.decodeIsoDate(endParam) : DateUtil.addDays(startDate, DEFAULT_WINDOW_DAYS);
        if (endDate <= 0) return errorResponse("Invalid end_date: " + endParam);

        int windowDays = DateUtil.daysBetween(startDate, endDate);
        if (windowDays > MAX_WINDOW_DAYS) {
            return errorResponse("Window of " + windowDays + " days is longer than the "
                + MAX_WINDOW_DAYS + " day maximum. Narrow the date range.");
        }

        boolean includeNotes = boolParam(paramsJson, "include_notes", false);
        boolean includeCommitted = boolParam(paramsJson, "include_committed", false);

        String accountId = JsonParser.getString(paramsJson, "account_id");
        Set<String> accountIds = null;
        if (accountId != null) {
            Account target = book.getAccountByUUID(accountId);
            accountIds = target != null ? AccountHelper.getAccountAndDescendants(target) : Set.of(accountId);
        }

        List<JsonObjectBuilder> rows = new ArrayList<>();
        List<Integer> rowDates = new ArrayList<>();
        Map<String, long[]> totals = new LinkedHashMap<>();
        Map<String, String> accountNames = new LinkedHashMap<>();
        Map<String, CurrencyType> accountCurrencies = new LinkedHashMap<>();

        for (Reminder reminder : book.getReminders().getAllReminders()) {
            if (reminder == null) continue;
            boolean isNote = reminder.getReminderType() == Reminder.Type.NOTE;
            if (isNote && !includeNotes) continue;

            ParentTxn template = reminder.getTransaction();
            Account account = template != null ? template.getAccount() : null;
            if (accountIds != null && (account == null || !accountIds.contains(account.getUUID()))) continue;

            for (int date : occurrencesBetween(reminder, startDate, endDate)) {
                boolean committed = hasBeenCommitted(reminder, date);
                if (committed && !includeCommitted) continue;

                JsonObjectBuilder row = new JsonObjectBuilder()
                    .put("date", DateUtil.encodeIsoDate(date))
                    .put("reminder_id", reminder.getUUID())
                    .put("name", reminder.getDescription())
                    .put("reminder_type", isNote ? "note" : "transaction")
                    .put("auto_commit", reminder.getAutoCommitDays() > 0)
                    .put("already_committed", committed);

                if (template != null) {
                    row.put("payee", template.getDescription());
                    long amount = template.getValue();
                    if (account != null) {
                        CurrencyType currency = account.getCurrencyType();
                        row.put("account", account.getFullAccountName())
                           .put("account_id", account.getUUID())
                           .put("amount", CurrencyFormatter.toDecimal(amount, currency));
                        if (currency != null) row.put("currency", currency.getIDString());

                        totals.computeIfAbsent(account.getUUID(), k -> new long[1])[0] += amount;
                        accountNames.putIfAbsent(account.getUUID(), account.getFullAccountName());
                        accountCurrencies.putIfAbsent(account.getUUID(), currency);
                    }
                }

                rows.add(row);
                rowDates.add(date);
            }
        }

        JsonArrayBuilder occurrences = new JsonArrayBuilder();
        for (Integer index : sortedByDate(rowDates)) {
            occurrences.addObject(rows.get(index));
        }

        JsonArrayBuilder totalsArray = new JsonArrayBuilder();
        for (Map.Entry<String, long[]> entry : totals.entrySet()) {
            CurrencyType currency = accountCurrencies.get(entry.getKey());
            JsonObjectBuilder total = new JsonObjectBuilder()
                .put("account_id", entry.getKey())
                .put("account", accountNames.get(entry.getKey()))
                .put("total_amount", CurrencyFormatter.toDecimal(entry.getValue()[0], currency));
            if (currency != null) total.put("currency", currency.getIDString());
            totalsArray.addObject(total);
        }

        String payload = new JsonObjectBuilder()
            .putArray("occurrences", occurrences)
            .putArray("totals_by_account", totalsArray)
            .put("occurrence_count", occurrences.size())
            .put("start_date", DateUtil.encodeIsoDate(startDate))
            .put("end_date", DateUtil.encodeIsoDate(endDate))
            .build();

        return textResponse(payload);
    }

    /**
     * Every date in [startDate, endDate] on which the reminder falls due.
     * Both ends are inclusive.
     */
    public static List<Integer> occurrencesBetween(Reminder reminder, int startDate, int endDate) {
        List<Integer> dates = new ArrayList<>();
        int start = Math.max(startDate, reminder.getInitialDateInt());
        int end = endDate;

        int reminderEnd = reminder.getLastDateInt();
        if (reminderEnd > 0 && reminderEnd < end) end = reminderEnd;
        if (start > end) return dates;

        Calendar cursor = DateUtil.toLocalCalendar(start);
        if (cursor == null) return dates;

        for (int day = 0; day <= MAX_WINDOW_DAYS; day++) {
            int date = DateUtil.toDateInt(cursor);
            if (date > end) break;
            try {
                if (reminder.occursOnDate(cursor)) dates.add(date);
            } catch (Exception e) {
                break;
            }
            cursor.add(Calendar.DAY_OF_MONTH, 1);
        }
        return dates;
    }

    private static boolean hasBeenCommitted(Reminder reminder, int date) {
        try {
            return reminder.hasBeenAcknowledgedInt(date);
        } catch (Exception e) {
            return reminder.getDateAcknowledgedInt() >= date;
        }
    }

    /** Indexes of the given dates in ascending date order, ties keeping their original order. */
    private static List<Integer> sortedByDate(List<Integer> dates) {
        List<Integer> indexes = new ArrayList<>(dates.size());
        for (int i = 0; i < dates.size(); i++) indexes.add(i);
        indexes.sort((a, b) -> Integer.compare(dates.get(a), dates.get(b)));
        return indexes;
    }

    private static boolean boolParam(String paramsJson, String key, boolean fallback) {
        String raw = JsonParser.getString(paramsJson, key);
        return raw == null ? fallback : Boolean.parseBoolean(raw);
    }
}
