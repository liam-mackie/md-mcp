package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.Account;
import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.MoneydanceSyncableItem;
import com.infinitekind.moneydance.model.ParentTxn;
import com.infinitekind.moneydance.model.Reminder;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.tools.ReminderFormatter;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Implementation of the 'update_reminder' tool.
 */
public class UpdateReminderTool extends WriteTool {

    @Override
    public String getName() {
        return "update_reminder";
    }

    @Override
    public String getDescription() {
        return "Changes a scheduled reminder, leaving anything not mentioned alone. To stop a reminder without "
            + "deleting its history, set end_date to the last date it should fall due — Moneydance has no pause "
            + "flag. To change what it posts, give amount together with category_id or splits. Returns a preview "
            + "and changes nothing unless dry_run is false.";
    }

    @Override
    public String getInputSchema() {
        return "{\"type\":\"object\",\"properties\":{"
            + "\"id\":{\"type\":\"string\",\"description\":\"UUID of the reminder, as returned by get_reminders.\"},"
            + CreateReminderTool.REMINDER_PROPERTIES + "," + safetySchemaProperties()
            + "},\"required\":[\"id\"],"
            + "\"description\":\"Returns {applied, summary, id, updated_fields, backup}.\"}";
    }

    @Override
    @SuppressWarnings("unchecked")
    protected WritePlan plan(String paramsJson, AccountBook book) throws WriteException {
        Object parsed = JsonParser.parse(paramsJson);
        if (!(parsed instanceof Map)) throw new WriteException("Expected an object of fields to change");
        Map<String, Object> params = (Map<String, Object>) parsed;

        Reminder reminder = ReminderWriter.requireReminder(book, requiredString(paramsJson, "id"));

        JsonArrayBuilder changes = new JsonArrayBuilder();
        List<String> updatedFields = new ArrayList<>();
        List<Runnable> edits = new ArrayList<>();

        if (params.containsKey("name")) {
            String name = String.valueOf(params.get("name")).trim();
            if (name.isEmpty()) throw new WriteException("name cannot be empty");
            record(changes, updatedFields, "name", reminder.getDescription(), name);
            edits.add(() -> reminder.setDescription(name));
        }

        if (params.containsKey("memo")) {
            String memo = String.valueOf(params.get("memo"));
            record(changes, updatedFields, "memo", reminder.getMemo(), memo);
            edits.add(() -> reminder.setMemo(memo));
        }

        int startDate = reminder.getInitialDateInt();
        if (params.containsKey("start_date")) {
            int newStart = DateUtil.decodeIsoDate(TransactionRequest.text(params, "start_date"));
            if (newStart <= 0) throw new WriteException("start_date must be written as YYYY-MM-DD");
            record(changes, updatedFields, "start_date", DateUtil.encodeIsoDate(startDate),
                DateUtil.encodeIsoDate(newStart));
            startDate = newStart;
            final int applied = newStart;
            edits.add(() -> reminder.setInitialDateInt(applied));
        }

        if (params.containsKey("end_date")) {
            String endText = TransactionRequest.text(params, "end_date");
            int newEnd = (endText == null || endText.trim().isEmpty()) ? 0 : DateUtil.decodeIsoDate(endText.trim());
            if (endText != null && !endText.trim().isEmpty() && newEnd <= 0) {
                throw new WriteException("end_date must be written as YYYY-MM-DD, or left empty to remove it");
            }
            record(changes, updatedFields, "end_date", DateUtil.encodeIsoDate(reminder.getLastDateInt()),
                newEnd > 0 ? DateUtil.encodeIsoDate(newEnd) : "(none)");
            final int applied = newEnd;
            edits.add(() -> reminder.setLastDateInt(applied));
        }

        if (params.containsKey("auto_commit_days")) {
            int days;
            try {
                days = (int) Double.parseDouble(String.valueOf(params.get("auto_commit_days")).trim());
            } catch (NumberFormatException e) {
                throw new WriteException("auto_commit_days must be a whole number of days");
            }
            if (days < 0) throw new WriteException("auto_commit_days cannot be negative");
            record(changes, updatedFields, "auto_commit_days",
                String.valueOf(reminder.getAutoCommitDays()), String.valueOf(days));
            edits.add(() -> reminder.setAutoCommitDays(days));
        }

        if (params.containsKey("frequency")) {
            Object rawFrequency = params.get("frequency");
            if (!(rawFrequency instanceof Map)) throw new WriteException("frequency must be an object");
            ReminderFrequency frequency = ReminderFrequency.parse((Map<String, Object>) rawFrequency);
            record(changes, updatedFields, "frequency",
                ReminderWriter.describeFrequency(currentFrequencyOf(reminder), reminder.getInitialDateInt()),
                ReminderWriter.describeFrequency(frequency, startDate));
            edits.add(() -> ReminderWriter.applyFrequency(reminder, frequency));
        }

        TransactionRequest template = templateOf(params, reminder, book, startDate, changes, updatedFields);
        boolean stampReminderId = boolParam(paramsJson, "stamp_reminder_id", true);

        if (updatedFields.isEmpty()) {
            throw new WriteException("Nothing to change. Pass at least one of name, memo, start_date, end_date, "
                + "frequency, auto_commit_days, or amount with category_id or splits.");
        }

        final TransactionRequest finalTemplate = template;
        String summary = "Update reminder \"" + reminder.getDescription() + "\" ("
            + String.join(", ", updatedFields) + ")";

        return new WritePlan(summary, changes, false, progress -> {
            MoneydanceSyncableItem before = UndoScope.snapshot(reminder);
            for (Runnable edit : edits) edit.run();

            if (finalTemplate != null) {
                Account account = book.getAccountByUUID(finalTemplate.accountId);
                ParentTxn txn = ReminderWriter.buildTemplate(book, finalTemplate, account,
                    reminder.getUUID(), stampReminderId);
                reminder.setTransaction(txn);
            }

            // The reminder has changed in memory: every reader sees it from here on,
            // so anything that fails after this point is a reporting problem, not a
            // failed write.
            progress.mark();
            boolean persisted = syncQuietly(reminder);
            UndoScope.recordModification(book, before, reminder);

            JsonArrayBuilder fields = new JsonArrayBuilder();
            for (String field : updatedFields) fields.add(field);
            JsonObjectBuilder result = new JsonObjectBuilder()
                .put("id", reminder.getUUID())
                .putArray("updated_fields", fields)
                .put("next_due_date", DateUtil.encodeIsoDate(
                    com.moneydance.modules.features.mcpserver.tools.GetRemindersTool
                        .nextOccurrence(reminder, DateUtil.getToday())));
            notePersistenceFailure(result, persisted);
            return result;
        });
    }

