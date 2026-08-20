package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.Account;
import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.ParentTxn;
import com.infinitekind.moneydance.model.Reminder;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;

import java.util.List;
import java.util.Map;

/**
 * Implementation of the 'create_reminder' tool.
 */
public class CreateReminderTool extends WriteTool {

    /** Shared with update_reminder so both describe reminders the same way. */
    static final String REMINDER_PROPERTIES =
        "\"name\":{\"type\":\"string\",\"description\":\"What the reminder is called in Moneydance.\"},"
        + "\"memo\":{\"type\":\"string\"},"
        + "\"type\":{\"type\":\"string\",\"description\":\"transaction (default) or note. A note reminder posts nothing.\"},"
        + "\"start_date\":{\"type\":\"string\",\"description\":\"First date it falls due, ISO (YYYY-MM-DD).\"},"
        + "\"end_date\":{\"type\":\"string\",\"description\":\"Last date it falls due. Leave out for a reminder that carries on. Moneydance has no pause flag; an end date in the past is how a reminder is stopped.\"},"
        + "\"frequency\":{\"type\":\"object\",\"description\":\"Recurrence rule, in the same shape get_reminders returns: {type: once|daily|weekly|monthly|yearly, interval_days, days_of_week, week_of_month, days_of_month, last_day_of_month, month_interval}.\"},"
        + "\"auto_commit_days\":{\"type\":\"integer\",\"description\":\"Post automatically this many days ahead. 0, the default, means Moneydance asks first.\"},"
        + "\"account_id\":{\"type\":\"string\",\"description\":\"Account the transaction posts to. Required for a transaction reminder.\"},"
        + "\"payee\":{\"type\":\"string\",\"description\":\"Defaults to the reminder name.\"},"
        + "\"amount\":{\"type\":\"number\",\"description\":\"Effect on account_id. Negative for money leaving the account.\"},"
        + "\"category_id\":{\"type\":\"string\"},"
        + "\"splits\":{\"type\":\"array\",\"items\":{\"type\":\"object\",\"properties\":{"
        + "\"category_id\":{\"type\":\"string\"},\"amount\":{\"type\":\"number\"},\"memo\":{\"type\":\"string\"}}}},"
        + "\"cheque_number\":{\"type\":\"string\"},"
        + "\"tags\":{\"type\":\"array\",\"items\":{\"type\":\"string\"}},"
        + "\"stamp_reminder_id\":{\"type\":\"boolean\",\"description\":\"Stamp the reminder's id on its transaction template so every transaction it posts can be traced back to it. Defaults to true.\"}";

    @Override
    public String getName() {
        return "create_reminder";
    }

    @Override
    public String getDescription() {
        return "Schedules a new reminder: a recurring bill, transfer or note. The recurrence rule is given in "
            + "the same shape get_reminders returns it. The reminder's id is stamped on its transaction template, "
            + "so transactions it posts later can be traced back to it. Returns a preview and changes nothing "
            + "unless dry_run is false.";
    }

    @Override
    public String getInputSchema() {
        return "{\"type\":\"object\",\"properties\":{"
            + REMINDER_PROPERTIES + "," + safetySchemaProperties()
            + "},\"required\":[\"name\",\"start_date\",\"frequency\"],"
            + "\"description\":\"Returns {applied, summary, id, backup}.\"}";
    }

