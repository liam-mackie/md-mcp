package com.moneydance.modules.features.mcpserver.write;

import com.moneydance.modules.features.mcpserver.json.JsonParser;
import com.moneydance.modules.features.mcpserver.tools.ReminderFormatter;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class ReminderFrequencyTest {

    @SuppressWarnings("unchecked")
    private ReminderFrequency parse(String json) throws WriteException {
        return ReminderFrequency.parse((Map<String, Object>) JsonParser.parse(json));
    }

    /** What get_reminders would say about the rule, so writes and reads speak the same language. */
    private String describe(ReminderFrequency f, int startDate) {
        return ReminderFormatter.describeFrequency(f.repeatDaily, f.weeklyModifier, f.weeklyDays,
            f.monthlyModifier, f.monthlyDays, f.yearly, startDate);
    }

    @Test
    void testOnce() throws Exception {
        ReminderFrequency f = parse("{\"type\":\"once\"}");
        assertEquals(0, f.repeatDaily);
        assertEquals(0, f.weeklyDays.length);
        assertEquals(0, f.monthlyDays.length);
        assertFalse(f.yearly);
        assertEquals("One time on 2025-04-21", describe(f, 20250421));
    }

    @Test
    void testDaily() throws Exception {
        assertEquals("Every day", describe(parse("{\"type\":\"daily\"}"), 20250421));
        assertEquals("Every 14 days", describe(parse("{\"type\":\"daily\",\"interval_days\":14}"), 20250421));
    }

    @Test
    void testWeekly() throws Exception {
        ReminderFrequency f = parse("{\"type\":\"weekly\",\"days_of_week\":[\"Monday\"]}");
        assertArrayEquals(new int[]{2}, f.weeklyDays);
        assertEquals("Every week on Monday", describe(f, 20250421));
    }

    @Test
    void testWeekdayNamesMayBeAbbreviatedOrAnyCase() throws Exception {
        ReminderFrequency f = parse("{\"type\":\"weekly\",\"days_of_week\":[\"mon\",\"WEDNESDAY\",\"Fri\"]}");
        assertArrayEquals(new int[]{2, 4, 6}, f.weeklyDays);
    }

    @Test
    void testNthWeekdayOfTheMonth() throws Exception {
        ReminderFrequency f = parse("{\"type\":\"weekly\",\"week_of_month\":\"LAST\",\"days_of_week\":[\"Friday\"]}");
        assertEquals(6, f.weeklyModifier);
        assertEquals("The last Friday of each month", describe(f, 20250421));
    }

    @Test
    void testMonthly() throws Exception {
        ReminderFrequency f = parse("{\"type\":\"monthly\",\"days_of_month\":[15]}");
        assertArrayEquals(new int[]{15}, f.monthlyDays);
        assertEquals("Monthly on the 15th", describe(f, 20250421));
    }

    @Test
    void testMonthlyEveryOtherMonth() throws Exception {
        ReminderFrequency f = parse("{\"type\":\"monthly\",\"month_interval\":2,\"days_of_month\":[1]}");
        assertEquals(1, f.monthlyModifier);
        assertEquals("Every 2 months on the 1st", describe(f, 20250421));
    }

    @Test
    void testMonthlyOnTheLastDay() throws Exception {
        ReminderFrequency f = parse("{\"type\":\"monthly\",\"last_day_of_month\":true}");
        assertArrayEquals(new int[]{ReminderFormatter.LAST_DAY_OF_MONTH}, f.monthlyDays);
        assertEquals("Monthly on the last day of the month", describe(f, 20250421));
    }

    @Test
    void testYearly() throws Exception {
        ReminderFrequency f = parse("{\"type\":\"yearly\"}");
        assertTrue(f.yearly);
        assertEquals("Every year on April 21", describe(f, 20250421));
    }

    @Test
    void testAWeeklyRuleNeedsDays() {
        WriteException e = assertThrows(WriteException.class, () -> parse("{\"type\":\"weekly\"}"));
        assertTrue(e.getMessage().contains("days_of_week"), e.getMessage());
    }

    @Test
    void testAMonthlyRuleNeedsDays() {
        WriteException e = assertThrows(WriteException.class, () -> parse("{\"type\":\"monthly\"}"));
        assertTrue(e.getMessage().contains("days_of_month"), e.getMessage());
    }

    @Test
    void testUnknownTypeIsRejected() {
        WriteException e = assertThrows(WriteException.class, () -> parse("{\"type\":\"fortnightly\"}"));
        assertTrue(e.getMessage().contains("daily"), e.getMessage());
    }

    @Test
    void testMoneydanceOnlyKnowsCertainMonthIntervals() {
        WriteException e = assertThrows(WriteException.class,
            () -> parse("{\"type\":\"monthly\",\"month_interval\":5,\"days_of_month\":[1]}"));
        assertTrue(e.getMessage().contains("1, 2, 3, 4 or 6"), e.getMessage());
    }

    @Test
    void testOutOfRangeDayOfMonthIsRejected() {
        assertThrows(WriteException.class, () -> parse("{\"type\":\"monthly\",\"days_of_month\":[0]}"));
        assertThrows(WriteException.class, () -> parse("{\"type\":\"monthly\",\"days_of_month\":[45]}"));
    }

    @Test
    void testUnknownWeekdayIsRejected() {
        WriteException e = assertThrows(WriteException.class,
            () -> parse("{\"type\":\"weekly\",\"days_of_week\":[\"Funday\"]}"));
        assertTrue(e.getMessage().contains("Funday"), e.getMessage());
    }

    @Test
    void testFrequencyIsRequired() {
        assertThrows(WriteException.class, () -> ReminderFrequency.parse(null));
        assertThrows(WriteException.class, () -> parse("{}"));
    }
}
