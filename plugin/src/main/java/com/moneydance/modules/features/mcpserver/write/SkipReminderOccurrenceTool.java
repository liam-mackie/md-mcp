package com.moneydance.modules.features.mcpserver.write;

import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.MoneydanceSyncableItem;
import com.infinitekind.moneydance.model.Reminder;
import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.tools.GetRemindersProjectionTool;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;

import java.util.List;

/**
 * Implementation of the 'skip_reminder_occurrence' tool.
 */
public class SkipReminderOccurrenceTool extends WriteTool {

    @Override
    public String getName() {
        return "skip_reminder_occurrence";
    }

    @Override
    public String getDescription() {
        return "Marks an occurrence as dealt with without posting anything, for a bill that was scheduled but "
            + "did not happen. Moneydance tracks this as a single high-water mark rather than a list, so skipping "
            + "a date also marks every earlier occurrence as dealt with; the preview says how many that is.";
    }

    @Override
    public String getInputSchema() {
        return "{\"type\":\"object\",\"properties\":{"
            + "\"id\":{\"type\":\"string\",\"description\":\"UUID of the reminder, as returned by get_reminders.\"},"
            + "\"date\":{\"type\":\"string\",\"description\":\"The occurrence to skip, ISO (YYYY-MM-DD).\"},"
            + "\"force\":{\"type\":\"boolean\",\"description\":\"Accept a date the reminder does not fall due on. Defaults to false.\"},"
            + safetySchemaProperties()
            + "},\"required\":[\"id\",\"date\"],"
            + "\"description\":\"Returns {applied, summary, id, last_committed_date, next_due_date, backup}.\"}";
    }

    @Override
    protected WritePlan plan(String paramsJson, AccountBook book) throws WriteException {
        Reminder reminder = ReminderWriter.requireReminder(book, requiredString(paramsJson, "id"));

        int date = DateUtil.decodeIsoDate(requiredString(paramsJson, "date"));
        if (date <= 0) throw new WriteException("date must be written as YYYY-MM-DD");

        if (!boolParam(paramsJson, "force", false)) {
            ReminderWriter.requireOccurrence(reminder, date, "skip");
        }

        int previous = reminder.getDateAcknowledgedInt();
        if (previous >= date) {
            throw new WriteException(reminder.getDescription() + " is already marked as dealt with up to "
                + DateUtil.encodeIsoDate(previous) + ", which is on or after " + DateUtil.encodeIsoDate(date) + ".");
        }

        List<Integer> alsoSkipped = previous > 0
            ? GetRemindersProjectionTool.occurrencesBetween(reminder, DateUtil.addDays(previous, 1),
                DateUtil.addDays(date, -1))
            : List.of();

        JsonObjectBuilder change = new JsonObjectBuilder()
            .put("action", "skip_occurrence")
            .put("id", reminder.getUUID())
            .put("name", reminder.getDescription())
            .put("date", DateUtil.encodeIsoDate(date))
            .put("last_committed_date_before", previous > 0 ? DateUtil.encodeIsoDate(previous) : "(never)")
            .put("last_committed_date_after", DateUtil.encodeIsoDate(date))
            .put("earlier_occurrences_also_marked", alsoSkipped.size());

        if (!alsoSkipped.isEmpty()) {
            JsonArrayBuilder dates = new JsonArrayBuilder();
            for (int skipped : alsoSkipped) dates.add(DateUtil.encodeIsoDate(skipped));
            change.putArray("earlier_occurrence_dates", dates);
        }

        String summary = "Skip the " + DateUtil.encodeIsoDate(date) + " occurrence of \""
            + reminder.getDescription() + "\""
            + (alsoSkipped.isEmpty() ? "" : ", which also marks " + alsoSkipped.size() + " earlier one"
                + (alsoSkipped.size() == 1 ? "" : "s") + " as dealt with");

        return new WritePlan(summary, new JsonArrayBuilder().addObject(change), false, progress -> {
            MoneydanceSyncableItem before = UndoScope.snapshot(reminder);
            reminder.setAcknowledgedInt(date);
            progress.mark();
            boolean persisted = syncQuietly(reminder);
            UndoScope.recordModification(book, before, reminder);

            JsonObjectBuilder result = new JsonObjectBuilder()
                .put("id", reminder.getUUID())
                .put("last_committed_date", DateUtil.encodeIsoDate(date))
                .put("next_due_date", DateUtil.encodeIsoDate(
                    com.moneydance.modules.features.mcpserver.tools.GetRemindersTool
                        .nextOccurrence(reminder, DateUtil.addDays(date, 1))));
            notePersistenceFailure(result, persisted);
            return result;
        });
    }
}
