package com.cuvar.app.rules;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * A time zone change (automatic too) applies only from the next 06:00 in the previous zone, so that
 * moving the zone does not shift the modes and the daily code at once. A manual zone is not
 * followed. No Android classes (tests/ZoneSwitchTest).
 */
public final class ZoneSwitch {
    /** The hour when the new zone starts to apply. */
    public static final int SWITCH_HOUR = 6;

    /** The zone in effect, the pending zone (or null) and when it starts to apply. */
    public static final class State {
        public final String zone;
        public final String pending;
        public final long pendingAt;

        State(String zone, String pending, long pendingAt) {
            this.zone = zone;
            this.pending = pending;
            this.pendingAt = pendingAt;
        }
    }

    private ZoneSwitch() {
    }

    /** The first 06:00 moment in zone current strictly after now. */
    public static long switchAt(long now, TimeZone current) {
        Calendar c = Calendar.getInstance(current);
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, SWITCH_HOUR);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= now) c.add(Calendar.DAY_OF_MONTH, 1);
        return c.getTimeInMillis();
    }

    /** Next state: zone is in effect, sys is the system zone, pending/pendingAt is the pending zone. */
    public static State next(String zone, String sys, boolean autoZone, String pending, long pendingAt,
                             long now, TimeZone current) {
        if (sys.equals(zone) || !autoZone) return new State(zone, null, 0L);
        if (!sys.equals(pending)) {
            pending = sys;
            pendingAt = switchAt(now, current);
        }
        if (now >= pendingAt) return new State(pending, null, 0L);
        return new State(zone, pending, pendingAt);
    }
}
