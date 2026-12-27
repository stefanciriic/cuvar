package com.cuvar.app.rules;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Period on chosen weekdays by phone time; end is excluded. */
public final class DailySchedule {
    /** Days as bits: 0 = Monday … 6 = Sunday. */
    public static final int ALL_DAYS = 0b1111111;
    public static final int WORK_DAYS = 0b0011111;
    public static final int WEEKEND = 0b1100000;
    public static final String[] DAY_NAMES = {"pon", "uto", "sre", "čet", "pet", "sub", "ned"};

    /** One time mode with its own period, apps and domains. */
    public static final class Rule {
        public final String id;
        public String name;
        public boolean enabled;
        public int start;
        public int end;
        public int days = ALL_DAYS;
        /**
         * The old mode "asks for the daily code outside the period". No longer configurable: Store turns it
         * into a lock on load (CodeRegimeMigration), so afterwards it is always false.
         */
        public boolean code;
        public final Set<String> apps = new LinkedHashSet<>();
        public final Set<String> sites = new LinkedHashSet<>();

        public Rule(String id, String name, boolean enabled, int start, int end) {
            this.id = id;
            this.name = name;
            this.enabled = enabled;
            this.start = start;
            this.end = end;
        }

        /** A period crossing midnight belongs to the day it started on. */
        public boolean active(int minute, int day) {
            if (!enabled || !contains(start, end, minute)) return false;
            boolean afterMidnight = start > end && minute < end;
            return hasDay(afterMidnight ? (day + 6) % 7 : day);
        }

        public boolean hasDay(int day) {
            return (days & (1 << day)) != 0;
        }

        public String label() {
            return DailySchedule.label(start) + "–" + DailySchedule.label(end);
        }

        /** "radnim danima", "svakog dana" or "pon, sre, pet". */
        public String daysLabel() {
            if (days == ALL_DAYS) return "svakog dana";
            if (days == WORK_DAYS) return "radnim danima";
            if (days == WEEKEND) return "vikendom";
            StringBuilder sb = new StringBuilder();
            for (int d = 0; d < 7; d++) {
                if (!hasDay(d)) continue;
                if (sb.length() > 0) sb.append(", ");
                sb.append(DAY_NAMES[d]);
            }
            return sb.length() == 0 ? "nijednog dana" : sb.toString();
        }
    }

    public static boolean contains(int start, int end, int minute) {
        if (start == end) return false;
        return start < end ? minute >= start && minute < end : minute >= start || minute < end;
    }

    public static String label(int minute) {
        return String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60);
    }

    /** First enabled mode that blocks the app at the given minute and day (0 = Monday), or null. */
    public static Rule blockingApp(List<Rule> rules, String pkg, int minute, int day) {
        for (Rule r : rules) if (r.active(minute, day) && r.apps.contains(pkg)) return r;
        return null;
    }

    /** First enabled mode that blocks the host (and subdomains) at the given minute and day, or null. */
    public static Rule blockingSite(List<Rule> rules, String host, int minute, int day) {
        for (Rule r : rules) if (r.active(minute, day) && matchDomain(host, r.sites) != null) return r;
        return null;
    }

    /** Longest domain on the list that covers the host (e.g. m.youtube.com -> youtube.com), or null. */
    public static String matchDomain(String host, Collection<String> domains) {
        String best = null;
        for (String d : domains) {
            if ((host.equals(d) || host.endsWith("." + d)) && (best == null || d.length() > best.length())) best = d;
        }
        return best;
    }

    public static Rule copy(Rule r) {
        return copy(r, r.id);
    }

    public static Rule copy(Rule r, String id) {
        Rule c = new Rule(id, r.name, r.enabled, r.start, r.end);
        c.days = r.days;
        c.code = r.code;
        c.apps.addAll(r.apps);
        c.sites.addAll(r.sites);
        return c;
    }
}
