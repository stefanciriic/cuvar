package com.cuvar.app.rules;

/** Daily number of opens of one app: is it blocked now. */
public final class OpensLimit {
    private OpensLimit() {}

    /**
     * max 0 = no rule. After a short exit (back) the last allowed open continues, so only an app that
     * was blocked when left stays blocked, and only while its opens are still used up (the limit may have been raised).
     */
    public static boolean blocked(int max, int opens, boolean back, boolean wasBlocked) {
        return max > 0 && opens >= max && (!back || wasBlocked);
    }
}
