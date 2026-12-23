package com.cuvar.app.data;

import com.cuvar.app.guard.AppKinds;
import com.cuvar.app.rules.DayLimit;
import com.cuvar.app.rules.ModeHolds;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Set;
import org.json.JSONException;
import org.json.JSONObject;

/** Total daily limit for the whole phone. */
public final class DayLimits {
    private final Store store;

    DayLimits(Store store) {
        this.store = store;
    }

    /**
     * The key in measured time under which the service records time under rules: while an app with
     * a rule is in front or a site with a rule is visible. It is not an app, so it is not shown in
     * time or statistics.
     */
    public static final String GUARDED_KEY = "limit:guarded";

    /** Today under rules. Only this uses the total daily limit; maps, calls, other no-rule time don't. */
    public long guardedToday() {
        synchronized (store) {
            return store.usageLog.usedToday(GUARDED_KEY);
        }
    }

    /**
     * Before, the limit was used by all time on the phone. On the first run of this version today's time
     * under rules is estimated from what was already measured, and if by that the limit is not used up,
     * today's block and warning are cancelled.
     */
    void countOnlyGuarded(Context c) {
        if (store.sp.getBoolean("dayLimitGuarded", false)) return;
        String today = store.day();
        JSONObject d = store.usageLog.usage.optJSONObject(today);
        if (d != null && !d.has(GUARDED_KEY)) {
            Set<String> guarded = store.dayLimitApps();
            guarded.removeAll(AppKinds.exemptApps(c));
            try {
                d.put(GUARDED_KEY, DayLimit.guardedEstimate(store.usageLog.dayMap(today), guarded, store.dayLimitSites()));
                store.dirty = true;
            } catch (JSONException ignored) {
                // put with a valid key and value does not throw; the data stays as it was
            }
        }
        SharedPreferences.Editor e = store.sp.edit().putBoolean("dayLimitGuarded", true);
        if (!DayLimit.reached(dayLimit(), guardedToday())) e.remove("dayLimitHit").remove("dayLimitWarned");
        e.apply();
        store.flush();
    }

    /** Total daily limit in minutes that applies today, with today's raise (0 = off). */
    public int dayLimit() {
        synchronized (store) {
            int base = baseDayLimit();
            return DayLimit.today(base, store.sp.getString("dayLimitRaised", null), store.sp.getInt("dayLimitRaise", 0), store.day());
        }
    }

    /** The lasting limit without today's raise (0 = off); a scheduled turn-off starts at 06:00. */
    public int baseDayLimit() {
        synchronized (store) {
            int cur = store.sp.getInt("dayLimit", 0);
            String from = store.sp.getString("dayLimitFrom", null);
            if (from != null && store.sp.getInt("dayLimitNext", -1) > 0) {
                // A raise scheduled by an earlier version no longer applies: raising is only once a day and by a little.
                store.sp.edit().remove("dayLimitNext").remove("dayLimitFrom").apply();
                from = null;
            }
            String today = store.rulesDay();
            int eff = DayLimit.effective(cur, store.sp.getInt("dayLimitNext", -1), from, today);
            if (from != null && today.compareTo(from) >= 0) {
                store.sp.edit().putInt("dayLimit", eff).remove("dayLimitNext").remove("dayLimitFrom").apply();
                cur = eff;
            }
            int max = DayLimit.clamp(eff);
            // A limit above the maximum (e.g. an old 5 h) becomes 4 h at once: that is tightening.
            if (max != eff && cur == eff) store.sp.edit().putInt("dayLimit", max).apply();
            return max;
        }
    }

    /** The rules day ("yyyyMMdd") from which a requested turn-off applies, or null if there is none. */
    public String dayLimitOffFrom() {
        synchronized (store) {
            baseDayLimit();
            return store.sp.getInt("dayLimitNext", -1) == 0 ? store.sp.getString("dayLimitFrom", null) : null;
        }
    }

    /** A stricter limit (or enabling) applies at once, cancels a scheduled turn-off. False if looser.
     *  The day of the last raise stays, so this does not allow another raise today. */
    public boolean lowerDayLimit(int min) {
        synchronized (store) {
            int cur = dayLimit();
            if (!DayLimit.appliesNow(cur, min)) return false;
            int base = baseDayLimit();
            store.sp.edit().putInt("dayLimit", DayLimit.lowerBase(base, min))
                    .putInt("dayLimitRaise", DayLimit.lowerRaise(base, min))
                    .remove("dayLimitNext").remove("dayLimitFrom").apply();
            return true;
        }
    }

    /** Whether the limit can still be raised today (once a day, only when on and not yet used up). */
    public boolean canRaiseDayLimit() {
        synchronized (store) {
            String d = store.day();
            int cur = dayLimit();
            return cur > 0 && DayLimit.maxRaise(cur) > 0 && !d.equals(store.sp.getString("dayLimitRaised", null)) && !dayLimitHitToday();
        }
    }

    /**
     * Whether today's total limit is already used up; then all is locked until midnight and raising does
     * not help. Measured time is checked too: the service records a used-up limit only at the next
     * check of an app with a rule.
     */
    public boolean dayLimitHitToday() {
        synchronized (store) {
            return store.day().equals(store.sp.getString("dayLimitHit", null)) || DayLimit.reached(dayLimit(), guardedToday());
        }
    }

    /** The service records that the limit is used up, so after that it cannot be raised again today. */
    /**
     * Why the app would be locked until morning as soon as it gets a rule, or null. night: it gets its
     * first rule (the night holds it); day: it gets its first own all-day rule (only that one is held
     * by the total limit, not a mode).
     */
    public String lockedOnceGuarded(boolean night, boolean day) {
        synchronized (store) {
            if (night && store.nightActive()) return "Sada traje noćna blokada";
            if (day && dayLimit() > 0 && dayLimitHitToday()) return "Ukupni dnevni limit je danas potrošen";
            return null;
        }
    }

    public void markDayLimitHit() {
        synchronized (store) {
            String d = store.day();
            if (!d.equals(store.sp.getString("dayLimitHit", null))) store.sp.edit().putString("dayLimitHit", d).apply();
        }
    }

    /** Raises the limit by the most allowed, only until midnight; returns minutes added (0 if no more is possible today). */
    public int raiseDayLimit() {
        synchronized (store) {
            if (!canRaiseDayLimit()) return 0;
            int cur = dayLimit();
            int add = DayLimit.maxRaise(cur);
            store.sp.edit().putInt("dayLimitRaise", add).putString("dayLimitRaised", store.day()).apply();
            return add;
        }
    }

    /** Turning off is requested 06:00–10:00 (else false, nothing changes) and applies tomorrow at 06:00. */
    public boolean turnOffDayLimitTomorrow() {
        synchronized (store) {
            if (baseDayLimit() <= 0) return true;
            if (!store.loosenAllowed()) return false;
            String from = ModeHolds.until(store.now(), store.clock.zone());
            store.sp.edit().putInt("dayLimitNext", 0).putString("dayLimitFrom", from).apply();
            return true;
        }
    }

    /** Cancels a scheduled turn-off; one whose time has come is applied, not cancelled. */
    public void keepDayLimit() {
        synchronized (store) {
            baseDayLimit();
            store.sp.edit().remove("dayLimitNext").remove("dayLimitFrom").apply();
        }
    }

    /** Whether today's end-of-limit warning already came (so true is returned only the first time). */
    public boolean firstDayLimitWarning() {
        synchronized (store) {
            String d = store.day();
            if (d.equals(store.sp.getString("dayLimitWarned", null))) return false;
            store.sp.edit().putString("dayLimitWarned", d).apply();
            return true;
        }
    }
}
