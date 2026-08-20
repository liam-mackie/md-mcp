package com.moneydance.modules.features.mcpserver.tools;

import com.moneydance.modules.features.mcpserver.json.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class ReminderFormatterTest {

    private static final int[] NONE = new int[0];

    @SuppressWarnings("unchecked")
    private Map<String, Object> frequency(int daily, int weeklyMod, int[] weeklyDays,
                                          int monthlyMod, int[] monthlyDays, boolean yearly, int initialDate) {
        String json = ReminderFormatter.frequencyToJson(daily, weeklyMod, weeklyDays,
                monthlyMod, monthlyDays, yearly, initialDate).build();
        Object parsed = JsonParser.parse(json);
        assertTrue(parsed instanceof Map, "frequency should be a JSON object, got: " + json);
        return (Map<String, Object>) parsed;
    }

    @Test
    void testOneTimeReminder() {
        Map<String, Object> f = frequency(0, 0, NONE, 0, NONE, false, 20250421);
        assertEquals("once", f.get("type"));
        assertEquals("One time on 2025-04-21", f.get("description"));
    }

    @Test
    void testDailyEveryDay() {
        Map<String, Object> f = frequency(1, 0, NONE, 0, NONE, false, 20250421);
        assertEquals("daily", f.get("type"));
        assertEquals(1L, f.get("interval_days"));
        assertEquals("Every day", f.get("description"));
    }

    @Test
    void testDailyEveryNDays() {
        Map<String, Object> f = frequency(14, 0, NONE, 0, NONE, false, 20250421);
        assertEquals("daily", f.get("type"));
        assertEquals(14L, f.get("interval_days"));
        assertEquals("Every 14 days", f.get("description"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testWeeklyEveryWeekOnOneDay() {
        // Calendar.MONDAY == 2
        Map<String, Object> f = frequency(0, 0, new int[]{2}, 0, NONE, false, 20250421);
        assertEquals("weekly", f.get("type"));
        assertEquals("EVERY", f.get("week_of_month"));
        assertEquals(List.of("Monday"), f.get("days_of_week"));
        assertEquals("Every week on Monday", f.get("description"));
    }

    @Test
    void testWeeklyMultipleDays() {
        // Calendar.MONDAY == 2, Calendar.WEDNESDAY == 4
        Map<String, Object> f = frequency(0, 0, new int[]{2, 4}, 0, NONE, false, 20250421);
        assertEquals("Every week on Monday and Wednesday", f.get("description"));
    }

    @Test
    void testWeeklyNthDayOfMonth() {
        // Calendar.FRIDAY == 6, WEEKLY_EVERY_FIRST == 1
        Map<String, Object> f = frequency(0, 1, new int[]{6}, 0, NONE, false, 20250421);
        assertEquals("weekly", f.get("type"));
        assertEquals("FIRST", f.get("week_of_month"));
        assertEquals("The first Friday of each month", f.get("description"));
    }

    @Test
    void testWeeklyLastDayOfMonth() {
        // Calendar.TUESDAY == 3, WEEKLY_EVERY_LAST == 6
        Map<String, Object> f = frequency(0, 6, new int[]{3}, 0, NONE, false, 20250421);
        assertEquals("LAST", f.get("week_of_month"));
        assertEquals("The last Tuesday of each month", f.get("description"));
    }

    @Test
    void testMonthlyOnADayOfMonth() {
        Map<String, Object> f = frequency(0, 0, NONE, 0, new int[]{15}, false, 20250421);
        assertEquals("monthly", f.get("type"));
        assertEquals(1L, f.get("month_interval"));
        assertEquals(List.of(15L), f.get("days_of_month"));
        assertEquals("Monthly on the 15th", f.get("description"));
    }

    @Test
    void testMonthlyEveryOtherMonth() {
        // MONTHLY_EVERY_OTHER == 1
        Map<String, Object> f = frequency(0, 0, NONE, 1, new int[]{1}, false, 20250421);
        assertEquals(2L, f.get("month_interval"));
        assertEquals("Every 2 months on the 1st", f.get("description"));
    }

    @Test
    void testMonthlyEverySixthMonthOnSeveralDays() {
        // MONTHLY_EVERY_SIXTH == 4
        Map<String, Object> f = frequency(0, 0, NONE, 4, new int[]{3, 23}, false, 20250421);
        assertEquals(6L, f.get("month_interval"));
        assertEquals("Every 6 months on the 3rd and 23rd", f.get("description"));
    }

    @Test
    void testMonthlyLastDayOfMonth() {
        // Reminder.LAST_DAY_OF_MONTH == 32
        Map<String, Object> f = frequency(0, 0, NONE, 0, new int[]{32}, false, 20250421);
        assertEquals(Boolean.TRUE, f.get("last_day_of_month"));
        assertEquals("Monthly on the last day of the month", f.get("description"));
    }

    @Test
    void testYearly() {
        Map<String, Object> f = frequency(0, 0, NONE, 0, NONE, true, 20250421);
        assertEquals("yearly", f.get("type"));
        assertEquals("Every year on April 21", f.get("description"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testRawRuleIsAlwaysPresent() {
        Map<String, Object> f = frequency(0, 2, new int[]{2}, 3, new int[]{9}, false, 20250421);
        Object raw = f.get("raw");
        assertTrue(raw instanceof Map, "raw recurrence fields should always be returned");
        Map<String, Object> rawMap = (Map<String, Object>) raw;
        assertEquals(0L, rawMap.get("repeat_daily"));
        assertEquals(2L, rawMap.get("weekly_modifier"));
        assertEquals(List.of(2L), rawMap.get("weekly_days"));
        assertEquals(3L, rawMap.get("monthly_modifier"));
        assertEquals(List.of(9L), rawMap.get("monthly_days"));
        assertEquals(Boolean.FALSE, rawMap.get("yearly"));
    }

    @Test
    void testOrdinalSuffixes() {
        assertEquals("1st", ReminderFormatter.ordinal(1));
        assertEquals("2nd", ReminderFormatter.ordinal(2));
        assertEquals("3rd", ReminderFormatter.ordinal(3));
        assertEquals("4th", ReminderFormatter.ordinal(4));
        assertEquals("11th", ReminderFormatter.ordinal(11));
        assertEquals("12th", ReminderFormatter.ordinal(12));
        assertEquals("13th", ReminderFormatter.ordinal(13));
        assertEquals("21st", ReminderFormatter.ordinal(21));
        assertEquals("22nd", ReminderFormatter.ordinal(22));
        assertEquals("23rd", ReminderFormatter.ordinal(23));
        assertEquals("31st", ReminderFormatter.ordinal(31));
    }

    @Test
    void testAnUnsetWeeklySlotDoesNotMakeAMonthlyRuleLookWeekly() {
        // weeklydays=[0] is how Moneydance stores "no weekly rule".
        Map<String, Object> f = frequency(0, 0, new int[]{0}, 0, new int[]{13}, false, 20250513);
        assertEquals("monthly", f.get("type"));
        assertEquals("Monthly on the 13th", f.get("description"));
        assertEquals(List.of(13L), f.get("days_of_month"));
    }

    @Test
    void testAnUnsetWeeklySlotWithALastDayRule() {
        Map<String, Object> f = frequency(0, 0, new int[]{0}, 0, new int[]{32}, false, 20250531);
        assertEquals("monthly", f.get("type"));
        assertEquals(Boolean.TRUE, f.get("last_day_of_month"));
    }

    @Test
    void testQuarterlyAndHalfYearlyIntervalsAreReported() {
        Map<String, Object> quarterly = frequency(0, 0, new int[]{0}, 2, new int[]{13}, false, 20250213);
        assertEquals(3L, quarterly.get("month_interval"));
        assertEquals("Every 3 months on the 13th", quarterly.get("description"));

        Map<String, Object> halfYearly = frequency(0, 0, new int[]{0}, 4, new int[]{20}, false, 20250220);
        assertEquals(6L, halfYearly.get("month_interval"));
        assertEquals("Every 6 months on the 20th", halfYearly.get("description"));
    }

    @Test
    void testUnsetSlotsInBothModesMeanNoRecurrence() {
        Map<String, Object> f = frequency(0, 0, new int[]{0}, 0, new int[]{0}, false, 20250421);
        assertEquals("once", f.get("type"));
    }

    @Test
    void testARealWeekdayAlongsideAnUnsetSlotIsStillHonoured() {
        Map<String, Object> f = frequency(0, 0, new int[]{0, 2}, 0, new int[0], false, 20250421);
        assertEquals("weekly", f.get("type"));
        assertEquals(List.of("Monday"), f.get("days_of_week"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testRawKeepsTheStoredValuesIncludingUnsetSlots() {
        Map<String, Object> f = frequency(0, 0, new int[]{0}, 0, new int[]{13}, false, 20250513);
        Map<String, Object> raw = (Map<String, Object>) f.get("raw");
        assertEquals(List.of(0L), raw.get("weekly_days"), "raw must show what is actually stored");
        assertEquals(List.of(13L), raw.get("monthly_days"));
    }

    @Test
    void testTwoLiveRulesAreFlaggedRatherThanSilentlyResolved() {
        Map<String, Object> f = frequency(0, 0, new int[]{2}, 0, new int[]{13}, false, 20250513);
        assertEquals(Boolean.TRUE, f.get("ambiguous"));
    }
}
