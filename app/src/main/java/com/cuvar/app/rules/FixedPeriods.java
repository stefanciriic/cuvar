package com.cuvar.app.rules;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/**
 * The two ready-made modes with a fixed name, period and days: „Radno vreme“ (09:00–17:00, Monday to
 * Friday) and „Noćno zaključavanje“ (22:00–08:00, every day). They are always on and can't be deleted;
 * only apps and sites are chosen. While the period runs, apps and sites can be added but not removed.
 */
public final class FixedPeriods {
    public static final String WORK_NAME = "Radno vreme";
    public static final String NIGHT_NAME = "Noćno zaključavanje";

    /** Can always be removed from a mode: the way out for network and other phone settings. */
    private static final String SETTINGS = "com.android.settings";

    private static final Period[] ALL = {
            new Period(WORK_NAME, 9 * 60, 17 * 60, DailySchedule.WORK_DAYS),
            new Period(NIGHT_NAME, 22 * 60, 8 * 60, DailySchedule.ALL_DAYS)};

    private FixedPeriods() {
    }

    private static final class Period {
        final String name;
        final int start;
        final int end;
        final int days;

        Period(String name, int start, int end, int days) {
            this.name = name;
            this.start = start;
            this.end = end;
            this.days = days;
        }

        boolean matches(DailySchedule.Rule r) {
            return r.start == start && r.end == end;
        }
    }

    /** Whether the mode with this exact name has a fixed period. */
    public static boolean fixed(String name) {
        for (Period p : ALL) if (p.name.equals(name)) return true;
        return false;
    }

    /** Whether this fixed mode is running, so its apps and sites can't be removed. */
    public static boolean locked(DailySchedule.Rule r, int minute, int day) {
        return fixed(r.name) && r.active(minute, day);
    }

    /** Whether the app may be removed from the mode now; phone settings always may. */
    public static boolean removable(DailySchedule.Rule r, String pkg, int minute, int day) {
        return SETTINGS.equals(pkg) || !locked(r, minute, day);
    }

    /**
     * Whether a running fixed mode would lose an app or stop covering a site. Both lists are with linked
     * items (Links.expand), because an app and its site are one item.
     */
    public static boolean loosens(List<DailySchedule.Rule> before, List<DailySchedule.Rule> after, int minute, int day) {
        for (DailySchedule.Rule old : before) {
            if (!locked(old, minute, day)) continue;
            DailySchedule.Rule now = null;
            for (DailySchedule.Rule r : after) if (r.id.equals(old.id)) now = r;
            if (now == null) return true;
            for (String pkg : old.apps) if (!SETTINGS.equals(pkg) && !now.apps.contains(pkg)) return true;
            for (String site : old.sites) if (DailySchedule.matchDomain(site, now.sites) == null) return true;
        }
        return false;
    }

    /** A new enabled mode with this reserved name and its fixed period. */
    public static DailySchedule.Rule create(String id, String name) {
        for (Period p : ALL) {
            if (!p.name.equals(name)) continue;
            DailySchedule.Rule r = new DailySchedule.Rule(id, name, true, p.start, p.end);
            r.days = p.days;
            return r;
        }
        throw new IllegalArgumentException("not a fixed mode");
    }

    /** Turns the fixed modes on and sets their period and days; returns whether anything changed. */
    public static boolean apply(List<DailySchedule.Rule> rules) {
        boolean changed = false;
        for (DailySchedule.Rule r : rules) {
            for (Period p : ALL) {
                if (!p.name.equals(r.name) || (r.enabled && p.matches(r) && r.days == p.days)) continue;
                r.enabled = true;
                r.start = p.start;
                r.end = p.end;
                r.days = p.days;
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Once: the user's own version of a fixed mode takes the reserved name, so no duplicate appears.
     * First by a similar name, then by exactly the same period on at least all the fixed days, and only
     * an enabled mode (a fixed one can't be turned off again). Of several modes with the reserved name
     * one stays fixed, the others become ordinary „Radno vreme 2“. Returns whether anything changed.
     */
    public static boolean adopt(List<DailySchedule.Rule> rules) {
        boolean changed = false;
        for (Period p : ALL) {
            DailySchedule.Rule similar = null, samePeriod = null;
            DailySchedule.Rule exact = null;
            for (DailySchedule.Rule r : rules) {
                if (p.name.equals(r.name)) exact = better(exact, r);
                String reserved = reservedName(r.name);
                if (p.name.equals(reserved)) similar = better(similar, r);
                else if (reserved == null && r.enabled && p.matches(r) && (r.days & p.days) == p.days) samePeriod = better(samePeriod, r);
            }
            if (exact != null) {
                changed |= numberOthers(rules, exact);
                continue;
            }
            DailySchedule.Rule found = similar != null ? similar : samePeriod;
            if (found == null) continue;
            found.name = p.name;
            changed = true;
        }
        return changed;
    }

    /** An enabled one goes first, then the one with more apps and sites, then the first found. */
    private static DailySchedule.Rule better(DailySchedule.Rule old, DailySchedule.Rule r) {
        if (old == null) return r;
        if (old.enabled != r.enabled) return r.enabled ? r : old;
        return r.apps.size() + r.sites.size() > old.apps.size() + old.sites.size() ? r : old;
    }

    /** Other modes with the same name as keep get the first free number; the rest of them stays as it was. */
    private static boolean numberOthers(List<DailySchedule.Rule> rules, DailySchedule.Rule keep) {
        boolean changed = false;
        for (DailySchedule.Rule r : rules) {
            if (r == keep || !r.name.equals(keep.name)) continue;
            int n = 2;
            while (taken(rules, keep.name + " " + n)) n++;
            r.name = keep.name + " " + n;
            changed = true;
        }
        return changed;
    }

    private static boolean taken(List<DailySchedule.Rule> rules, String name) {
        for (DailySchedule.Rule r : rules) if (r.name.equals(name)) return true;
        return false;
    }

    /** Name after renaming: a fixed mode keeps its own, and an ordinary one can't take a reserved name. */
    public static String rename(String current, String wanted) {
        return fixed(current) || refused(current, wanted) ? current : wanted;
    }

    /** Whether an ordinary mode asks for a reserved name (also in other case, without diacritics or spaces). */
    public static boolean refused(String current, String wanted) {
        return !wanted.equals(current) && reservedName(wanted) != null;
    }

    /** The reserved name this one reads as, or null. */
    private static String reservedName(String name) {
        String key = key(name);
        for (Period p : ALL) if (key(p.name).equals(key)) return p.name;
        return null;
    }

    private static String key(String name) {
        return Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("[\\p{M}\\s]+", "").toLowerCase(Locale.ROOT);
    }
}
