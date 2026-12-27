package com.cuvar.app.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The day of one item (app or site) from 06:00 to 06:00 tomorrow, as in effect now: when a mode
 * blocks it, when it is locked, when it opens with the code and when it is free.
 * After midnight the next weekday applies.
 */
public final class DayPlan {
    public static final int FREE = 0;
    public static final int LOCKED = 1;     // locked outside 17–22, the code doesn't open it
    public static final int CODE = 2;       // locked, opens with the daily code
    public static final int BLOCKED = 3;    // mode, doesn't open

    private static final int START = DailyCode.NIGHT_END_HOUR * 60;
    private static final int DAY = 24 * 60;

    private DayPlan() {
    }

    /** Part of a day: from start to end (minutes from midnight, end excluded) and the blocking mode's name. */
    public static final class Segment {
        public final int start;
        public final int end;
        public final int kind;
        public final String rule;
        /** When a block really ends: a mode may run past 06:00, where the rule day ends. */
        public final int until;

        Segment(int start, int end, int kind, String rule) {
            this(start, end, kind, rule, end);
        }

        Segment(int start, int end, int kind, String rule, int until) {
            this.start = start;
            this.end = end;
            this.kind = kind;
            this.rule = rule;
            this.until = until;
        }
    }

    /** Minute from 06:00 of the rule day (0 … 1439). */
    static int offset(int minute) {
        return ((minute - START) % DAY + DAY) % DAY;
    }

    /** State in one minute; rules are the modes containing the item, day is that minute's weekday. */
    static Segment at(List<DailySchedule.Rule> rules, boolean locked, int minute, int day) {
        for (DailySchedule.Rule r : rules) if (r.active(minute, day)) return new Segment(minute, minute + 1, BLOCKED, r.name);
        if (!locked) return new Segment(minute, minute + 1, FREE, null);
        boolean code = minute >= DailyCode.CHANGE_HOUR * 60 && minute < DailyCode.LOCK_HOUR * 60;
        return new Segment(minute, minute + 1, code ? CODE : LOCKED, null);
    }

    /**
     * Parts of the rule day that starts at 06:00 of day rulesDay (0 = Monday), adjacent equal ones merged.
     * The last one ends at 06:00 (360).
     */
    public static List<Segment> plan(List<DailySchedule.Rule> rules, boolean locked, int rulesDay) {
        List<Segment> out = new ArrayList<>();
        int kind = -1, from = 0;
        String name = null;
        for (int o = 0; o <= DAY; o++) {
            Segment s = null;
            if (o < DAY) {
                int minute = (START + o) % DAY;
                s = at(rules, locked, minute, weekday(rulesDay, o));
                if (s.kind == kind && same(s.rule, name)) continue;
            }
            if (kind >= 0) {
                int until = o == DAY && kind == BLOCKED ? blockedUntil(rules, locked, rulesDay, name) : o;
                out.add(new Segment((START + from) % DAY, (START + o) % DAY, kind, name, (START + until) % DAY));
            }
            if (s != null) {
                kind = s.kind;
                name = s.rule;
                from = o;
            }
        }
        return out;
    }

    /** Weekday of the minute o minutes after 06:00 of day rulesDay. */
    private static int weekday(int rulesDay, int o) {
        return (rulesDay + (START + o) / DAY) % 7;
    }

    /** Offset where the mode blocking at the end of the rule day stops, at most a day later. */
    private static int blockedUntil(List<DailySchedule.Rule> rules, boolean locked, int rulesDay, String name) {
        int o = DAY;
        while (o < 2 * DAY) {
            Segment s = at(rules, locked, (START + o) % DAY, weekday(rulesDay, o));
            if (s.kind != BLOCKED || !same(s.rule, name)) break;
            o++;
        }
        return o;
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    /** Whether the item is free all day (then the „Danas“ line is not shown). */
    public static boolean free(List<Segment> plan) {
        for (Segment s : plan) if (s.kind != FREE) return false;
        return true;
    }

    /** "Danas: 06–09 zaključano · 09–17 blokira Radno vreme · …", or null when the whole day is free. */
    public static String today(List<Segment> plan) {
        if (free(plan)) return null;
        StringBuilder sb = new StringBuilder("Danas: ");
        for (int i = 0; i < plan.size(); i++) {
            Segment s = plan.get(i);
            if (i > 0) sb.append(" · ");
            sb.append(hm(s.start)).append('–').append(hm(s.end));
            if (s.kind == BLOCKED) sb.append(" blokira ").append(s.rule);
            else if (s.kind == CODE) sb.append(" otvara se šifrom");
            else if (s.kind == LOCKED) sb.append(" zaključano");
            else sb.append(" slobodno");
        }
        return sb.toString();
    }

    /** What applies this minute and until when; limitSpent: daily/total limit used up (until midnight). */
    public static String now(List<Segment> plan, int minute, boolean limitSpent) {
        int at = index(plan, minute);
        if (at < 0) return limitSpent ? "Sada: limit potrošen, do ponoći" : "Sada: slobodno";
        Segment s = plan.get(at);
        if (s.kind == BLOCKED) return "Sada: blokira " + s.rule + " do " + DailySchedule.label(s.until);
        if (limitSpent) return "Sada: limit potrošen, do ponoći";
        if (s.kind == CODE) return "Sada: otvara se šifrom do " + DailySchedule.label(s.end);
        // The next part is searched cyclically: after the plan's end, from the start (03:00 -> 17:00 same day).
        int n = plan.size();
        if (s.kind == LOCKED) {
            for (int k = 1; k < n; k++) {
                Segment c = plan.get((at + k) % n);
                if (c.kind == CODE) return "Sada: zaključano, šifra od " + DailySchedule.label(c.start);
            }
            return "Sada: zaključano do sutra";
        }
        for (int k = 1; k < n; k++) {
            Segment c = plan.get((at + k) % n);
            if (c.kind != FREE) return "Sada: slobodno do " + DailySchedule.label(c.start);
        }
        return "Sada: slobodno";
    }

    /** Kind of day part in this minute (FREE when the plan lacks that minute). */
    public static int kindAt(List<Segment> plan, int minute) {
        int at = index(plan, minute);
        return at < 0 ? FREE : plan.get(at).kind;
    }

    private static int index(List<Segment> plan, int minute) {
        int o = offset(minute);
        for (int i = 0; i < plan.size(); i++) if (o >= offset(plan.get(i).start) && o < endOffset(plan.get(i))) return i;
        return -1;
    }

    private static int endOffset(Segment s) {
        int e = offset(s.end);
        return e == 0 ? DAY : e;
    }

    /** "09" for a full hour, otherwise "22:30". */
    public static String hm(int minute) {
        return minute % 60 == 0 ? String.format(Locale.ROOT, "%02d", minute / 60) : DailySchedule.label(minute);
    }

    /** Rule day (0 = Monday): before 06:00 it is still the previous day. */
    public static int rulesDay(int minute, int day) {
        return minute < START ? (day + 6) % 7 : day;
    }
}
