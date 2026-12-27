package com.cuvar.app.rules;

/**
 * Merges the rules of one item (an app and its linked site): the stricter one applies.
 */
public final class RuleMerge {
    private RuleMerge() {
    }

    /** The smaller of two limits (minutes, opens...); 0 or less means "no limit". */
    public static int stricterLimit(int a, int b) {
        if (a <= 0) return Math.max(0, b);
        if (b <= 0) return a;
        return Math.min(a, b);
    }

    /** Whether the app rule restricts anything at all (otherwise it isn't saved). */
    public static boolean anyAppRule(boolean lock, int limit, int opens, int session) {
        return lock || limit > 0 || opens > 0 || session > 0;
    }
}
