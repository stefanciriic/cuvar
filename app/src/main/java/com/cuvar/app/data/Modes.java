package com.cuvar.app.data;

import com.cuvar.app.rules.ItemKey;
import com.cuvar.app.rules.DailySchedule;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Time modes: the configured ones and those in effect now. */
public final class Modes {
    private final Store store;

    Modes(Store store) {
        this.store = store;
    }

    final List<DailySchedule.Rule> schedules = new ArrayList<>();

    /** Moves the old single mode (before multiple modes) into the list's first mode, keeping choices. */
    void migrateSchedule() {
        if (store.sp.contains("schedules")) {
            return;
        }
        DailySchedule.Rule first = new DailySchedule.Rule(newScheduleId(), "Režim 1",
                store.sp.getBoolean("scheduleEnabled", false),
                store.sp.getInt("scheduleStart", 21 * 60), store.sp.getInt("scheduleEnd", 9 * 60));
        for (String pkg : Store.keysOf(store.apps)) {
            JSONObject o = store.apps.optJSONObject(pkg);
            if (o == null || !o.has("scheduled")) continue;
            if (o.optBoolean("scheduled", false)) first.apps.add(pkg);
            o.remove("scheduled");
            if (!Store.appRule(o).any()) store.apps.remove(pkg);
        }
        first.sites.addAll(store.sp.getStringSet("scheduledSites", Collections.emptySet()));
        boolean hadOld = store.sp.contains("scheduleEnabled") || !first.apps.isEmpty() || !first.sites.isEmpty();
        if (hadOld) schedules.add(first);
        store.sp.edit().putString("apps", store.apps.toString()).putString("schedules", schedulesJson())
                .remove("scheduleEnabled").remove("scheduleStart").remove("scheduleEnd")
                .remove("scheduledSites").apply();
    }

    void loadSchedules() {
        parseSchedules(store.sp.getString("schedules", "[]"), schedules);
    }

    static void parseSchedules(String json, List<DailySchedule.Rule> schedules) {
        schedules.clear();
        JSONArray arr;
        try {
            arr = new JSONArray(json);
        } catch (JSONException e) {
            arr = new JSONArray();
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            schedules.add(parseRule(o, i));
        }
    }

    /** One mode from JSON; i is the ordinal for the default name. */
    static DailySchedule.Rule parseRule(JSONObject o, int i) {
        DailySchedule.Rule r = new DailySchedule.Rule(o.optString("id", newScheduleId()),
                o.optString("name", "Režim " + (i + 1)), o.optBoolean("enabled", false),
                o.optInt("start", 21 * 60), o.optInt("end", 9 * 60));
        r.days = o.optInt("days", DailySchedule.ALL_DAYS);
        r.code = o.optBoolean("code", false); // old mode with a code, only for migration (Store.migrateCodeRegimes)
        JSONArray a = o.optJSONArray("apps");
        for (int k = 0; a != null && k < a.length(); k++) r.apps.add(a.optString(k));
        JSONArray s = o.optJSONArray("sites");
        for (int k = 0; s != null && k < s.length(); k++) r.sites.add(s.optString(k));
        return r;
    }

    String schedulesJson() {
        return schedulesJson(schedules);
    }

    static String schedulesJson(List<DailySchedule.Rule> schedules) {
        JSONArray arr = new JSONArray();
        for (DailySchedule.Rule r : schedules) {
            arr.put(ruleJson(r));
        }
        return arr.toString();
    }

