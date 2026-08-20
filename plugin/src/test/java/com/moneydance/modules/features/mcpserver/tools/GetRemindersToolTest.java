package com.moneydance.modules.features.mcpserver.tools;

import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.Reminder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class GetRemindersToolTest {

    @Test
    void testMetadata() {
        GetRemindersTool tool = new GetRemindersTool();
        assertEquals("get_reminders", tool.getName());
        assertTrue(tool.getDescription().toLowerCase().contains("reminder"));
    }

    @Test
    void testSchemaExposesFiltersAndPaging() {
        String schema = new GetRemindersTool().getInputSchema();
        assertTrue(schema.contains("\"account_id\""), "should be filterable by account");
        assertTrue(schema.contains("\"include_notes\""), "should be able to exclude note reminders");
        assertTrue(schema.contains("\"limit\""), "should support paging");
        assertTrue(schema.contains("\"offset\""), "should support paging");
    }

    @Test
    void testDescriptionDocumentsThatMoneydanceHasNoPauseFlag() {
        String description = new GetRemindersTool().getDescription();
        assertTrue(description.contains("is_active"),
            "callers need to know how a stopped reminder is represented");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(String json) {
        Object parsed = JsonParser.parse(json);
        assertTrue(parsed instanceof Map, "expected a JSON object, got: " + json);
        return (Map<String, Object>) parsed;
    }

    @Test
    void testNoteReminderIsReported() {
        AccountBook book = AccountBook.fakeAccountBook();
        Reminder reminder = new Reminder(book);
        reminder.setDescription("Renew car insurance");
        reminder.setMemo("shop around first");
        reminder.setReminderType(Reminder.Type.NOTE);
        reminder.setInitialDateInt(20250401);
        reminder.setRepeatYearly(true);

        Map<String, Object> json = asMap(new GetRemindersTool().reminderToJson(reminder, 20250420).build());

        assertEquals("Renew car insurance", json.get("name"));
        assertEquals("shop around first", json.get("memo"));
        assertEquals("note", json.get("reminder_type"));
        assertEquals("2025-04-01", json.get("start_date"));
        assertEquals(Boolean.TRUE, json.get("is_active"));

        Map<String, Object> frequency = (Map<String, Object>) json.get("frequency");
        assertEquals("yearly", frequency.get("type"));
    }

    @Test
    void testEndedReminderIsMarkedInactive() {
        AccountBook book = AccountBook.fakeAccountBook();
        Reminder reminder = new Reminder(book);
        reminder.setDescription("Old gym membership");
        reminder.setInitialDateInt(20200101);
        reminder.setLastDateInt(20240630);
        reminder.setRepeatMonthly(0, new int[]{1});

        Map<String, Object> json = asMap(new GetRemindersTool().reminderToJson(reminder, 20250420).build());

        assertEquals("2024-06-30", json.get("end_date"));
        assertEquals(Boolean.FALSE, json.get("is_active"));
    }

    @Test
    void testAutoCommitIsReported() {
        AccountBook book = AccountBook.fakeAccountBook();
        Reminder reminder = new Reminder(book);
        reminder.setDescription("Rent");
        reminder.setInitialDateInt(20250101);
        reminder.setRepeatMonthly(0, new int[]{1});
        reminder.setAutoCommitDays(5);

        Map<String, Object> json = asMap(new GetRemindersTool().reminderToJson(reminder, 20250420).build());

        assertEquals(Boolean.TRUE, json.get("auto_commit"));
        assertEquals(5L, json.get("auto_commit_days"));
    }

    @Test
    void testLastCommittedDateIsAbsentUntilAcknowledged() {
        AccountBook book = AccountBook.fakeAccountBook();
        Reminder reminder = new Reminder(book);
        reminder.setDescription("Water bill");
        reminder.setInitialDateInt(20250101);
        reminder.setRepeatMonthly(0, new int[]{10});

        Map<String, Object> json = asMap(new GetRemindersTool().reminderToJson(reminder, 20250420).build());
        assertNull(json.get("last_committed_date"));

        reminder.setAcknowledgedInt(20250310);
        Map<String, Object> acknowledged = asMap(new GetRemindersTool().reminderToJson(reminder, 20250420).build());
        assertEquals("2025-03-10", acknowledged.get("last_committed_date"));
    }

    @Test
    void testNextDueDateIsTheNextOccurrenceOnOrAfterTheAsOfDate() {
        AccountBook book = AccountBook.fakeAccountBook();
        Reminder reminder = new Reminder(book);
        reminder.setDescription("Mortgage");
        reminder.setInitialDateInt(20250110);
        reminder.setRepeatMonthly(0, new int[]{10});

        Map<String, Object> midMonth = asMap(new GetRemindersTool().reminderToJson(reminder, 20250420).build());
        assertEquals("2025-05-10", midMonth.get("next_due_date"));
        assertEquals(20L, midMonth.get("days_until_due"));

        Map<String, Object> onDueDate = asMap(new GetRemindersTool().reminderToJson(reminder, 20250510).build());
        assertEquals("2025-05-10", onDueDate.get("next_due_date"));
        assertEquals(0L, onDueDate.get("days_until_due"));
    }

    @Test
    void testEndedReminderHasNoNextDueDate() {
        AccountBook book = AccountBook.fakeAccountBook();
        Reminder reminder = new Reminder(book);
        reminder.setDescription("Finished loan");
        reminder.setInitialDateInt(20200101);
        reminder.setLastDateInt(20240630);
        reminder.setRepeatMonthly(0, new int[]{1});

        Map<String, Object> json = asMap(new GetRemindersTool().reminderToJson(reminder, 20250420).build());
        assertNull(json.get("next_due_date"));
    }
}