    private TransactionRequest templateOf(Map<String, Object> params, Reminder reminder, AccountBook book,
                                          int startDate, JsonArrayBuilder changes, List<String> updatedFields)
            throws WriteException {
        if (!ReminderWriter.hasTemplateFields(params)) return null;

        if (reminder.getReminderType() == Reminder.Type.NOTE) {
            throw new WriteException("This is a note reminder, so it has nothing to post. Create a transaction "
                + "reminder instead.");
        }
        if (!params.containsKey("amount")) {
            throw new WriteException("Changing what a reminder posts needs the amount as well, so the split "
                + "lines can be checked against it.");
        }

        ParentTxn existing = reminder.getTransaction();
        String accountId = TransactionRequest.text(params, "account_id");
        if ((accountId == null || accountId.trim().isEmpty()) && existing != null && existing.getAccount() != null) {
            accountId = existing.getAccount().getUUID();
        }
        if (accountId == null || accountId.trim().isEmpty()) {
            throw new WriteException("Missing required parameter: account_id");
        }
        Account account = TransactionBuilder.requireAccount(book, accountId.trim(), "account");

        Map<String, Object> item = new java.util.HashMap<>(params);
        item.put("account_id", account.getUUID());
        item.put("date", DateUtil.encodeIsoDate(startDate));
        if (item.get("payee") == null || String.valueOf(item.get("payee")).trim().isEmpty()) {
            item.put("payee", existing != null && existing.getDescription() != null
                && !existing.getDescription().isEmpty() ? existing.getDescription() : reminder.getDescription());
        }
        item.remove("memo");
        if (params.containsKey("transaction_memo")) item.put("memo", params.get("transaction_memo"));

        TransactionRequest request = TransactionRequest.parse(item,
            TransactionBuilder.decimalPlacesOf(account), account.getUUID());
        for (TransactionRequest.SplitRequest split : request.splits) {
            TransactionBuilder.requireAccount(book, split.categoryId, "category or account");
        }

        changes.addObject(new JsonObjectBuilder()
            .put("action", "update_reminder")
            .put("field", "posts")
            .putObject("to", ReminderWriter.describeTemplate(book, request, account)));
        updatedFields.add("posts");
        return request;
    }

