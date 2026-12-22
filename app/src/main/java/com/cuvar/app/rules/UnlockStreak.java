package com.cuvar.app.rules;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * Streak of days without unlocking and the weekly total of unlocks. Days are "yyyyMMdd" keys;
 * {@code since} is the day from which Čuvar counts unlocks (before that it is unknown, so not counted).
 */
public final class UnlockStreak {
    private static final DateTimeFormatter KEY = DateTimeFormatter.BASIC_ISO_DATE;

    private UnlockStreak() { }

    /** How many days in a row without unlocking, up to today (today counts if there was none so far). */
    public static int current(Map<String, Integer> counts, String today, String since) {
        LocalDate d = date(today);
        LocalDate first = date(since);
        if (d == null || first == null) return 0;
        int n = 0;
        while (!d.isBefore(first) && count(counts, d) == 0) {
            n++;
            d = d.minusDays(1);
        }
        return n;
    }

    /** The longest streak of days without unlocking since counting began. */
    public static int best(Map<String, Integer> counts, String today, String since) {
        LocalDate d = date(since);
        LocalDate last = date(today);
        if (d == null || last == null) return 0;
        int best = 0;
        int run = 0;
        while (!d.isAfter(last)) {
            run = count(counts, d) == 0 ? run + 1 : 0;
            best = Math.max(best, run);
            d = d.plusDays(1);
        }
        return best;
    }

    /**
     * Unlocks in the 7 days ending {@code weeksBack} weeks before today (0 = the last 7 days including
     * today), or -1 if counting began after the first day of that week.
     */
    public static int week(Map<String, Integer> counts, String today, String since, int weeksBack) {
        LocalDate end = date(today);
        LocalDate first = date(since);
        if (end == null || first == null) return -1;
        end = end.minusDays(7L * weeksBack);
        LocalDate start = end.minusDays(6);
        if (start.isBefore(first)) return -1;
        int sum = 0;
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) sum += count(counts, d);
        return sum;
    }

    /** Days without unlocking in the last 7 days including today (only days since counting began). */
    public static int cleanDaysThisWeek(Map<String, Integer> counts, String today, String since) {
        LocalDate end = date(today);
        LocalDate first = date(since);
        if (end == null || first == null) return 0;
        int n = 0;
        for (LocalDate d = end.minusDays(6); !d.isAfter(end); d = d.plusDays(1)) {
            if (!d.isBefore(first) && count(counts, d) == 0) n++;
        }
        return n;
    }

    /** How many of the last 7 days fall within the counting (1 to 7). */
    public static int countedThisWeek(String today, String since) {
        LocalDate end = date(today);
        LocalDate first = date(since);
        if (end == null || first == null) return 7;
        long days = java.time.temporal.ChronoUnit.DAYS.between(first, end) + 1;
        return (int) Math.max(1, Math.min(7, days));
    }

    public static String key(LocalDate d) {
        return d.format(KEY);
    }

    private static int count(Map<String, Integer> counts, LocalDate d) {
        Integer v = counts.get(key(d));
        return v == null ? 0 : v;
    }

    private static LocalDate date(String key) {
        try {
            return key == null ? null : LocalDate.parse(key, KEY);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
