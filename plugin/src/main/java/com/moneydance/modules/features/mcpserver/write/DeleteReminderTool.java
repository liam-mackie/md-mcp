package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.ParentTxn;
import com.infinitekind.moneydance.model.Reminder;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;

import java.util.List;

/**
 * Implementation of the 'delete_reminder' tool.
 */
public class DeleteReminderTool extends WriteTool {

    @Override
    public String getName() {
        return "delete_reminder";
    }

    @Override
    public String getDescription() {
        return "Removes a scheduled reminder. Transactions it has already posted stay in the register. Always "
            + "needs confirming. If you only want it to stop falling due, set its end_date with update_reminder "
            + "instead, which keeps the record of what it used to do.";
    }

    @Override
    public String getInputSchema() {
        return "{\"type\":\"object\",\"properties\":{"
            + "\"id\":{\"type\":\"string\",\"description\":\"UUID of the reminder, as returned by get_reminders.\"},"
            + safetySchemaProperties()
            + "},\"required\":[\"id\"],"
            + "\"description\":\"Returns {applied, summary, id, backup}.\"}";
    }

    @Override
    protected WritePlan plan(String paramsJson, AccountBook book) throws WriteException {
        String id = requiredString(paramsJson, "id");
        Reminder reminder = ReminderWriter.requireReminder(book, id);

        JsonObjectBuilder change = new JsonObjectBuilder()
            .put("action", "delete_reminder")
            .put("id", reminder.getUUID())
            .put("name", reminder.getDescription())
            .put("reminder_type", reminder.getReminderType() == Reminder.Type.NOTE ? "note" : "transaction")
            .put("start_date", DateUtil.encodeIsoDate(reminder.getInitialDateInt()));

        if (reminder.getLastDateInt() > 0) {
            change.put("end_date", DateUtil.encodeIsoDate(reminder.getLastDateInt()));
        }
        if (reminder.getDateAcknowledgedInt() > 0) {
            change.put("last_committed_date", DateUtil.encodeIsoDate(reminder.getDateAcknowledgedInt()));
        }

        int nextDue = com.moneydance.modules.features.mcpserver.tools.GetRemindersTool
            .nextOccurrence(reminder, DateUtil.getToday());
        if (nextDue > 0) change.put("next_due_date", DateUtil.encodeIsoDate(nextDue));

        ParentTxn template = reminder.getTransaction();
        if (template != null && template.getAccount() != null) {
            change.put("posts_to", template.getAccount().getFullAccountName());
            change.put("amount", com.moneydance.modules.features.mcpserver.utils.MoneyParser.format(
                template.getValue(), TransactionBuilder.decimalPlacesOf(template.getAccount())));
        }

        String summary = "Delete reminder \"" + reminder.getDescription() + "\"";

        return new WritePlan(summary, new JsonArrayBuilder().addObject(change), true, progress -> {
            book.getReminders().removeReminder(reminder);
            progress.mark();
            UndoScope.recordDeletions(book, List.of(reminder));
            return new JsonObjectBuilder().put("id", id).put("deleted", true);
        });
    }
}
