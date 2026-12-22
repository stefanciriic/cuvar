package com.cuvar.app.rules;

/**
 * Merges the rule in effect today with the new setting: the stricter of the two always stays.
 * So tightening applies at once, and loosening only from the next morning at 06:00.
 */
public final class RuleMerge {
    /** The site has no rule. */
    public static final int NO_SITE = -1;

    private RuleMerge() {
    }

    /** The smaller of two limits (minutes, opens...); 0 or less means "no limit". */
    public static int stricterLimit(int a, int b) {
        if (a <= 0) return Math.max(0, b);
        if (b <= 0) return a;
        return Math.min(a, b);
    }

    /**
     * The stricter of two site rules: NO_SITE (-1) has no rule, 0 is always blocked,
     * more than 0 is a daily limit in minutes.
     */
    public static int stricterSite(int a, int b) {
        if (a < 0) return b;
        if (b < 0) return a;
        if (a == 0 || b == 0) return 0;
        return Math.min(a, b);
    }

    /** Exemptions (e.g. from night block): a new one waits until tomorrow, removing one applies now. */
    public static java.util.Set<String> stricterExempt(java.util.Set<String> now, java.util.Set<String> wanted) {
        java.util.Set<String> out = new java.util.HashSet<>(now);
        out.retainAll(wanted);
        return out;
    }

    /** Whether the app rule restricts anything at all (otherwise it isn't saved). */
    public static boolean anyAppRule(boolean lock, int limit, int opens, int session) {
        return lock || limit > 0 || opens > 0 || session > 0;
    }
}
