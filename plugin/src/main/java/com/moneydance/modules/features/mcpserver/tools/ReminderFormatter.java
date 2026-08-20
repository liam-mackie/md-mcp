package com.moneydance.modules.features.mcpserver.tools;

import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;
import com.moneydance.modules.features.mcpserver.utils.DateUtil;

/**
 * Renders a Moneydance reminder's recurrence rule as JSON.
 *
 * Kept free of Moneydance types so the whole rule vocabulary can be unit tested.
 * The numeric inputs are the raw values stored on {@code Reminder}; the constants
 * below mirror the ones declared there.
 */
public class ReminderFormatter {

    /** Reminder.LAST_DAY_OF_MONTH */
    public static final int LAST_DAY_OF_MONTH = 32;

    /**
     * Moneydance keeps every repeat mode's fields side by side and leaves the
     * unused ones at zero rather than empty, so a monthly reminder is stored with
     * weeklydays=[0]. Zero is not a weekday: occursOnDate compares these against
     * Calendar.DAY_OF_WEEK, which runs 1 (Sunday) to 7 (Saturday). Anything
     * outside that range is an unset slot and must not be read as a rule, or a
     * monthly bill looks weekly.
     */
    private static final int MIN_WEEKDAY = 1;
    private static final int MAX_WEEKDAY = 7;

    /** Days of the month run 1 to 31, plus LAST_DAY_OF_MONTH. Zero is again an unset slot. */
    private static final int MIN_MONTH_DAY = 1;

    /** Reminder.WEEKLY_EVERY .. WEEKLY_EVERY_LAST */
    private static final String[] WEEK_MODIFIERS = {"EVERY", "FIRST", "SECOND", "THIRD", "FOURTH", "FIFTH", "LAST"};
    private static final String[] WEEK_MODIFIER_WORDS = {"every", "first", "second", "third", "fourth", "fifth", "last"};

    /** Months between occurrences for Reminder.MONTHLY_EVERY .. MONTHLY_EVERY_SIXTH */
    private static final int[] MONTH_INTERVALS = {1, 2, 3, 4, 6};

    /** Indexed by java.util.Calendar day-of-week constants (1 == Sunday). */
    private static final String[] WEEKDAYS =
        {"", "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"};

    private static final String[] MONTHS = {"", "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December"};

    /**
     * Builds the recurrence rule for a reminder. Always includes a "raw" object
     * holding the unmodified stored values, so a caller never has to trust the
     * derived label.
     */
    public static JsonObjectBuilder frequencyToJson(int repeatDaily, int weeklyModifier, int[] storedWeeklyDays,
                                                    int monthlyModifier, int[] storedMonthlyDays,
                                                    boolean yearly, int initialDateInt) {
        int[] weeklyDays = validWeeklyDays(storedWeeklyDays);
        int[] monthlyDays = validMonthlyDays(storedMonthlyDays);

        String type = frequencyType(repeatDaily, weeklyDays, monthlyDays, yearly);
        JsonObjectBuilder obj = new JsonObjectBuilder()
            .put("type", type)
            .put("description", describeFrequency(repeatDaily, weeklyModifier, weeklyDays,
                monthlyModifier, monthlyDays, yearly, initialDateInt));

        switch (type) {
            case "daily":
                obj.put("interval_days", repeatDaily);
                break;
            case "weekly":
                obj.put("week_of_month", weekModifierName(weeklyModifier));
                JsonArrayBuilder dayNames = new JsonArrayBuilder();
                for (int day : weeklyDays) dayNames.add(weekdayName(day));
                obj.putArray("days_of_week", dayNames);
                break;
            case "monthly":
                obj.put("month_interval", monthInterval(monthlyModifier));
                JsonArrayBuilder days = new JsonArrayBuilder();
                boolean lastDay = false;
                for (int day : monthlyDays) {
                    if (day == LAST_DAY_OF_MONTH) lastDay = true;
                    else days.add(day);
                }
                obj.putArray("days_of_month", days);
                if (lastDay) obj.put("last_day_of_month", true);
                break;
            case "yearly":
                obj.put("month", monthOf(initialDateInt));
                obj.put("day_of_month", dayOf(initialDateInt));
                break;
            default:
                obj.put("date", DateUtil.encodeIsoDate(initialDateInt));
                break;
        }

        // A reminder should only ever have one mode set. If two survive filtering,
        // say so rather than letting the precedence rule quietly pick a winner.
        if (weeklyDays.length > 0 && monthlyDays.length > 0) {
            obj.put("ambiguous", true)
               .put("ambiguous_note", "This reminder has both a weekly and a monthly rule stored. "
                   + "Moneydance's own scheduling decides which applies; check next_due_date and raw.");
        }

        // raw is the unfiltered stored value, so the sentinels stay visible.
        JsonArrayBuilder rawWeekly = new JsonArrayBuilder();
        for (int day : orEmpty(storedWeeklyDays)) rawWeekly.add(day);
        JsonArrayBuilder rawMonthly = new JsonArrayBuilder();
        for (int day : orEmpty(storedMonthlyDays)) rawMonthly.add(day);

        obj.putObject("raw", new JsonObjectBuilder()
            .put("repeat_daily", repeatDaily)
            .put("weekly_modifier", weeklyModifier)
            .putArray("weekly_days", rawWeekly)
            .put("monthly_modifier", monthlyModifier)
            .putArray("monthly_days", rawMonthly)
            .put("yearly", yearly));

        return obj;
    }