    private static ReminderFrequency currentFrequencyOf(Reminder reminder) throws WriteException {
        Map<String, Object> rule = new java.util.HashMap<>();
        if (reminder.getRepeatYearly()) {
            rule.put("type", "yearly");
        } else if (reminder.getRepeatDaily() > 0) {
            rule.put("type", "daily");
            rule.put("interval_days", reminder.getRepeatDaily());
        } else if (ReminderFormatter.validWeeklyDays(reminder.getRepeatWeeklyDays()).length > 0) {
            rule.put("type", "weekly");
            List<Object> days = new ArrayList<>();
            for (int day : ReminderFormatter.validWeeklyDays(reminder.getRepeatWeeklyDays())) days.add(day);
            rule.put("days_of_week", daysAsNames(days));
            rule.put("week_of_month", weekModifierName(reminder.getRepeatWeeklyModifier()));
        } else if (ReminderFormatter.validMonthlyDays(reminder.getRepeatMonthly()).length > 0) {
            rule.put("type", "monthly");
            List<Object> days = new ArrayList<>();
            boolean lastDay = false;
            for (int day : ReminderFormatter.validMonthlyDays(reminder.getRepeatMonthly())) {
                if (day == ReminderFormatter.LAST_DAY_OF_MONTH) {
                    lastDay = true;
                } else {
                    days.add(day);
                }
            }
            if (days.isEmpty() && lastDay) days = new ArrayList<>();
            rule.put("days_of_month", days);
            if (lastDay) rule.put("last_day_of_month", true);
            rule.put("month_interval", monthInterval(reminder.getRepeatMonthlyModifier()));
        } else {
            rule.put("type", "once");
        }
        return ReminderFrequency.parse(rule);
    }

    private static List<Object> daysAsNames(List<Object> calendarDays) {
        String[] names = {"", "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"};
        List<Object> result = new ArrayList<>();
        for (Object day : calendarDays) {
            int index = ((Number) day).intValue();
            result.add(index >= 1 && index < names.length ? names[index] : "Sunday");
        }
        return result;
    }

    private static String weekModifierName(int modifier) {
        String[] names = {"EVERY", "FIRST", "SECOND", "THIRD", "FOURTH", "FIFTH", "LAST"};
        return modifier >= 0 && modifier < names.length ? names[modifier] : "EVERY";
    }

    private static int monthInterval(int modifier) {
        int[] intervals = {1, 2, 3, 4, 6};
        return modifier >= 0 && modifier < intervals.length ? intervals[modifier] : 1;
    }

    private static void record(JsonArrayBuilder changes, List<String> fields, String field, String from, String to) {
        changes.addObject(new JsonObjectBuilder()
            .put("action", "update_reminder")
            .put("field", field)
            .put("from", from == null ? "" : from)
            .put("to", to == null ? "" : to));
        fields.add(field);
    }
}
