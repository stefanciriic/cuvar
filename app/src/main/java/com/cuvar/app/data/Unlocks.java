package com.cuvar.app.data;

import com.cuvar.app.rules.CodeAttempts;
import com.cuvar.app.rules.DailyCode;
import com.cuvar.app.rules.UnlockStreak;
import com.cuvar.app.rules.UnlockTimer;

import android.os.SystemClock;

import java.security.SecureRandom;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/** Daily code, unlocking with a pause, emergency unlock and counting of unlocks. */
public final class Unlocks {
    private final Store store;

    Unlocks(Store store) {
        this.store = store;
    }

    final CodeAttempts codeTries = new CodeAttempts();
    JSONObject unlocks; // "app:paket" / "site:domen" -> when it was unlocked with the PIN
    JSONObject emergency; // emergency unlock: how many were used today and what is unlocked
    boolean stampMoved;        // elapsed() moved the stamp after a restart, it needs to be saved

    /** Restores the attempts and the short block after the process restarts too. */
    void loadCodeLockout() {
        JSONObject o = Store.parse(store.sp.getString("codeLockout", "{}"));
        codeTries.fails = Math.max(0, o.optInt("fails", 0));
        boolean sameBoot = store.boot != -1 && o.optInt("boot", -2) == store.boot;
        codeTries.blockedUntil = CodeAttempts.restore(o.optLong("wall", 0L), o.optLong("el", 0L), sameBoot,
                store.now(), SystemClock.elapsedRealtime());
    }

    void saveCodeLockout() {
        long now = store.now();
        long left = codeTries.waitLeft(SystemClock.elapsedRealtime());
        try {
            JSONObject o = new JSONObject();
            o.put("fails", codeTries.fails);
            o.put("wall", now + left);
            o.put("el", SystemClock.elapsedRealtime() + left);
            o.put("boot", store.boot);
            store.sp.edit().putString("codeLockout", o.toString()).apply();
        } catch (JSONException ignored) {
            // put with a valid key and value does not throw; the data stays as it was
        }
    }

    /** Returns null if the daily code is right, else a message. Valid 17:00-22:00; 5 errors, 30 s wait. */
    public String tryCode(String code) {
        synchronized (store) {
            long now = SystemClock.elapsedRealtime();
            if (codeTries.expire(now)) saveCodeLockout();
            long wait = codeTries.waitLeft(now);
            if (wait > 0) {
                return "Previše pokušaja. Sačekaj " + CodeAttempts.waitSeconds(wait) + " s";
            }
            if (!dailyCodeVisible()) {
                return "Dnevna šifra važi od " + DailyCode.CHANGE_HOUR + ":00 do " + DailyCode.LOCK_HOUR + ":00";
            }
            if (dailyCode().equals(code)) {
                codeTries.success();
                saveCodeLockout();
                saveCodeUse(DailyCode.nextUse(codeKey(), codeDay(), codeUse()));
                return null;
            }
            boolean blocked = codeTries.fail(now);
            saveCodeLockout();
            return blocked ? "Previše pokušaja. Sačekaj " + CodeAttempts.WAIT_MS / 1000 + " s" : "Pogrešna šifra. Posle svakog otključavanja Čuvar pokazuje novu.";
        }
    }

    /** How long use is allowed after unlocking with the code. */
    public static final long UNLOCK_USE_MS = UnlockTimer.USE_MS;

    /** How long after that no unlocking at all is possible. */
    public static final long UNLOCK_COOLDOWN_MS = UnlockTimer.COOLDOWN_MS;

    /** Remembers the item was just unlocked; unlocking again during the pause does not move the time. */
    public void startUnlock(String key) {
        synchronized (store) {
            if (sinceUnlock(key) >= 0) {
                return;
            }
            saveUnlock(key, 0);
            countUnlock();
        }
    }

    /** Records one unlock (by code or emergency) on today; kept for 70 days. */
    void countUnlock() {
        unlockSince();
        JSONObject o = Store.parse(store.sp.getString("unlockDays", "{}"));
        String d = store.day();
        try {
            o.put(d, o.optInt(d, 0) + 1);
        } catch (JSONException e) {
            return;
        }
        List<String> days = Store.keysOf(o);
        Collections.sort(days);
        while (days.size() > 70) o.remove(days.remove(0));
        store.sp.edit().putString("unlockDays", o.toString()).apply();
    }

    /** How many times there was an unlock today (by code or emergency). */
    public int unlocksToday() {
        synchronized (store) {
            Integer n = unlockDays().get(store.day());
            return n == null ? 0 : n;
        }
    }