    /** Mode as JSON (same format as in "schedules"). */
    static JSONObject ruleJson(DailySchedule.Rule r) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", r.id);
            o.put("name", r.name);
            o.put("enabled", r.enabled);
            o.put("start", r.start);
            o.put("end", r.end);
            o.put("days", r.days);
            o.put("code", r.code);
            o.put("apps", new JSONArray(r.apps));
            o.put("sites", new JSONArray(r.sites));
        } catch (JSONException ignored) {
            // put with a valid key and value does not throw; the data stays as it was
        }
        return o;
    }

    void saveSchedules() {
        store.sp.edit().putString("schedules", schedulesJson()).apply();
        store.enforce();
    }

    static String newScheduleId() {
        return Long.toString(System.currentTimeMillis(), 36) + Integer.toString((int) (Math.random() * 1296), 36);
    }

    /** The mode with that id, or null. */
    DailySchedule.Rule rule(String id) {
        for (DailySchedule.Rule r : schedules) if (r.id.equals(id)) return r;
        return null;
    }

    static DailySchedule.Rule copy(DailySchedule.Rule r) {
        return DailySchedule.copy(r);
    }

    /** Copies of the modes, so the screen and service don't change them behind Store's back. */
    public List<DailySchedule.Rule> schedules() {
        synchronized (store) {
            List<DailySchedule.Rule> out = new ArrayList<>();
            for (DailySchedule.Rule r : schedules) out.add(copy(r));
            return out;
        }
    }

    /** Periods in effect; one changed mode can have several segments with the same id until morning. */
    public List<DailySchedule.Rule> schedulesNow() {
        synchronized (store) {
            List<DailySchedule.Rule> out = new ArrayList<>();
            for (DailySchedule.Rule r : store.enforcedRaw()) out.add(copy(r));
            return out;
        }
    }

    public DailySchedule.Rule schedule(String id) {
        synchronized (store) {
            DailySchedule.Rule r = rule(id);
            return r == null ? null : copy(r);
        }
    }

    /** Ready-made night mode: enabled, no unlocking, the user picks the apps. */
    public static final String NIGHT_NAME = "Noćno zaključavanje";

    public DailySchedule.Rule addNightSchedule() {
        synchronized (store) {
            DailySchedule.Rule r = new DailySchedule.Rule(newScheduleId(), NIGHT_NAME, true, 22 * 60, 6 * 60);
            schedules.add(r);
            saveSchedules();
            return copy(r);
        }
    }

    public boolean hasNightSchedule() {
        synchronized (store) {
            for (DailySchedule.Rule r : schedules) if (r.name.equals(NIGHT_NAME)) return true;
            return false;
        }
    }

    /** Ready-made work hours: every day 09:00–17:00, no unlocking; doesn't block outside the period. */
    public static final String WORK_NAME = "Radno vreme";

    public DailySchedule.Rule addWorkSchedule() {
        synchronized (store) {
            DailySchedule.Rule r = new DailySchedule.Rule(newScheduleId(), WORK_NAME, true, 9 * 60, 17 * 60);
            schedules.add(r);
            saveSchedules();
            return copy(r);
        }
    }

    /** Once: existing work hours with only weekdays apply on weekends too (adds days, no weakening). */
    void workEveryDay() {
        if (store.sp.getBoolean("workEveryDay", false)) return;
        boolean changed = false;
        for (DailySchedule.Rule r : schedules) {
            if (r.name.equals(WORK_NAME) && r.days == DailySchedule.WORK_DAYS) {
                r.days = DailySchedule.ALL_DAYS;
                changed = true;
            }
        }
        if (changed) saveSchedules();
        store.sp.edit().putBoolean("workEveryDay", true).apply();
    }

    public boolean hasWorkSchedule() {
        synchronized (store) {
            for (DailySchedule.Rule r : schedules) if (r.name.equals(WORK_NAME)) return true;
            return false;
        }
    }

    public DailySchedule.Rule addSchedule() {
        synchronized (store) {
            int n = schedules.size() + 1;
            while (true) {
                boolean taken = false;
                for (DailySchedule.Rule r : schedules) if (r.name.equals("Režim " + n)) taken = true;
                if (!taken) break;
                n++;
            }
            DailySchedule.Rule r = new DailySchedule.Rule(newScheduleId(), "Režim " + n, false, 21 * 60, 9 * 60);
            schedules.add(r);
            saveSchedules();
            return copy(r);
        }
    }

    /** Whether the mode is running right now (for display). */
    public boolean scheduleActive(String id) {
        synchronized (store) {
            Calendar now = store.clock.calendarNow();
            for (DailySchedule.Rule r : store.enforced()) {
                if (r.id.equals(id) && r.active(minuteOf(now), dayOf(now))) return true;
            }
            return false;
        }
    }

    /** Configured modes into prefs, without enforce() (Store.change does that). */
    private void writeSchedules() {
        store.sp.edit().putString("schedules", schedulesJson()).apply();
    }

    /**
     * Deletes a mode. Like any loosening (Store.change): outside 06:00–10:00 returns false and changes
     * nothing, otherwise the old one applies until 06:00 tomorrow.
     */
    public boolean removeSchedule(String id) {
        synchronized (store) {
            DailySchedule.Rule r = rule(id);
            if (r == null) return true;
            return store.change(() -> {
                schedules.remove(r);
                writeSchedules();
            });
        }
    }

    /** Returns false (changes nothing) on a loosening outside 06:00–10:00. Adding, renaming always pass. */
    public boolean setSchedule(String id, String name, boolean enabled, int start, int end) {
        synchronized (store) {
            DailySchedule.Rule r = rule(id);
            if (r == null) return true;
            return store.change(() -> {
                r.name = name;
                r.enabled = enabled;
                r.start = start;
                r.end = end;
                writeSchedules();
            });
        }
    }

    public boolean setScheduleDays(String id, int days) {
        synchronized (store) {
            DailySchedule.Rule r = rule(id);
            if (r == null) return true;
            return store.change(() -> {
                r.days = days;
                writeSchedules();
            });
        }
    }

    public boolean setScheduleApp(String id, String pkg, boolean selected) {
        synchronized (store) {
            DailySchedule.Rule r = rule(id);
            if (r == null) return true;
            return store.change(() -> {
                if (selected) r.apps.add(pkg); else r.apps.remove(pkg);
                writeSchedules();
            });
        }
    }

    public boolean setScheduleSite(String id, String domain, boolean selected) {
        synchronized (store) {
            DailySchedule.Rule r = rule(id);
            if (r == null) return true;
            return store.change(() -> {
                if (selected) r.sites.add(domain); else r.sites.remove(domain);
                writeSchedules();
            });
        }
    }

    static int minuteOf(Calendar c) {
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    }

    /** 0 = Monday … 6 = Sunday. */
    static int dayOf(Calendar c) {
        return (c.get(Calendar.DAY_OF_WEEK) + 5) % 7;
    }

    /** {minute of day, day of week (0 = Monday)} by the trusted clock. */
    public int[] minuteAndDay() {
        synchronized (store) {
            Calendar now = store.clock.calendarNow();
            return new int[]{minuteOf(now), dayOf(now)};
        }
    }

    /** The mode currently blocking the app, or null. */
    public DailySchedule.Rule scheduleBlockingApp(String pkg) {
        synchronized (store) {
            Calendar now = store.clock.calendarNow();
            DailySchedule.Rule r = DailySchedule.blockingApp(store.enforced(), pkg, minuteOf(now), dayOf(now));
            return r == null ? null : copy(r);
        }
    }

    /** The mode currently blocking the host (and subdomains), or null. */
    /**
     * Whether some site is currently blocked with no unlocking: an enabled mode with sites is running
     * or some site's daily limit is used up. Then a browser where Čuvar can't see the site
     * isn't unlocked either.
     */
    public boolean hardSiteBlockNow() {
        synchronized (store) {
            Calendar now = store.clock.calendarNow();
            int m = minuteOf(now), d = dayOf(now);
            for (DailySchedule.Rule r : store.enforced()) if (!r.sites.isEmpty() && r.active(m, d)) return true;
            for (String dom : store.siteKeysNow()) {
                int limit = store.siteLimitNow(dom);
                if (limit > 0 && store.usedShared(ItemKey.site(dom)) >= limit * 60000L) return true;
            }
            return false;
        }
    }

    public DailySchedule.Rule scheduleBlockingSite(String host) {
        synchronized (store) {
            Calendar now = store.clock.calendarNow();
            DailySchedule.Rule r = DailySchedule.blockingSite(store.enforced(), host, minuteOf(now), dayOf(now));
            return r == null ? null : copy(r);
        }
    }

    /** Modes running right now (whether or not they have apps or sites). */
    public List<DailySchedule.Rule> activeSchedules() {
        synchronized (store) {
            Calendar now = store.clock.calendarNow();
            List<DailySchedule.Rule> out = new ArrayList<>();
            for (DailySchedule.Rule r : store.enforcedRaw()) {
                if (r.active(minuteOf(now), dayOf(now))) out.add(copy(r));
            }
            return out;
        }
    }
}
