package com.moneydance.modules.features.mcpserver.utils;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.TimeZone;

/**
 * Utility for Moneydance dates (int YYYYMMDD).
 */
public class DateUtil {

    /**
     * Converts YYYY-MM-DD string to YYYYMMDD integer.
     */
    public static int decodeIsoDate(String isoDate) {
        if (isoDate == null || isoDate.length() != 10) {
            return 0;
        }
        try {
            String clean = isoDate.replace("-", "");
            return Integer.parseInt(clean);
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * Converts YYYYMMDD integer to YYYY-MM-DD string.
     */
    public static String encodeIsoDate(int mdDate) {
        if (mdDate <= 0) return "";
        String s = String.valueOf(mdDate);
        if (s.length() != 8) return s;
        return s.substring(0, 4) + "-" + s.substring(4, 6) + "-" + s.substring(6, 8);
    }

    /**
     * Converts an epoch-millisecond timestamp to an ISO-8601 instant in UTC.
     * Moneydance leaves timestamps such as "date entered" at 0 when unknown, so
     * negative values are reported as absent.
     */
    public static String encodeIsoDateTime(long millis) {
        if (millis < 0) return "";
        Calendar cal = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
        cal.setTimeInMillis(millis);
        return String.format("%04d-%02d-%02dT%02d:%02d:%02dZ",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
            cal.get(Calendar.SECOND));
    }

    /**
     * Returns today's date in YYYYMMDD format.
     */
    public static int getToday() {
        return Integer.parseInt(new java.text.SimpleDateFormat("yyyyMMdd").format(new java.util.Date()));
    }

    /**
     * Adds (or subtracts) whole days to a YYYYMMDD date, rolling over month and year boundaries.
     */
    public static int addDays(int mdDate, int days) {
        Calendar cal = toCalendar(mdDate);
        if (cal == null) return mdDate;
        cal.add(Calendar.DAY_OF_MONTH, days);
        return fromCalendar(cal);
    }

    /**
     * Number of days from the first date to the second; negative if the second is earlier.
     */
    public static int daysBetween(int fromDate, int toDate) {
        Calendar from = toCalendar(fromDate);
        Calendar to = toCalendar(toDate);
        if (from == null || to == null) return 0;
        long millis = to.getTimeInMillis() - from.getTimeInMillis();
        return (int) Math.round(millis / 86400000.0);
    }

    /**
     * Converts a YYYYMMDD date to a UTC calendar, or null if the value is not a date.
     */
    public static Calendar toCalendar(int mdDate) {
        return toCalendar(mdDate, TimeZone.getTimeZone("UTC"));
    }

    /**
     * Converts a YYYYMMDD date to a calendar in the machine's own time zone.
     * Moneydance's own date arithmetic (reminder occurrences, for instance) is
     * local, so anything handed back to the SDK must be built this way.
     */
    public static Calendar toLocalCalendar(int mdDate) {
        return toCalendar(mdDate, TimeZone.getDefault());
    }

    /**
     * Converts a calendar back to a YYYYMMDD date.
     */
    public static int toDateInt(Calendar cal) {
        if (cal == null) return 0;
        return cal.get(Calendar.YEAR) * 10000
            + (cal.get(Calendar.MONTH) + 1) * 100
            + cal.get(Calendar.DAY_OF_MONTH);
    }

    private static Calendar toCalendar(int mdDate, TimeZone zone) {
        if (mdDate <= 0 || String.valueOf(mdDate).length() != 8) return null;
        Calendar cal = new GregorianCalendar(zone);
        cal.clear();
        cal.set(mdDate / 10000, (mdDate / 100 % 100) - 1, mdDate % 100);
        return cal;
    }

    private static int fromCalendar(Calendar cal) {
        return toDateInt(cal);
    }
}
