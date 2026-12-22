package com.cuvar.app.rules;

import java.util.function.BooleanSupplier;

/**
 * Rules of the "trusted clock". Trusted time = time since the phone booted + offset.
 * Within one boot, changing the phone clock does not change it; a manual change is remembered and
 * subtracted after a restart too. When the phone uses network time, its clock is right and followed.
 */
public final class TrustedClock {
    /** Phone clock at some moment after 1.1.2026; less than that means the clock is not set yet. */
    public static final long SANE_WALL = 1767225600000L;

    /** Nothing changes. */
    public static final int KEEP = 0;
    /** The offset stays, but the state should be saved (a minute passed or the clock was changed manually). */
    public static final int SAVE = 1;
    /** The offset is taken again from the phone clock (wall - el) and saved. */
    public static final int RESET = 2;

    private TrustedClock() {
    }

    /** Whether the saved offset is from the same boot. Without a boot count, time since boot is compared. */
    public static boolean sameBoot(boolean hasSaved, int boot, int savedBoot, long el, long savedEl) {
        return hasSaved && (boot != -1 ? savedBoot == boot : el >= savedEl);
    }

    /**
     * Offset after a new boot: the phone clock minus the previously remembered manual change
     * (except when time is from the network), but never before the last remembered trusted time.
     */
    public static long offsetAfterBoot(long wall, long el, long lastTrusted, long savedSkew, boolean autoTime) {
        long base = autoTime ? wall : wall - savedSkew;
        return Math.max(base, lastTrusted) - el;
    }

    /** Whether the phone clock agrees with network time (difference at most 60 s). */
    public static boolean networkAgrees(long wall, long network) {
        return Math.abs(wall - network) <= 60000L;
    }

    /** What to do when reading trusted time. autoTime is asked only when needed. */
    public static int onRead(long el, long wall, long offset, long savedSkew, long savedAtEl, BooleanSupplier autoTime) {
        long skew = wall - (el + offset);
        if (el + offset < SANE_WALL && wall >= SANE_WALL) return RESET; // booted before it got the correct time
        if (Math.abs(skew) > 60000L && autoTime.getAsBoolean()) return RESET; // network time is correct
        if (el - savedAtEl > 60000L || Math.abs(skew - savedSkew) > 30000L) return SAVE; // changed manually: remember at once
        return KEEP;
    }
}
