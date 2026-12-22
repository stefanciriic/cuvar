package com.cuvar.app.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

/**
 * Loosening rules (modes, limits, locking, protection, exemptions, unlinking): can be requested only
 * 06:00–10:00 and takes effect tomorrow at 06:00. Until then the pre-request setting is kept as a "hold".
 */
public final class ModeHolds {
    private ModeHolds() { }

    public static final int WINDOW_START = 6 * 60;
    public static final int WINDOW_END = 10 * 60;
    /**
     * 30 h: a request at 06:00 (even on a 25 h day) lands after tomorrow's 06:00, and one at 09:59 before
     * the 06:00 after that, so until is always tomorrow's rules day.
     */
    public static final long WAIT_MS = 30L * 60 * 60 * 1000;

    /** The setting from before the request; in force while the rules day is before until ("yyyyMMdd"). */
    public static final class Hold {
        public final String until;
        public final EnforcedRules rules;

        public Hold(String until, EnforcedRules rules) {
            this.until = until;
            this.rules = rules;
        }
    }

    public static boolean inWindow(int minuteOfDay) {
        return minuteOfDay >= WINDOW_START && minuteOfDay < WINDOW_END;
    }

    /** The rules day from which a loosening requested at now is no longer held (tomorrow). */
    public static String until(long now, TimeZone zone) {
        return UsageCalendar.rulesDay(now + WAIT_MS, zone, DailyCode.NIGHT_END_HOUR);
    }

    /** Whether the mode change old -> now (null = deletion) weakens a mode that blocks something. */
    public static boolean loosens(DailySchedule.Rule old, DailySchedule.Rule now) {
        if (old == null || !old.enabled || (old.apps.isEmpty() && old.sites.isEmpty())) return false;
        return now == null || !DailySchedule.covers(now, old);
    }

    /**
     * The part of a mode that was running at 05:59 and still runs without a break, only for the day the
     * period started; otherwise null. Before 06:00 (cancel, first run) it is enough that it is running now.
     * A period that started after 06:00 is not carried, even when roll() runs late (the phone was asleep).
     */
    public static DailySchedule.Rule carry(DailySchedule.Rule r, int minute, int weekday) {
        if (!r.active(minute, weekday)) return null;
        if (minute >= WINDOW_START) {
            if (!r.active(WINDOW_START - 1, weekday)) return null;
            for (int m = WINDOW_START; m < minute; m++) {
                if (!DailySchedule.contains(r.start, r.end, m)) return null;
            }
        }
        boolean afterMidnight = r.start > r.end && minute < r.end;
        DailySchedule.Rule c = DailySchedule.copy(r);
        c.days = 1 << (afterMidnight ? (weekday + 6) % 7 : weekday);
        return c;
    }

    /**
     * A carried part (carry) that has passed: one day, not running now, and covered neither by a set mode
     * with the same id (a real one-day mode) nor by a live snapshot. It waits for nothing, so it is not
     * shown as a scheduled change.
     */
    public static boolean expiredCarry(DailySchedule.Rule s, List<DailySchedule.Rule> desired, List<Hold> live,
                                       int minute, int weekday) {
        if (Integer.bitCount(s.days) != 1 || s.active(minute, weekday)) return false;
        for (DailySchedule.Rule r : desired) if (r.id.equals(s.id) && DailySchedule.covers(r, s)) return false;
        for (Hold h : live) {
            for (DailySchedule.Rule r : h.rules.schedules) {
                if (r.id.equals(s.id) && DailySchedule.covers(r, s)) return false;
            }
        }
        return true;
    }

    /**
     * Rules from the morning: the settings, stricter than the held snapshots, plus the parts of old modes
     * still running (a 23–08 mode does not release an item at 06:00 while it is still running).
     */
    public static EnforcedRules morning(EnforcedRules desired, List<DailySchedule.Rule> oldSchedules,
                                        List<Hold> holds, String day, int minute, int weekday) {
        EnforcedRules kept = null;
        for (Hold h : live(holds, day)) kept = kept == null ? h.rules : EnforcedRules.tighten(kept, h.rules, false);
        EnforcedRules out = kept == null ? desired : EnforcedRules.tighten(kept, desired, false);
        List<DailySchedule.Rule> carried = new ArrayList<>();
        for (DailySchedule.Rule r : oldSchedules) {
            DailySchedule.Rule c = carry(r, minute, weekday);
            if (c != null) carried.add(c);
        }
        if (carried.isEmpty()) return out;
        return new EnforcedRules(out.apps, out.sites, DailySchedule.tighten(carried, out.schedules), out.night,
                out.protect, out.nightFree, out.dayFree, out.links);
    }

    /** Snapshot with one more total-limit exemption (one already in effect at once, DayLimit.freeNow). */
    public static EnforcedRules withDayFree(EnforcedRules r, String key) {
        java.util.Set<String> free = new java.util.HashSet<>(r.dayFree);
        free.add(key);
        return new EnforcedRules(r.apps, r.sites, r.schedules, r.night, r.protect, r.nightFree, free, r.links);
    }

    /** Held snapshots still in force on day day. */
    public static List<Hold> live(List<Hold> holds, String day) {
        List<Hold> out = new ArrayList<>();
        for (Hold h : holds) if (day.compareTo(h.until) < 0) out.add(h);
        return out;
    }
}