    /**
     * Which repetition mode a reminder is using. Moneydance stores every mode's
     * fields side by side, so the mode is derived from which of them are set.
     */
    public static String frequencyType(int repeatDaily, int[] weeklyDays, int[] monthlyDays, boolean yearly) {
        if (yearly) return "yearly";
        if (repeatDaily > 0) return "daily";
        if (validWeeklyDays(weeklyDays).length > 0) return "weekly";
        if (validMonthlyDays(monthlyDays).length > 0) return "monthly";
        return "once";
    }

    /** The stored weekly days that name a real weekday, with unset slots dropped. */
    public static int[] validWeeklyDays(int[] storedDays) {
        return inRange(storedDays, MIN_WEEKDAY, MAX_WEEKDAY);
    }

    /** The stored monthly days that name a real day, with unset slots dropped. */
    public static int[] validMonthlyDays(int[] storedDays) {
        return inRange(storedDays, MIN_MONTH_DAY, LAST_DAY_OF_MONTH);
    }

    private static int[] inRange(int[] values, int min, int max) {
        int[] source = orEmpty(values);
        int[] kept = new int[source.length];
        int count = 0;
        for (int value : source) {
            if (value >= min && value <= max) kept[count++] = value;
        }
        return java.util.Arrays.copyOf(kept, count);
    }

    public static String describeFrequency(int repeatDaily, int weeklyModifier, int[] weeklyDays,
                                           int monthlyModifier, int[] monthlyDays,
                                           boolean yearly, int initialDateInt) {
        weeklyDays = validWeeklyDays(weeklyDays);
        monthlyDays = validMonthlyDays(monthlyDays);

        switch (frequencyType(repeatDaily, weeklyDays, monthlyDays, yearly)) {
            case "yearly":
                return "Every year on " + monthName(initialDateInt) + " " + dayOf(initialDateInt);
            case "daily":
                return repeatDaily == 1 ? "Every day" : "Every " + repeatDaily + " days";
            case "weekly": {
                String days = joinWeekdays(weeklyDays);
                if (weeklyModifier == 0) return "Every week on " + days;
                return "The " + weekModifierWord(weeklyModifier) + " " + days + " of each month";
            }
            case "monthly": {
                int interval = monthInterval(monthlyModifier);
                String prefix = interval == 1 ? "Monthly" : "Every " + interval + " months";
                return prefix + " on the " + joinMonthDays(monthlyDays);
            }
            default:
                return "One time on " + DateUtil.encodeIsoDate(initialDateInt);
        }
    }

    /** English ordinal for a day of the month: 1st, 2nd, 3rd, 4th, 11th, 21st ... */
    public static String ordinal(int n) {
        int lastTwo = n % 100;
        if (lastTwo >= 11 && lastTwo <= 13) return n + "th";
        switch (n % 10) {
            case 1: return n + "st";
            case 2: return n + "nd";
            case 3: return n + "rd";
            default: return n + "th";
        }
    }

    private static String joinWeekdays(int[] days) {
        String[] names = new String[days.length];
        for (int i = 0; i < days.length; i++) names[i] = weekdayName(days[i]);
        return joinWithAnd(names);
    }

    private static String joinMonthDays(int[] days) {
        String[] names = new String[days.length];
        for (int i = 0; i < days.length; i++) {
            names[i] = days[i] == LAST_DAY_OF_MONTH ? "last day of the month" : ordinal(days[i]);
        }
        return joinWithAnd(names);
    }

    private static String joinWithAnd(String[] parts) {
        if (parts.length == 0) return "";
        if (parts.length == 1) return parts[0];
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append(i == parts.length - 1 ? " and " : ", ");
            sb.append(parts[i]);
        }
        return sb.toString();
    }

    private static String weekdayName(int calendarDay) {
        return (calendarDay >= 1 && calendarDay < WEEKDAYS.length) ? WEEKDAYS[calendarDay] : "day " + calendarDay;
    }

    private static String weekModifierName(int modifier) {
        return (modifier >= 0 && modifier < WEEK_MODIFIERS.length) ? WEEK_MODIFIERS[modifier] : String.valueOf(modifier);
    }

    private static String weekModifierWord(int modifier) {
        return (modifier >= 0 && modifier < WEEK_MODIFIER_WORDS.length)
            ? WEEK_MODIFIER_WORDS[modifier] : String.valueOf(modifier);
    }

    private static int monthInterval(int monthlyModifier) {
        return (monthlyModifier >= 0 && monthlyModifier < MONTH_INTERVALS.length)
            ? MONTH_INTERVALS[monthlyModifier] : 1;
    }

    private static String monthName(int mdDate) {
        int month = monthOf(mdDate);
        return (month >= 1 && month <= 12) ? MONTHS[month] : "";
    }

    private static int monthOf(int mdDate) {
        return mdDate > 0 ? (mdDate / 100) % 100 : 0;
    }

    private static int dayOf(int mdDate) {
        return mdDate > 0 ? mdDate % 100 : 0;
    }

    private static int[] orEmpty(int[] values) {
        return values == null ? new int[0] : values;
    }
}
