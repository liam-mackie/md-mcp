package com.moneydance.modules.features.mcpserver.tools;

import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.Reminder;
import com.moneydance.modules.features.mcpserver.json.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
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

    @Test
    @SuppressWarnings("unchecked")
    void testAMonthlyReminderIsNotReportedAsWeekly() {
        AccountBook book = AccountBook.fakeAccountBook();
        Reminder reminder = new Reminder(book);
        reminder.setDescription("Pool Chemicals");
        reminder.setInitialDateInt(20250513);
        // Reminders written by Moneydance carry weeklydays=[0] alongside the monthly
        // rule. Zero is not a weekday — Calendar.DAY_OF_WEEK runs 1 to 7 — so it is
        // an unset slot, and reading it as Sunday turned monthly bills into weekly ones.
        reminder.setRepeatWeekly(0, new int[]{0});
        reminder.setRepeatMonthly(0, new int[]{13});

        Map<String, Object> frequency =
            (Map<String, Object>) asMap(new GetRemindersTool().reminderToJson(reminder, 20250801).build())
                .get("frequency");

        assertEquals("monthly", frequency.get("type"));
        assertEquals("Monthly on the 13th", frequency.get("description"));
        assertEquals(List.of(13L), frequency.get("days_of_month"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testAQuarterlyReminderReportsItsInterval() {
        AccountBook book = AccountBook.fakeAccountBook();
        Reminder reminder = new Reminder(book);
        reminder.setDescription("Water Bill");
        reminder.setInitialDateInt(20250213);
        reminder.setRepeatWeekly(0, new int[]{0});
        reminder.setRepeatMonthly(2, new int[]{13});   // MONTHLY_EVERY_THIRD

        Map<String, Object> frequency =
            (Map<String, Object>) asMap(new GetRemindersTool().reminderToJson(reminder, 20250801).build())
                .get("frequency");

        assertEquals("monthly", frequency.get("type"));
        assertEquals(3L, frequency.get("month_interval"));
        assertEquals("Every 3 months on the 13th", frequency.get("description"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testALastDayOfMonthReminderIsReportedAsSuch() {
        AccountBook book = AccountBook.fakeAccountBook();
        Reminder reminder = new Reminder(book);
        reminder.setDescription("Pay - Octopus");
        reminder.setInitialDateInt(20250531);
        reminder.setRepeatWeekly(0, new int[]{0});
        reminder.setRepeatMonthly(0, new int[]{ReminderFormatter.LAST_DAY_OF_MONTH});

        Map<String, Object> frequency =
            (Map<String, Object>) asMap(new GetRemindersTool().reminderToJson(reminder, 20250801).build())
                .get("frequency");

        assertEquals("monthly", frequency.get("type"));
        assertEquals(Boolean.TRUE, frequency.get("last_day_of_month"));
        assertEquals("Monthly on the last day of the month", frequency.get("description"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testAGenuinelyWeeklyReminderIsStillWeekly() {
        AccountBook book = AccountBook.fakeAccountBook();
        Reminder reminder = new Reminder(book);
        reminder.setDescription("Cait Pay");
        reminder.setInitialDateInt(20250501);
        reminder.setRepeatWeekly(0, new int[]{5});   // Calendar.THURSDAY

        Map<String, Object> frequency =
            (Map<String, Object>) asMap(new GetRemindersTool().reminderToJson(reminder, 20250801).build())
                .get("frequency");

        assertEquals("weekly", frequency.get("type"));
        assertEquals("Every week on Thursday", frequency.get("description"));
    }
}
