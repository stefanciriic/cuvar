package com.cuvar.app.data;

import com.cuvar.app.rules.ItemKey;
import com.cuvar.app.rules.DailySchedule;
import com.cuvar.app.rules.FixedPeriods;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Time modes. */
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
        store.change(this::writeSchedules);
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

    public DailySchedule.Rule schedule(String id) {
        synchronized (store) {
            DailySchedule.Rule r = rule(id);
            return r == null ? null : copy(r);
        }
    }

    /** Ready-made modes with a fixed period and days (FixedPeriods); the user picks the apps and sites. */
    public static final String NIGHT_NAME = FixedPeriods.NIGHT_NAME;
    public static final String WORK_NAME = FixedPeriods.WORK_NAME;

    public DailySchedule.Rule addNightSchedule() {
        return addFixed(NIGHT_NAME);
    }

    public DailySchedule.Rule addWorkSchedule() {
        return addFixed(WORK_NAME);
    }

    public boolean hasNightSchedule() {
        return named(NIGHT_NAME) != null;
    }

    public boolean hasWorkSchedule() {
        return named(WORK_NAME) != null;
    }

    /** The existing one if already there (e.g. a double tap), so there are no duplicates. */
    private DailySchedule.Rule addFixed(String name) {
        synchronized (store) {
            DailySchedule.Rule r = named(name);
            if (r == null) {
                r = FixedPeriods.create(newScheduleId(), name);
                schedules.add(r);
                saveSchedules();
            }
            return copy(r);
        }
    }

    private DailySchedule.Rule named(String name) {
        synchronized (store) {
            for (DailySchedule.Rule r : schedules) if (r.name.equals(name)) return r;
            return null;
        }
    }

    /** On load: once takes over existing modes under the reserved names, then always turns them on with the fixed periods. */
    void fixPeriods() {
        boolean first = !store.sp.getBoolean("fixedPeriods", false);
        boolean changed = first && FixedPeriods.adopt(schedules);
        changed |= FixedPeriods.apply(schedules);
        if (changed) saveSchedules();
        if (first) store.sp.edit().putBoolean("fixedPeriods", true).remove("workEveryDay").apply();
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

    /** Modes into prefs; only inside Store.change, which clears the rule caches. */
    private void writeSchedules() {
        store.sp.edit().putString("schedules", schedulesJson()).apply();
    }

    /** Deletes a mode, at once even while it is running; a fixed one (FixedPeriods) stays. */
    public void removeSchedule(String id) {
        synchronized (store) {
            DailySchedule.Rule r = rule(id);
            if (r == null || FixedPeriods.fixed(r.name)) return;
            store.change(() -> {
                schedules.remove(r);
                writeSchedules();
            });
        }
    }

    /** A fixed mode (FixedPeriods) does not change: always on, with its name and period. */
    public void setSchedule(String id, String name, boolean enabled, int start, int end) {
        synchronized (store) {
            DailySchedule.Rule r = rule(id);
            if (r == null || FixedPeriods.fixed(r.name)) return;
            store.change(() -> {
                r.name = FixedPeriods.rename(r.name, name);
                r.enabled = enabled;
                r.start = start;
                r.end = end;
                writeSchedules();
            });
        }
    }

    public void setScheduleDays(String id, int days) {
        synchronized (store) {
            DailySchedule.Rule r = rule(id);
            if (r == null || FixedPeriods.fixed(r.name)) return;
            store.change(() -> {
                r.days = days;
                writeSchedules();
            });
        }
    }

    /** Adding always works; removing from a running fixed mode (FixedPeriods) is refused: returns false. */
    public boolean setScheduleApp(String id, String pkg, boolean selected) {
        synchronized (store) {
            DailySchedule.Rule r = rule(id);
            if (r == null) return true;
            int[] now = minuteAndDay();
            if (!selected && r.apps.contains(pkg) && !FixedPeriods.removable(r, pkg, now[0], now[1])) return false;
            store.change(() -> {
                if (selected) r.apps.add(pkg); else r.apps.remove(pkg);
                writeSchedules();
            });
            return true;
        }
    }

    /** Like setScheduleApp. */
    public boolean setScheduleSite(String id, String domain, boolean selected) {
        synchronized (store) {
            DailySchedule.Rule r = rule(id);
            if (r == null) return true;
            int[] now = minuteAndDay();
            if (!selected && r.sites.contains(domain) && FixedPeriods.locked(r, now[0], now[1])) return false;
            store.change(() -> {
                if (selected) r.sites.add(domain); else r.sites.remove(domain);
                writeSchedules();
            });
            return true;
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
            for (DailySchedule.Rule r : schedules) {
                if (r.active(minuteOf(now), dayOf(now))) out.add(copy(r));
            }
            return out;
        }
    }
}
