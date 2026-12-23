package com.cuvar.app.rules;

import java.util.Collection;
import java.util.Map;

/**
 * Total daily limit: shared time for all apps and sites that have their own rule (not only
 * in a mode). Time in other apps (maps, calls, messages...) does not use it. Once exceeded, those
 * apps and sites are locked until midnight with no unlocking. Lowering applies at once, raising
 * is possible once a day, only by a part of the limit (the larger the limit, the smaller the
 * part) and only until midnight; turning it off is requested 06:00–10:00 and applies tomorrow at 06:00.
 */
public final class DayLimit {
    /** The largest total daily limit in minutes (4 h); not even raising may go above it. */
    public static final int MAX = 240;
    /** Offered values in minutes. */
    public static final int[] CHOICES = {60, 90, 120, 180, 240};
    /** Suggested value. */
    public static final int SUGGESTED = 180;
    /** How long before it runs out the warning arrives. */
    public static final long WARN_MS = 15 * 60000L;

    private DayLimit() {
    }

    /**
     * What percentage of the limit may be added once a day: up to 1 h 30 %, at 2 h 20 %, from 4 h 10 %,
     * and evenly in between.
     */
    public static double raisePercent(int limitMin) {
        double h = limitMin / 60.0;
        if (h <= 1) return 30;
        if (h <= 2) return 30 - 10 * (h - 1);
        if (h <= 4) return 20 - 5 * (h - 2);
        return 10;
    }

    /** The most minutes that may be added to the limit today (0 if the limit is off or at MAX). */
    public static int maxRaise(int limitMin) {
        if (limitMin <= 0 || limitMin >= MAX) return 0;
        int add = Math.max(1, (int) Math.round(limitMin * raisePercent(limitMin) / 100.0));
        return Math.min(add, MAX - limitMin);
    }

    /** The limit capped at MAX (0 = off stays 0). */
    public static int clamp(int min) {
        return min > MAX ? MAX : min;
    }

    /** Cap for the sum of app and site limits: the total limit, or MAX without it. */
    public static int budget(int dayLimitMin) {
        return dayLimitMin > 0 ? Math.min(dayLimitMin, MAX) : MAX;
    }

    /**
     * Whether an item's limit may be saved: no limit, lowering or the same always pass (even when the
     * sum is already over), and raising only if the sum stays within the cap.
     */
    public static boolean allowedItemLimit(int wanted, int before, int othersSum, int budget) {
        return wanted <= 0 || wanted <= before || othersSum + wanted <= budget;
    }

    /**
     * The smallest limit (> 0) of the domain's parent sites from the list, or 0. A subdomain uses the parent's
     * time, so a subdomain limit up to that value does not increase the sum.
     */
    public static int parentLimit(String domain, Map<String, Integer> siteLimits) {
        int min = 0;
        for (Map.Entry<String, Integer> e : siteLimits.entrySet()) {
            int l = e.getValue() == null ? 0 : e.getValue();
            if (l > 0 && domain.endsWith("." + e.getKey()) && (min == 0 || l < min)) min = l;
        }
        return min;
    }

    /** How many more minutes fit within the cap (for the message). */
    public static int roomFor(int othersSum, int budget) {
        return Math.max(0, budget - othersSum);
    }

    /** Whether the new value applies at once: only if it is stricter than the current one. */
    public static boolean appliesNow(int current, int wanted) {
        return wanted > 0 && (current <= 0 || wanted <= current);
    }

    /** The lasting limit on rules day today ("yyyyMMdd"): a scheduled value applies from day from. */
    public static int effective(int current, int next, String from, String today) {
        return from != null && next >= 0 && today.compareTo(from) >= 0 ? next : current;
    }

    /** The limit that applies today: the lasting one plus a raise made today, at most MAX (0 = off). */
    public static int today(int base, String raisedDay, int raise, String today) {
        if (base <= 0) return 0;
        return clamp(today.equals(raisedDay) ? base + Math.max(0, raise) : base);
    }

    /** The lasting limit after lowering (or turning on) to min: it never grows, only a turned-off one takes min. */
    public static int lowerBase(int base, int min) {
        return base <= 0 ? min : Math.min(base, min);
    }

    /** What is left of today's raise after lowering to min (min between the lasting and the raised limit). */
    public static int lowerRaise(int base, int min) {
        return min - lowerBase(base, min);
    }

    /** Whether the limit is used up. */
    public static boolean reached(int limitMin, long usedMs) {
        return limitMin > 0 && usedMs >= limitMin * 60000L;
    }

    /** Whether to warn that little time is left. */
    public static boolean warn(int limitMin, long usedMs) {
        return limitMin > 0 && !reached(limitMin, usedMs) && usedMs >= limitMin * 60000L - WARN_MS;
    }

    /**
     * Time under rules for a day measured before it was recorded separately: the sum of apps with
     * a rule and sites with a rule (key "site:domen"). A subdomain is not added on top of a parent
     * domain with a rule, because the parent already includes its time.
     */
    public static long guardedEstimate(Map<String, Long> day, Collection<String> apps, Collection<String> sites) {
        long total = 0;
        for (String pkg : apps) total += day.getOrDefault(pkg, 0L);
        for (String site : sites) {
            boolean nested = false;
            for (String parent : sites) nested |= site.endsWith("." + parent);
            if (!nested) total += day.getOrDefault(ItemKey.site(site), 0L);
        }
        return total;
    }

    /**
     * Whether the total limit counts and locks an app: it has its own all-day rule (lock, limit,
     * opens, at a stretch, or a linked site with a rule) and is not outside the total limit, or it is
     * a browser/cloner that is not tracked. An exemption does not free that one: no site or copy is
     * seen in it, so it would lift the limit from everything.
     * An app that is only in a mode is not under the total limit.
     */
    public static boolean coversApp(boolean ownRule, boolean unwatched, boolean free) {
        return (ownRule && !free) || unwatched;
    }

    /**
     * Whether exempting an app from the total limit applies at once: one app a day (usedDay/usedPkg is
     * the last immediate exemption). The same day the same app may again, others wait until 06:00.
     */
    public static boolean freeNow(String usedDay, String usedPkg, String today, String pkg) {
        return today == null || !today.equals(usedDay) || (pkg != null && pkg.equals(usedPkg));
    }

    /** "3 h", "1 h 30 min" or "Isključen". */
    public static String label(int min) {
        if (min <= 0) return "Isključen";
        if (min % 60 == 0) return (min / 60) + " h";
        if (min < 60) return min + " min";
        return (min / 60) + " h " + (min % 60) + " min";
    }
}
