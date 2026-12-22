package com.cuvar.app.data;

import com.cuvar.app.rules.TrustedClock;
import com.cuvar.app.rules.ZoneSwitch;

import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;

import java.util.Calendar;
import java.util.TimeZone;
import org.json.JSONException;
import org.json.JSONObject;

/** Trusted time: measured from phone boot, so moving the clock doesn't change the rules. */
public final class Clock {
    private final Store store;

    Clock(Store store) {
        this.store = store;
    }

    android.content.ContentResolver resolver;
    long clockOff;             // trusted time = time since boot + clockOff
    long clockSaved;           // when trusted time was last saved (time since boot)
    long skewSaved;            // how far the phone clock was shifted at the last save
    TimeZone zone;             // time zone in effect
    String pendingZone;        // new zone waiting for the next 06:00 (or null)
    long pendingAt;            // when the pending zone takes effect (trusted time)

    /**
     * Within one phone boot, time is measured from boot, so moving the clock doesn't shorten a mode
     * or bring a new code earlier. How far the phone clock was manually shifted from trusted time is also
     * remembered, so moving the clock then restarting doesn't help either: the difference is subtracted
     * after boot. When automatic (network) time is on, the phone clock is trusted and followed.
     */
    void startClock() {
        JSONObject o = Store.parse(store.sp.getString("clock", "{}"));
        long el = SystemClock.elapsedRealtime();
        long wall = System.currentTimeMillis();
        boolean sameBoot = TrustedClock.sameBoot(o.has("off"), store.boot, o.optInt("boot", -2), el, o.optLong("el", Long.MAX_VALUE));
        if (sameBoot) {
            clockOff = o.optLong("off");
        } else {
            clockOff = TrustedClock.offsetAfterBoot(wall, el, o.optLong("last", 0L), o.optLong("skew", 0L), wallTrusted(wall));
        }
        // The zone and the pending one survive a restart too; a zone change goes via zone() only from 06:00.
        zone = TimeZone.getTimeZone(o.optString("zone", TimeZone.getDefault().getID()));
        pendingZone = o.has("pzone") ? o.optString("pzone") : null;
        pendingAt = o.optLong("pat", 0L);
        saveClock();
    }

    void saveClock() {
        long el = SystemClock.elapsedRealtime();
        try {
            JSONObject o = new JSONObject();
            o.put("off", clockOff);
            o.put("boot", store.boot);
            o.put("el", el);
            o.put("last", el + clockOff);
            skewSaved = System.currentTimeMillis() - (el + clockOff);
            o.put("skew", skewSaved);
            o.put("zone", zone.getID());
            if (pendingZone != null) {
                o.put("pzone", pendingZone);
                o.put("pat", pendingAt);
            }
            store.sp.edit().putString("clock", o.toString()).apply();
        } catch (JSONException ignored) {
            // put with a valid key and value does not throw; the data stays as it was
        }
        clockSaved = el;
    }

    /** Trusted current time in milliseconds. */
    public long now() {
        synchronized (store) {
            long el = SystemClock.elapsedRealtime();
            long wall = System.currentTimeMillis();
            int action = TrustedClock.onRead(el, wall, clockOff, skewSaved, clockSaved, () -> wallTrusted(wall));
            if (action == TrustedClock.RESET) clockOff = wall - el;
            if (action != TrustedClock.KEEP) saveClock();
            return el + clockOff;
        }
    }

    long autoTimeAt = -1;
    boolean autoTime;

    /** Whether the phone takes time from the network (checked at most once every 10 s). */
    boolean autoTime() {
        long el = SystemClock.elapsedRealtime();
        if (autoTimeAt < 0 || el - autoTimeAt > 10000L) {
            try {
                autoTime = Settings.Global.getInt(resolver, Settings.Global.AUTO_TIME, 0) == 1;
            } catch (Throwable t) {
                autoTime = false;
            }
            autoTimeAt = el;
        }
        return autoTime;
    }

    /**
     * Whether the phone clock can be followed: automatic time is on and (Android 13+) network time
     * matches the phone clock. Without this, a manual shift followed by automatic time in airplane
     * mode would slip by. The result is cached for 10 s, and moving the clock invalidates it.
     */
    boolean wallTrusted(long wall) {
        if (!autoTime()) return false;
        if (Build.VERSION.SDK_INT < 33) return true;
        long el = SystemClock.elapsedRealtime();
        // 10 s cache, but only while the phone clock hasn't moved relative to time since boot.
        if (trustAt >= 0 && el - trustAt <= 10000L && Math.abs(wall - trustWall - (el - trustAt)) < 1000L) return trusted;
        boolean ok;
        try {
            ok = TrustedClock.networkAgrees(wall, SystemClock.currentNetworkTimeClock().millis());
        } catch (Throwable t) {
            ok = false; // no network time (DateTimeException) or another problem
        }
        trusted = ok;
        trustAt = el;
        trustWall = wall;
        return ok;
    }

    private long trustAt = -1;
    private long trustWall;
    private boolean trusted;

    /**
     * Time zone: every change (including automatic, travel) applies only from the next 06:00 by the previous
     * zone. A manual zone is not followed.
     */
    TimeZone zone() {
        synchronized (store) {
            // fast path: the zone doesn't differ from the system one and nothing is pending
            if (pendingZone == null && TimeZone.getDefault().getID().equals(zone.getID())) return zone;
            ZoneSwitch.State st = ZoneSwitch.next(zone.getID(), TimeZone.getDefault().getID(), autoZone(),
                    pendingZone, pendingAt, now(), zone);
            boolean same = st.zone.equals(zone.getID()) && java.util.Objects.equals(st.pending, pendingZone)
                    && st.pendingAt == pendingAt;
            if (!same) {
                zone = TimeZone.getTimeZone(st.zone);
                pendingZone = st.pending;
                pendingAt = st.pendingAt;
                saveClock();
            }
            return zone;
        }
    }

    boolean autoZone() {
        try {
            return Settings.Global.getInt(resolver, Settings.Global.AUTO_TIME_ZONE, 0) == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    Calendar calendarNow() {
        Calendar c = Calendar.getInstance(zone());
        c.setTimeInMillis(now());
        return c;
    }
}
