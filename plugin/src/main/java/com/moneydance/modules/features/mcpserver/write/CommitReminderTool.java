package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.Account;
import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.MoneydanceSyncableItem;
import com.infinitekind.moneydance.model.ParentTxn;
import com.infinitekind.moneydance.model.Reminder;
import com.infinitekind.moneydance.model.SplitTxn;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.tools.GetTransactionsTool;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;
import com.moneydance.modules.features.mcpserver.utils.MoneyParser;

import java.util.List;

/**
 * Implementation of the 'commit_reminder' tool.
 *
 * Posts a reminder's transaction the same way Moneydance does: the template is
 * copied as a new transaction, dated to the occurrence, and the reminder is
 * marked as dealt with up to that date.
 */
public class CommitReminderTool extends WriteTool {

    @Override
    public String getName() {
        return "commit_reminder";
    }

    @Override
    public String getDescription() {
        return "Posts a reminder's transaction for one occurrence, for a scheduled payment that happened but was "
            + "never entered. The transaction carries the reminder's id, so get_transactions can report what "
            + "posted it. As in Moneydance, committing marks the reminder as dealt with up to that date, which "
            + "also covers any earlier occurrences; the preview says how many.";
    }

    @Override
    public String getInputSchema() {
        return "{\"type\":\"object\",\"properties\":{"
            + "\"id\":{\"type\":\"string\",\"description\":\"UUID of the reminder, as returned by get_reminders.\"},"
            + "\"date\":{\"type\":\"string\",\"description\":\"The occurrence to post, ISO (YYYY-MM-DD).\"},"
            + "\"amount\":{\"type\":\"number\",\"description\":\"Post a different amount than the template, as its effect on the account. The split lines are scaled only when the template has a single split.\"},"
            + "\"force\":{\"type\":\"boolean\",\"description\":\"Accept a date the reminder does not fall due on. Defaults to false.\"},"
            + safetySchemaProperties()
            + "},\"required\":[\"id\",\"date\"],"
            + "\"description\":\"Returns {applied, summary, transaction_id, last_committed_date, next_due_date, backup}.\"}";
    }

    @Override
    protected WritePlan plan(String paramsJson, AccountBook book) throws WriteException {
        Reminder reminder = ReminderWriter.requireReminder(book, requiredString(paramsJson, "id"));

        if (reminder.getReminderType() == Reminder.Type.NOTE) {
            throw new WriteException("\"" + reminder.getDescription() + "\" is a note reminder, so it has no "
                + "transaction to post. Use skip_reminder_occurrence to mark it as dealt with.");
        }

        ParentTxn template = reminder.getTransaction();
        if (template == null || template.getAccount() == null) {
            throw new WriteException("\"" + reminder.getDescription() + "\" has no transaction template.");
        }

        int date = DateUtil.decodeIsoDate(requiredString(paramsJson, "date"));
        if (date <= 0) throw new WriteException("date must be written as YYYY-MM-DD");

        if (!boolParam(paramsJson, "force", false)) {
            ReminderWriter.requireOccurrence(reminder, date, "post");
        }

        Account account = template.getAccount();
        int places = TransactionBuilder.decimalPlacesOf(account);

        Long overrideAmount = null;
        String amountText = com.moneydance.modules.features.mcpserver.json.JsonParser.getString(paramsJson, "amount");
        if (amountText != null && !amountText.trim().isEmpty()) {
            try {
                overrideAmount = MoneyParser.toMinorUnits(amountText, places);
            } catch (IllegalArgumentException e) {
                throw new WriteException("Could not read amount: " + e.getMessage());
            }
            if (template.getSplitCount() != 1) {
                throw new WriteException("\"" + reminder.getDescription() + "\" posts across "
                    + template.getSplitCount() + " split lines, so a single replacement amount is ambiguous. "
                    + "Commit it as scheduled and then use update_transaction, or change the reminder first.");
            }
        }

        long amount = overrideAmount != null ? overrideAmount : template.getValue();
        int previousAck = reminder.getDateAcknowledgedInt();
        List<Integer> alsoMarked = previousAck > 0
            ? com.moneydance.modules.features.mcpserver.tools.GetRemindersProjectionTool
                .occurrencesBetween(reminder, DateUtil.addDays(previousAck, 1), DateUtil.addDays(date, -1))
            : List.of();

        JsonObjectBuilder change = new JsonObjectBuilder()
            .put("action", "commit_reminder")
            .put("id", reminder.getUUID())
            .put("name", reminder.getDescription())
            .put("date", DateUtil.encodeIsoDate(date))
            .put("account", account.getFullAccountName())
            .put("payee", template.getDescription())
            .put("amount", MoneyParser.format(amount, places))
            .put("status", GetTransactionsTool.statusName(template.getStatus()))
            .put("earlier_occurrences_also_marked", alsoMarked.size());

        JsonArrayBuilder splits = new JsonArrayBuilder();
        for (int i = 0; i < template.getSplitCount(); i++) {
            SplitTxn split = template.getSplit(i);
            splits.addObject(new JsonObjectBuilder()
                .put("category", split.getAccount().getFullAccountName())
                .put("amount", MoneyParser.format(
                    overrideAmount != null ? amount : -split.getParentAmount(), places)));
        }
        change.putArray("splits", splits);

        final Long finalOverride = overrideAmount;
        String summary = "Post \"" + reminder.getDescription() + "\" for "
            + MoneyParser.format(amount, places) + " on " + DateUtil.encodeIsoDate(date)
            + " into " + account.getFullAccountName();

        return new WritePlan(summary, new JsonArrayBuilder().addObject(change), false, () -> {
            MoneydanceSyncableItem reminderBefore = UndoScope.snapshot(reminder);

            ParentTxn posted = template.duplicateAsNew();
            posted.setDateInt(date);
            posted.setTaxDateInt(date);
            posted.setDateEntered(System.currentTimeMillis());
            posted.setParameter(GetTransactionsTool.PARAM_REMINDER_ID, reminder.getUUID());

            if (finalOverride != null && posted.getSplitCount() == 1) {
                SplitTxn split = posted.getSplit(0);
                long parentAmount = -finalOverride;
                long splitAmount = parentAmount;

                com.infinitekind.moneydance.model.CurrencyType from = account.getCurrencyType();
                com.infinitekind.moneydance.model.CurrencyType to = split.getAccount() == null
                    ? null : split.getAccount().getCurrencyType();
                if (from != null && to != null && !from.equals(to)) {
                    splitAmount = com.infinitekind.moneydance.model.CurrencyUtil
                        .convertValue(parentAmount, from, to, date);
                }
                split.setAmount(splitAmount, parentAmount);
            }

            book.getTransactionSet().addNewTxn(posted);
            UndoScope.recordCreations(book, List.of(posted));

            reminder.setAcknowledgedInt(date);
            reminder.syncItem();
            UndoScope.recordModifications(book, List.of(reminderBefore), List.of(reminder));

            return new JsonObjectBuilder()
                .put("transaction_id", posted.getUUID())
                .put("id", reminder.getUUID())
                .put("last_committed_date", DateUtil.encodeIsoDate(date))
                .put("next_due_date", DateUtil.encodeIsoDate(
                    com.moneydance.modules.features.mcpserver.tools.GetRemindersTool
                        .nextOccurrence(reminder, DateUtil.addDays(date, 1))));
        });
    }
}