    /** Number of unlocks per day ("yyyyMMdd"). */
    public Map<String, Integer> unlockDays() {
        synchronized (store) {
            JSONObject o = Store.parse(store.sp.getString("unlockDays", "{}"));
            Map<String, Integer> out = new HashMap<>();
            for (String k : Store.keysOf(o)) out.put(k, o.optInt(k, 0));
            return out;
        }
    }

    /** The day since which unlocks are counted; the first call sets it to today. */
    public String unlockSince() {
        synchronized (store) {
            String s = store.sp.getString("unlockSince", null);
            if (s == null) {
                s = store.day();
                store.sp.edit().putString("unlockSince", s).apply();
            }
            return s;
        }
    }

    public int unlockStreak() {
        synchronized (store) {
            return UnlockStreak.current(unlockDays(), store.day(), unlockSince());
        }
    }

    /** How much of the 5 minutes of use is left (0 if not unlocked). */
    public long unlockLeft(String key) {
        synchronized (store) {
            return UnlockTimer.useLeft(sinceUnlock(key));
        }
    }

    /**
     * How much is left until the end of the pause in which unlocking is not possible (0 if no pause).
     * The pause covers everything: while any unlock or pause runs, the PIN unlocks nothing else.
     */
    public long cooldownLeft(String key) {
        synchronized (store) {
            long left = 0;
            for (String k : Store.keysOf(unlocks)) {
                left = Math.max(left, UnlockTimer.cooldownFor(sinceUnlock(k), k.equals(key)));
            }
            return left;
        }
    }

    /** How long any unlock and pause still last; until then existing rules cannot be changed. */
    public long unlockBusyLeft() {
        synchronized (store) {
            long left = 0;
            for (String k : Store.keysOf(unlocks)) {
                left = Math.max(left, UnlockTimer.busyLeft(sinceUnlock(k)));
            }
            return left;
        }
    }

    /** The longest remaining use time after unlocking anything (0 if nothing is unlocked). */
    public long unlockUseLeft() {
        synchronized (store) {
            long left = 0;
            for (String k : Store.keysOf(unlocks)) {
                left = Math.max(left, unlockLeft(k));
            }
            return left;
        }
    }

    /**
     * How much time has passed since the unlock, or -1 if the pause is over too.
     * Within the same phone boot it is measured by time since boot, so moving the clock does not help.
     * After a restart it is measured by trusted time (see now()), so moving the clock and restarting
     * does not help either.
     */
    long sinceUnlock(String key) {
        JSONObject o = unlocks.optJSONObject(key);
        if (o == null) {
            return -1;
        }
        long since;
        if (store.boot != -1 && o.optInt("boot", -2) == store.boot) {
            since = SystemClock.elapsedRealtime() - o.optLong("el", 0L);
        } else {
            since = UnlockTimer.sinceAfterRestart(store.now(), o.optLong("wall", 0L));
            saveUnlock(key, since); // from now on it is measured by time since boot again
        }
        since = Math.max(0L, since);
        if (UnlockTimer.finished(since)) {
            unlocks.remove(key);
            store.sp.edit().putString("unlocks", unlocks.toString()).apply();
            return -1;
        }
        return since;
    }

    /** How long an emergency unlock lasts. The only exception to the pause after unlocking. */
    public static final long EMERGENCY_MS = 10 * 60000L;

    /** How many emergency unlocks are allowed per day; the counter resets at midnight. */
    public static final int EMERGENCY_PER_DAY = 1;

    /** Whether an emergency unlock is still left today. */
    public boolean emergencyAvailable() {
        synchronized (store) {
            return emergency().optInt("used", 0) < EMERGENCY_PER_DAY;
        }
    }

    /** How much is left of this item's emergency unlock (0 if there is none). */
    public long emergencyLeft(String key) {
        synchronized (store) {
            JSONObject o = emergency();
            JSONObject at = o.optJSONObject("at");
            if (at == null || !key.equals(o.optString("key"))) {
                return 0;
            }
            long since = elapsed(at, EMERGENCY_MS);
            if (since >= EMERGENCY_MS) {
                o.remove("at");
                o.remove("key");
                saveEmergency();
                return 0;
            }
            if (stampMoved) {
                saveEmergency();
            }
            return EMERGENCY_MS - since;
        }
    }

