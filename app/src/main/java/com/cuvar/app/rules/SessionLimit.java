package com.cuvar.app.rules;

/**
 * "Najduže u komadu": after so many minutes of using an app comes a mandatory 15-minute pause.
 * Leaving for less than the pause does not end the stretch, else a short exit would bypass the limit.
 */
public final class SessionLimit {
    /** Length of the mandatory pause after the longest allowed use in one stretch. */
    public static final long BREAK_MS = 15 * 60000L;

    /** State of one app, in trusted time. */
    public static final class State {
        public long used;        // ms in the current stretch
        public long lastSeen;    // when the app was last used
        public long breakUntil;  // until when the pause lasts, 0 if there is none

        public State(long used, long lastSeen, long breakUntil) {
            this.used = used;
            this.lastSeen = lastSeen;
            this.breakUntil = breakUntil;
        }
    }

    private SessionLimit() {
    }

    /**
     * Adds ms of use. Returns how much is left until the pause, or 0 when the pause is just starting or
     * already running (then the state does not change).
     */
    public static long add(State s, long capMs, long now, long ms) {
        if (s.breakUntil > now) return 0;
        if (now - s.lastSeen > BREAK_MS) s.used = 0L; // a long enough exit: a new stretch
        long used = s.used + ms;
        s.lastSeen = now;
        if (used >= capMs) {
            s.used = 0L;
            s.breakUntil = now + BREAK_MS;
            return 0;
        }
        s.used = used;
        return capMs - used;
    }

    /** How much of the pause is left. A pause over 15 minutes means the clock was moved, so it is ignored. */
    public static long breakLeft(long breakUntil, long now) {
        long left = breakUntil - now;
        return left > 0 && left <= BREAK_MS ? left : 0;
    }

    /** Whether the record is no longer needed: no rule, no pause and the stretch ended long ago. */
    public static boolean stale(boolean hasRule, long breakUntil, long lastSeen, long now) {
        boolean onBreak = breakUntil > now;
        return !hasRule && !onBreak && (lastSeen <= 0L || now - lastSeen > BREAK_MS);
    }
}
