package com.cuvar.app.rules;

/**
 * Attempts to enter the daily code: after 5 wrong ones there is a 30 s wait. Time is "time since boot"
 * (SystemClock.elapsedRealtime), so moving the clock does not shorten the wait.
 */
public final class CodeAttempts {
    public static final int MAX_FAILS = 5;
    public static final long WAIT_MS = 30000L;

    public int fails;
    /** Until when to wait (time since boot), 0 when not waiting. */
    public long blockedUntil;

    /** The wait has expired: it is cleared. Returns true when the state changed and needs saving. */
    public boolean expire(long now) {
        if (blockedUntil > 0L && now >= blockedUntil) {
            blockedUntil = 0L;
            return true;
        }
        return false;
    }

    /** How much of the wait is left (0 if not waiting). */
    public long waitLeft(long now) {
        return Math.max(0L, blockedUntil - now);
    }

    /** Seconds for the message: rounded up, never 0 while waiting. */
    public static long waitSeconds(long left) {
        return left / 1000 + 1;
    }

    public void success() {
        fails = 0;
    }

    /** Wrong code. Returns true when this was the fifth mistake and the wait begins. */
    public boolean fail(long now) {
        fails++;
        if (fails >= MAX_FAILS) {
            fails = 0;
            blockedUntil = now + WAIT_MS;
            return true;
        }
        return false;
    }

    /**
     * The wait saved before a process or phone restart. Within the same phone boot the saved time since
     * boot applies; after a phone restart the remainder is computed by trusted time.
     */
    public static long restore(long savedWall, long savedEl, boolean sameBoot, long wallNow, long elNow) {
        if (savedWall <= wallNow) return 0L;
        return sameBoot ? Math.max(0L, savedEl) : elNow + (savedWall - wallNow);
    }
}
