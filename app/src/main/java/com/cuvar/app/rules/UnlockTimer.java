package com.cuvar.app.rules;

/**
 * Daily code unlock math: 5 minutes of use, then an hour without a new unlock.
 * "since" is the time passed since the unlock, or negative when there is no unlock.
 */
public final class UnlockTimer {
    /** How long use is allowed after unlocking with the code. */
    public static final long USE_MS = 5 * 60000L;
    /** How long after that no unlock is possible at all. */
    public static final long COOLDOWN_MS = 60 * 60000L;

    private UnlockTimer() {
    }

    /** How much of the 5 minutes of use is left (0 if not unlocked or expired). */
    public static long useLeft(long since) {
        return since >= 0 && since < USE_MS ? USE_MS - since : 0;
    }

    /** Whether both the use and the pause after it are over, so the record can be deleted. */
    public static boolean finished(long since) {
        return since >= USE_MS + COOLDOWN_MS;
    }

    /** How long the use and pause together still last (0 if there is no unlock). */
    public static long busyLeft(long since) {
        return since >= 0 ? Math.max(0L, USE_MS + COOLDOWN_MS - since) : 0;
    }

    /**
     * The pause this unlock imposes on the item being opened. Another item waits at once,
     * and the same item only when its 5 minutes run out.
     */
    public static long cooldownFor(long since, boolean sameItem) {
        if (since < 0 || (sameItem && since < USE_MS)) return 0;
        return busyLeft(since);
    }

    /**
     * How much trusted time has passed after a phone restart. If the clock was set back,
     * the whole pause starts, without a new 5 minutes of use.
     */
    public static long sinceAfterRestart(long now, long unlockedAt) {
        long since = now - unlockedAt;
        return since < 0 ? USE_MS : since;
    }
}