    /** Uses up one emergency unlock for the item; returns false if none is left today. */
    public boolean startEmergency(String key) {
        synchronized (store) {
            if (!emergencyAvailable()) {
                return false;
            }
            JSONObject o = emergency();
            try {
                if (!o.has("day")) {
                    // The time left until midnight is stored, so moving the clock does not bring the new day sooner.
                    Calendar midnight = store.clock.calendarNow(); // trusted time, not the phone clock
                    midnight.add(Calendar.DAY_OF_MONTH, 1);
                    midnight.set(Calendar.HOUR_OF_DAY, 0);
                    midnight.set(Calendar.MINUTE, 0);
                    midnight.set(Calendar.SECOND, 0);
                    midnight.set(Calendar.MILLISECOND, 0);
                    o.put("day", stamp());
                    o.put("toMidnight", midnight.getTimeInMillis() - store.now());
                }
                o.put("used", o.optInt("used", 0) + 1);
                o.put("key", key);
                o.put("at", stamp());
            } catch (JSONException e) {
                return false;
            }
            saveEmergency();
            countUnlock();
            return true;
        }
    }

    /** The emergency unlock record; after midnight the counter starts over, a started unlock continues. */
    JSONObject emergency() {
        JSONObject day = emergency.optJSONObject("day");
        if (day != null) {
            long since = elapsed(day, 0L);
            if (since >= emergency.optLong("toMidnight", 0L)) {
                emergency.remove("day");
                emergency.remove("toMidnight");
                emergency.remove("used");
                saveEmergency();
            } else if (stampMoved) {
                saveEmergency();
            }
        }
        return emergency;
    }

    void saveEmergency() {
        store.sp.edit().putString("emergency", emergency.toString()).apply();
    }

    /** A timestamp measured the same way as unlocking: since phone boot, after a restart by trusted time. */
    JSONObject stamp() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("wall", store.now());
        o.put("el", SystemClock.elapsedRealtime());
        o.put("boot", store.boot);
        return o;
    }

    /**
     * How much time has passed since the stamp; after a restart the stamp is moved
     * to measure from boot again. If the clock was set back in the meantime, ifBack is used.
     */
    long elapsed(JSONObject t, long ifBack) {
        stampMoved = false;
        long since;
        if (store.boot != -1 && t.optInt("boot", -2) == store.boot) {
            since = SystemClock.elapsedRealtime() - t.optLong("el", 0L);
        } else {
            since = store.now() - t.optLong("wall", 0L);
            if (since < 0) {
                since = ifBack;
            }
            try {
                t.put("wall", store.now() - since);
                t.put("el", SystemClock.elapsedRealtime() - since);
                t.put("boot", store.boot);
                stampMoved = true;
            } catch (JSONException ignored) {
                // put with a valid key and value does not throw; the data stays as it was
            }
        }
        return Math.max(0L, since);
    }

    void saveUnlock(String key, long since) {
        try {
            JSONObject o = new JSONObject();
            o.put("wall", store.now() - since);
            o.put("el", SystemClock.elapsedRealtime() - since);
            o.put("boot", store.boot);
            unlocks.put(key, o);
        } catch (JSONException ignored) {
            // put with a valid key and value does not throw; the data stays as it was
        }
        store.sp.edit().putString("unlocks", unlocks.toString()).apply();
    }

    /** The code is shown and valid only from 17:00 to 22:00. */
    public boolean dailyCodeVisible() {
        synchronized (store) {
            int h = store.clock.calendarNow().get(Calendar.HOUR_OF_DAY);
            return h >= DailyCode.CHANGE_HOUR && h < DailyCode.LOCK_HOUR;
        }
    }

    /** The code valid now (from 17:00 to 17:00 the next day, by trusted time). */
    public String dailyCode() {
        synchronized (store) {
            return DailyCode.code(codeKey(), codeDay(), codeUse());
        }
    }

    private String codeDay() {
        return DailyCode.dayKey(store.now(), store.clock.zone());
    }

    /** How many codes of the current code day have already been used; a new day starts from 0. */
    private int codeUse() {
        JSONObject o = Store.parse(store.sp.getString("codeUse", "{}"));
        return codeDay().equals(o.optString("day")) ? Math.max(0, o.optInt("n", 0)) : 0;
    }

    private void saveCodeUse(int n) {
        try {
            JSONObject o = new JSONObject();
            o.put("day", codeDay());
            o.put("n", n);
            store.sp.edit().putString("codeUse", o.toString()).apply();
        } catch (JSONException ignored) {
            // put with a valid key and value does not throw; the previous code stays
        }
    }

    /** Secret key for the daily code, random and only on this phone (no backup). */
    byte[] codeKey() {
        String hex = store.sp.getString("codeKey", null);
        if (hex == null || hex.length() != 64) {
            byte[] k = new byte[32];
            new SecureRandom().nextBytes(k);
            StringBuilder sb = new StringBuilder();
            for (byte b : k) sb.append(String.format(Locale.US, "%02x", b & 0xff));
            hex = sb.toString();
            store.sp.edit().putString("codeKey", hex).apply();
        }
        byte[] out = new byte[32];
        for (int i = 0; i < 32; i++) out[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        return out;
    }
}
