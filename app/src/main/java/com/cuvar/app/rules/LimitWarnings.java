package com.cuvar.app.rules;

import java.util.HashSet;
import java.util.Set;

/**
 * Warning 5 and 1 minute before an app or site limit expires, once per threshold per day,
 * so there is time to finish without an abrupt cut-off.
 */
public final class LimitWarnings {
    public static final long FIRST_MS = 5 * 60000L;
    public static final long LAST_MS = 60000L;

    private final Set<String> warned = new HashSet<>();
    private String day;

    /** Whether to warn now for this item; left is how much remains until the limit. */
    public boolean shouldWarn(String key, String today, long left) {
        if (left <= 0 || left > FIRST_MS) return false;
        if (!today.equals(day)) {
            warned.clear();
            day = today;
        }
        boolean last = left <= LAST_MS;
        if (!warned.add(key + (last ? "|1" : "|5"))) return false;
        warned.add(key + "|5"); // after the last warning there is no earlier one
        return true;
    }
}
