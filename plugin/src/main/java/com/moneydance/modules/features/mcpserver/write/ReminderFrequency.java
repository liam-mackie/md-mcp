package com.moneydance.modules.features.mcpserver.write;

import com.moneydance.modules.features.mcpserver.tools.ReminderFormatter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A recurrence rule as asked for by a caller, in the form Moneydance stores it.
 *
 * The vocabulary matches what get_reminders returns, so a rule can be read back,
 * changed, and written again without translation. Holds no Moneydance types.
 */
public final class ReminderFrequency {

    private static final Map<String, Integer> WEEKDAYS = new LinkedHashMap<>();
    private static final Map<String, Integer> WEEK_MODIFIERS = new LinkedHashMap<>();
    private static final int[] MONTH_INTERVALS = {1, 2, 3, 4, 6};

    static {
        String[] names = {"sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday"};
        for (int i = 0; i < names.length; i++) {
            WEEKDAYS.put(names[i], i + 1);            // java.util.Calendar: Sunday == 1
            WEEKDAYS.put(names[i].substring(0, 3), i + 1);
        }
        String[] modifiers = {"every", "first", "second", "third", "fourth", "fifth", "last"};
        for (int i = 0; i < modifiers.length; i++) WEEK_MODIFIERS.put(modifiers[i], i);
    }

    public final int repeatDaily;
    public final int weeklyModifier;
    public final int[] weeklyDays;
    public final int monthlyModifier;
    public final int[] monthlyDays;
    public final boolean yearly;

    private ReminderFrequency(int repeatDaily, int weeklyModifier, int[] weeklyDays,
                              int monthlyModifier, int[] monthlyDays, boolean yearly) {
        this.repeatDaily = repeatDaily;
        this.weeklyModifier = weeklyModifier;
        this.weeklyDays = weeklyDays;
        this.monthlyModifier = monthlyModifier;
        this.monthlyDays = monthlyDays;
        this.yearly = yearly;
    }

    public static ReminderFrequency parse(Map<String, Object> frequency) throws WriteException {
        if (frequency == null || frequency.isEmpty()) {
            throw new WriteException("Missing required parameter: frequency, an object with a type of "
                + "once, daily, weekly, monthly or yearly.");
        }

        String type = text(frequency, "type");
        if (type == null) throw new WriteException("frequency needs a type: once, daily, weekly, monthly or yearly.");

        switch (type.trim().toLowerCase()) {
            case "once":
                return new ReminderFrequency(0, 0, new int[0], 0, new int[0], false);
            case "daily":
                return new ReminderFrequency(intOr(frequency, "interval_days", 1), 0, new int[0], 0, new int[0], false);
            case "weekly":
                return weekly(frequency);
            case "monthly":
                return monthly(frequency);
            case "yearly":
                return new ReminderFrequency(0, 0, new int[0], 0, new int[0], true);
            default:
                throw new WriteException("Unknown frequency type: " + type
                    + ". Moneydance understands once, daily, weekly, monthly and yearly.");
        }
    }

    private static ReminderFrequency weekly(Map<String, Object> frequency) throws WriteException {
        List<Object> rawDays = list(frequency, "days_of_week");
        if (rawDays.isEmpty()) {
            throw new WriteException("A weekly reminder needs days_of_week, for instance [\"Monday\"].");
        }

        int[] days = new int[rawDays.size()];
        for (int i = 0; i < rawDays.size(); i++) {
            String name = String.valueOf(rawDays.get(i)).trim().toLowerCase();
            Integer day = WEEKDAYS.get(name);
            if (day == null) {
                throw new WriteException("Unknown day of the week: " + rawDays.get(i)
                    + ". Use names such as Monday or Mon.");
            }
            days[i] = day;
        }

        int modifier = 0;
        String weekOfMonth = text(frequency, "week_of_month");
        if (weekOfMonth != null && !weekOfMonth.trim().isEmpty()) {
            Integer found = WEEK_MODIFIERS.get(weekOfMonth.trim().toLowerCase());
            if (found == null) {
                throw new WriteException("Unknown week_of_month: " + weekOfMonth
                    + ". Use EVERY, FIRST, SECOND, THIRD, FOURTH, FIFTH or LAST.");
            }
            modifier = found;
        }

        return new ReminderFrequency(0, modifier, days, 0, new int[0], false);
    }

    private static ReminderFrequency monthly(Map<String, Object> frequency) throws WriteException {
        List<Integer> days = new ArrayList<>();
        for (Object raw : list(frequency, "days_of_month")) {
            int day;
            try {
                day = (int) Double.parseDouble(String.valueOf(raw).trim());
            } catch (NumberFormatException e) {
                throw new WriteException("days_of_month must be numbers between 1 and 31, got: " + raw);
            }
            if (day < 1 || day > 31) {
                throw new WriteException("days_of_month must be between 1 and 31, got: " + day
                    + ". For month ends use last_day_of_month.");
            }
            days.add(day);
        }

        if (boolOr(frequency, "last_day_of_month", false)) {
            days.add(ReminderFormatter.LAST_DAY_OF_MONTH);
        }
        if (days.isEmpty()) {
            throw new WriteException("A monthly reminder needs days_of_month, for instance [15], "
                + "or last_day_of_month true.");
        }

        int interval = intOr(frequency, "month_interval", 1);
        int modifier = -1;
        for (int i = 0; i < MONTH_INTERVALS.length; i++) {
            if (MONTH_INTERVALS[i] == interval) modifier = i;
        }
        if (modifier < 0) {
            throw new WriteException("Moneydance can repeat monthly reminders every 1, 2, 3, 4 or 6 months, "
                + "not every " + interval + ".");
        }

        int[] daysArray = new int[days.size()];
        for (int i = 0; i < days.size(); i++) daysArray[i] = days.get(i);
        return new ReminderFrequency(0, 0, new int[0], modifier, daysArray, false);
    }

    private static String text(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private static List<Object> list(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value instanceof List ? new ArrayList<>((List<Object>) value) : new ArrayList<>();
    }

    private static int intOr(Map<String, Object> map, String key, int fallback) throws WriteException {
        String raw = text(map, key);
        if (raw == null || raw.trim().isEmpty()) return fallback;
        try {
            return (int) Double.parseDouble(raw.trim());
        } catch (NumberFormatException e) {
            throw new WriteException(key + " must be a number, got: " + raw);
        }
    }

    private static boolean boolOr(Map<String, Object> map, String key, boolean fallback) {
        String raw = text(map, key);
        return raw == null ? fallback : Boolean.parseBoolean(raw.trim());
    }
}
