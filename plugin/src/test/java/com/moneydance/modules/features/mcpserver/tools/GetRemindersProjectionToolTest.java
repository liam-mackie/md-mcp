package com.moneydance.modules.features.mcpserver.tools;

import com.infinitekind.moneydance.model.AccountBook;
import com.infinitekind.moneydance.model.Reminder;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class GetRemindersProjectionToolTest {

    private Reminder monthlyOnThe10th() {
        Reminder reminder = new Reminder(AccountBook.fakeAccountBook());
        reminder.setDescription("Mortgage");
        reminder.setInitialDateInt(20250110);
        reminder.setRepeatMonthly(0, new int[]{10});
        return reminder;
    }

    @Test
    void testMetadata() {
        GetRemindersProjectionTool tool = new GetRemindersProjectionTool();
        assertEquals("get_reminders_projection", tool.getName());
        assertTrue(tool.getInputSchema().contains("\"start_date\""));
        assertTrue(tool.getInputSchema().contains("\"end_date\""));
    }

    @Test
    void testListsEveryOccurrenceInTheWindow() {
        List<Integer> dates = GetRemindersProjectionTool.occurrencesBetween(monthlyOnThe10th(), 20250401, 20250630);
        assertEquals(List.of(20250410, 20250510, 20250610), dates);
    }

    @Test
    void testWindowBoundariesAreInclusive() {
        List<Integer> dates = GetRemindersProjectionTool.occurrencesBetween(monthlyOnThe10th(), 20250410, 20250510);
        assertEquals(List.of(20250410, 20250510), dates);
    }

    @Test
    void testNothingIsProjectedBeforeTheReminderStarts() {
        List<Integer> dates = GetRemindersProjectionTool.occurrencesBetween(monthlyOnThe10th(), 20240101, 20241231);
        assertTrue(dates.isEmpty(), "expected no occurrences, got " + dates);
    }

    @Test
    void testNothingIsProjectedAfterTheReminderEnds() {
        Reminder reminder = monthlyOnThe10th();
        reminder.setLastDateInt(20250510);

        List<Integer> dates = GetRemindersProjectionTool.occurrencesBetween(reminder, 20250401, 20250630);
        assertEquals(List.of(20250410, 20250510), dates);
    }

    @Test
    void testEmptyWindowWhenEndPrecedesStart() {
        assertTrue(GetRemindersProjectionTool.occurrencesBetween(monthlyOnThe10th(), 20250630, 20250401).isEmpty());
    }
}