    @Override
    @SuppressWarnings("unchecked")
    protected WritePlan plan(String paramsJson, AccountBook book) throws WriteException {
        Object parsed = JsonParser.parse(paramsJson);
        if (!(parsed instanceof Map)) throw new WriteException("Expected an object of reminder fields");
        Map<String, Object> params = (Map<String, Object>) parsed;

        String name = requiredString(paramsJson, "name");
        String memo = TransactionRequest.text(params, "memo");

        int startDate = DateUtil.decodeIsoDate(requiredString(paramsJson, "start_date"));
        if (startDate <= 0) throw new WriteException("start_date must be written as YYYY-MM-DD");

        int endDate = 0;
        String endText = TransactionRequest.text(params, "end_date");
        if (endText != null && !endText.trim().isEmpty()) {
            endDate = DateUtil.decodeIsoDate(endText.trim());
            if (endDate <= 0) throw new WriteException("end_date must be written as YYYY-MM-DD");
            if (endDate < startDate) throw new WriteException("end_date is before start_date");
        }

        Object rawFrequency = params.get("frequency");
        if (!(rawFrequency instanceof Map)) {
            throw new WriteException("Missing required parameter: frequency, an object with a type of "
                + "once, daily, weekly, monthly or yearly.");
        }
        ReminderFrequency frequency = ReminderFrequency.parse((Map<String, Object>) rawFrequency);

        int autoCommitDays = 0;
        String autoCommitText = TransactionRequest.text(params, "auto_commit_days");
        if (autoCommitText != null && !autoCommitText.trim().isEmpty()) {
            try {
                autoCommitDays = (int) Double.parseDouble(autoCommitText.trim());
            } catch (NumberFormatException e) {
                throw new WriteException("auto_commit_days must be a whole number of days");
            }
            if (autoCommitDays < 0) throw new WriteException("auto_commit_days cannot be negative");
        }

        String typeText = TransactionRequest.text(params, "type");
        boolean isNote = typeText != null && "note".equalsIgnoreCase(typeText.trim());
        if (typeText != null && !isNote && !"transaction".equalsIgnoreCase(typeText.trim())) {
            throw new WriteException("Unknown reminder type: " + typeText + ". Use transaction or note.");
        }

        TransactionRequest template = null;
        Account account = null;
        if (!isNote) {
            String accountId = TransactionRequest.text(params, "account_id");
            if (accountId == null || accountId.trim().isEmpty()) {
                throw new WriteException("A transaction reminder needs account_id, amount, and a category_id "
                    + "or splits. For a reminder that posts nothing, pass type note.");
            }
            account = TransactionBuilder.requireAccount(book, accountId.trim(), "account");

            Map<String, Object> item = new java.util.HashMap<>(params);
            item.put("date", DateUtil.encodeIsoDate(startDate));
            if (item.get("payee") == null || String.valueOf(item.get("payee")).trim().isEmpty()) {
                item.put("payee", name);
            }
            if (params.containsKey("transaction_memo")) item.put("memo", params.get("transaction_memo"));
            else item.remove("memo");

            template = TransactionRequest.parse(item, TransactionBuilder.decimalPlacesOf(account), account.getUUID());
            for (TransactionRequest.SplitRequest split : template.splits) {
                TransactionBuilder.requireAccount(book, split.categoryId, "category or account");
            }
        }

        boolean stampReminderId = boolParam(paramsJson, "stamp_reminder_id", true);

        JsonObjectBuilder change = new JsonObjectBuilder()
            .put("action", "create_reminder")
            .put("name", name)
            .put("reminder_type", isNote ? "note" : "transaction")
            .put("start_date", DateUtil.encodeIsoDate(startDate))
            .put("frequency", ReminderWriter.describeFrequency(frequency, startDate))
            .put("auto_commit", autoCommitDays > 0)
            .put("auto_commit_days", autoCommitDays);
        if (memo != null && !memo.trim().isEmpty()) change.put("memo", memo.trim());
        if (endDate > 0) change.put("end_date", DateUtil.encodeIsoDate(endDate));
        if (template != null) change.putObject("posts", ReminderWriter.describeTemplate(book, template, account));

        final TransactionRequest finalTemplate = template;
        final Account finalAccount = account;
        final int finalEndDate = endDate;
        final int finalAutoCommitDays = autoCommitDays;
        final String finalMemo = memo;

        String summary = "Schedule \"" + name + "\": "
            + ReminderWriter.describeFrequency(frequency, startDate).toLowerCase()
            + " from " + DateUtil.encodeIsoDate(startDate);

        return new WritePlan(summary, new JsonArrayBuilder().addObject(change), false, progress -> {
            Reminder reminder = new Reminder(book);
            reminder.setDescription(name);
            if (finalMemo != null) reminder.setMemo(finalMemo);
            reminder.setReminderType(isNote ? Reminder.Type.NOTE : Reminder.Type.TRANSACTION);
            reminder.setInitialDateInt(startDate);
            if (finalEndDate > 0) reminder.setLastDateInt(finalEndDate);
            reminder.setAutoCommitDays(finalAutoCommitDays);
            ReminderWriter.applyFrequency(reminder, frequency);

            if (finalTemplate != null) {
                ParentTxn txn = ReminderWriter.buildTemplate(book, finalTemplate, finalAccount,
                    reminder.getUUID(), stampReminderId);
                reminder.setTransaction(txn);
            }

            book.getReminders().addReminder(reminder);
            progress.mark();
            UndoScope.recordCreations(book, List.of(reminder));

            return new JsonObjectBuilder()
                .put("id", reminder.getUUID())
                .put("name", name)
                .put("next_due_date", DateUtil.encodeIsoDate(
                    com.moneydance.modules.features.mcpserver.tools.GetRemindersTool
                        .nextOccurrence(reminder, DateUtil.getToday())));
        });
    }
}
