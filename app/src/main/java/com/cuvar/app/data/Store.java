package com.cuvar.app.data;

import com.cuvar.app.rules.AppRule;
import com.cuvar.app.rules.CodeRegimeMigration;
import com.cuvar.app.rules.ItemKey;
import com.cuvar.app.rules.NameList;
import com.cuvar.app.rules.DailyCode;
import com.cuvar.app.rules.DayLimit;
import com.cuvar.app.rules.DailySchedule;
import com.cuvar.app.rules.DomainRules;
import com.cuvar.app.rules.EnforcedRules;
import com.cuvar.app.rules.ModeHolds;
import com.cuvar.app.rules.RuleMerge;
import com.cuvar.app.rules.UsageCalendar;
import com.cuvar.app.ui.Ui;
import com.cuvar.app.web.Links;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** All settings and measured time. Stored only on the phone. */
public final class Store {
    private static Store instance;

    public static synchronized Store get(Context c) {
        if (instance == null) {
            instance = new Store(c.getApplicationContext());
        }
        return instance;
    }

    public final Focus focus = new Focus(this);
    public final Clock clock = new Clock(this);
    public final Unlocks unlock = new Unlocks(this);
    public final Modes modes = new Modes(this);
    public final UsageLog usageLog = new UsageLog(this);
    public final DayLimits dayLimits = new DayLimits(this);
    public final GuardLog guardLog = new GuardLog(this);
    public final Sessions sessions = new Sessions(this);
    final SharedPreferences sp;
    final JSONObject apps;   // package -> {lock, limit}
    final JSONObject sites;  // domain -> {limit}
    // The rules the service actually applies. Tightening applies at once, loosening only from the next day:
    // the stricter version stays here until the day changes (see enforce()).
    JSONObject eApps;
    JSONObject eSites;
    final List<DailySchedule.Rule> eSchedules = new ArrayList<>();
    /** Requested loosenings: the setting from before the request holds until tomorrow 06:00 (ModeHolds). */
    final List<ModeHolds.Hold> holds = new ArrayList<>();
    final JSONObject links;   // package -> domain of its site; "" = a known pair that was split (see Links)
    final Set<String> eLinks = new HashSet<>(); // "package|domain" pairs that apply now
    List<DailySchedule.Rule> expanded;           // modes in effect, with linked items
    String eDay;
    boolean eNight;
    boolean eProtect;
    /** Apps the night block does not lock, as currently in effect. */
    final Set<String> eNightFree = new HashSet<>();
    /** Apps outside the total daily limit, as currently in effect. */
    final Set<String> eDayFree = new HashSet<>();
    boolean dirty;
    long lastSave;
    final int boot;          // phone boot number, -1 if unknown

    private Store(Context c) {
        sp = c.getSharedPreferences("cuvar", Context.MODE_PRIVATE);
        clock.resolver = c.getContentResolver();
        boot = bootCount(c);
        clock.startClock();
        unlock.unlocks = parse(sp.getString("unlocks", "{}"));
        unlock.emergency = parse(sp.getString("emergency", "{}"));
        focus.loadFocus();
        unlock.loadCodeLockout();
        apps = parse(sp.getString("apps", "{}"));
        sites = parse(sp.getString("sites", "{}"));
        links = parse(sp.getString("links", "{}"));
        usageLog.usage = parse(sp.getString("usage", "{}"));
        usageLog.opens = parse(sp.getString("opens", "{}"));
        sessions.sessions = parse(sp.getString("sessions", "{}"));
        usageLog.dropSiteHistory();
        modes.migrateSchedule();
        modes.loadSchedules();
        modes.workEveryDay();
        usageLog.prune();
        loadEnforced();
        migrateRemovals();
        dayLimits.countOnlyGuarded(c);
        if (sp.contains("pin")) sp.edit().remove("pin").apply(); // the PIN no longer exists, only the daily code unlocks
        if (sp.contains("notifDays")) sp.edit().remove("notifDays").remove("notifSince").apply(); // notification counting has been removed
    }

    static JSONObject parse(String s) {
        try {
            return new JSONObject(s == null ? "{}" : s);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    static List<String> keysOf(JSONObject o) {
        List<String> out = new ArrayList<>();
        Iterator<String> it = o.keys();
        while (it.hasNext()) {
            out.add(it.next());
        }
        return out;
    }

    /** Trusted current time in milliseconds (see Clock). Rules take time only from here. */
    public long now() {
        return clock.now();
    }

    // ---------- Phone boot ----------

    static int bootCount(Context c) {
        try {
            return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (Throwable t) {
            return -1;
        }
    }

    // ---------- Apps ----------

    /** App rule from the saved JSON (null = no rule). */
    static AppRule appRule(JSONObject o) {
        if (o == null) return AppRule.NONE;
        return new AppRule(o.optBoolean("lock", false), o.optInt("limit", 0), o.optInt("opens", 0), o.optInt("session", 0));
    }

    static JSONObject toJson(AppRule r) throws JSONException {
        return new JSONObject().put("lock", r.lock).put("limit", r.limit).put("opens", r.opens).put("session", r.session);
    }

    /** The configured app rule. */
    public synchronized AppRule appRule(String pkg) {
        return appRule(apps.optJSONObject(pkg));
    }

    /** The app rule in effect now (without the linked site). */
    synchronized AppRule appRuleNow(String pkg) {
        return appRule(enforcedApps().optJSONObject(pkg));
    }

    public synchronized boolean appLock(String pkg) {
        return appRule(pkg).lock;
    }

    public synchronized int appLimit(String pkg) {
        return appRule(pkg).limit;
    }

    /** How many times a day the app may be opened (0 = unlimited). */
    public synchronized int appOpens(String pkg) {
        return appRule(pkg).opens;
    }

    /** Longest use in one stretch, in minutes (0 = unlimited). */
    public synchronized int appSession(String pkg) {
        return appRule(pkg).session;
    }

    /** Apps whose daily limit is used up today. */
    public synchronized List<String> appsOverLimit() {
        List<String> out = new ArrayList<>();
        for (String pkg : appKeysNow()) {
            int limit = appLimitNow(pkg);
            int max = appOpensNow(pkg);
            if ((limit > 0 && usedShared(pkg) >= limit * 60000L) || (max > 0 && usageLog.opensToday(ItemKey.app(pkg)) >= max)) out.add(pkg);
        }
        return out;
    }

    /** Listed sites whose daily limit is used up today (without the always blocked ones). */
    public synchronized List<String> sitesOverLimit() {
        List<String> out = new ArrayList<>();
        for (String d : siteKeysNow()) {
            int limit = siteLimitNow(d);
            if (limit > 0 && usedShared(ItemKey.site(d)) >= limit * 60000L) out.add(d);
        }
        return out;
    }

    public synchronized boolean hasAppRule(String pkg) {
        return apps.has(pkg);
    }

    /** Apps with a PIN or a daily limit. */
    public synchronized List<String> appList() {
        return keysOf(apps);
    }

    public synchronized List<String> appListNow() {
        return keysOf(enforcedApps());
    }

    /** Returns false (and changes nothing) if it is a loosening outside 06:00–10:00 (see change). */
    public synchronized boolean setApp(String pkg, boolean lock, int limitMin, int maxOpens, int sessionMin) {
        return change(() -> {
            AppRule r = new AppRule(lock, limitMin, maxOpens, sessionMin);
            if (!r.any()) {
                apps.remove(pkg);
            } else {
                try {
                    apps.put(pkg, toJson(r));
                } catch (JSONException ignored) {
                    // put with a valid key and value does not throw; the data stays as it was
                }
            }
            sp.edit().putString("apps", apps.toString()).apply();
        });
    }

    // ---------- Protection against turning off ----------

    /** Configured protection: Čuvar won't let its Accessibility settings, app info or uninstall open. */
    public synchronized boolean protectSelf() {
        return sp.getBoolean("protect", false);
    }

    /** Turning on applies at once; turning off is requested 06:00–10:00, applies tomorrow (else false). */
    public synchronized boolean setProtectSelf(boolean on) {
        return change(() -> sp.edit().putBoolean("protect", on).apply());
    }

    /** Whether the protection is in effect now. */
    public synchronized boolean protectNow() {
        roll();
        return eApps == null ? protectSelf() : eProtect;
    }

    // The service asks for these rules several times per screen check, and they rarely change: computed
    // once, cleared when rules in effect change (saveEnforced). Not cached before load (eApps == null).
    Set<String> cacheAppKeys, cacheSiteKeys, cacheGuarded;
    Boolean cacheSiteRules;

    void clearRuleCache() {
        expanded = null;
        cacheAppKeys = null;
        cacheSiteKeys = null;
        cacheGuarded = null;
        cacheSiteRules = null;
    }

    /** All apps that currently have some rule (lock, limit or time mode). */
    public synchronized Set<String> guardedApps() {
        roll();
        if (eApps != null && cacheGuarded != null) return new HashSet<>(cacheGuarded);
        Set<String> out = new HashSet<>(appKeysNow());
        for (DailySchedule.Rule r : enforced()) if (r.enabled) out.addAll(r.apps);
        if (eApps != null) cacheGuarded = out;
        return new HashSet<>(out);
    }

    /** Whether there is any rule for sites (the list or an enabled mode with sites). */
    public synchronized boolean hasSiteRules() {
        roll();
        if (eApps != null && cacheSiteRules != null) return cacheSiteRules;
        boolean any = !siteKeysNow().isEmpty();
        for (DailySchedule.Rule r : enforced()) if (r.enabled && !r.sites.isEmpty()) any = true;
        if (eApps != null) cacheSiteRules = any;
        return any;
    }

    // ---------- Calls always get through ----------

    /** Messaging apps whose calls (voice and video) always get through, no rule stops them. */
    public static final Set<String> CALL_APPS_DEFAULT = new java.util.HashSet<>(java.util.Arrays.asList(
            "com.whatsapp", "com.whatsapp.w4b", "com.viber.voip", "org.telegram.messenger",
            "org.thoughtcrime.securesms", "com.facebook.orca", "com.facebook.mlite"));

    /** Whether this app's call screen gets through all rules (night, limit, mode, pause). */
    public synchronized boolean callsPass(String pkg) {
        Set<String> s = sp.getStringSet("callsPass", null);
        return s == null ? CALL_APPS_DEFAULT.contains(pkg) : s.contains(pkg);
    }

    /** Applies at once both ways: only the call screen gets through, messages stay under the rules. */
    public synchronized void setCallsPass(String pkg, boolean on) {
        Set<String> s = sp.getStringSet("callsPass", null);
        Set<String> next = new java.util.HashSet<>(s == null ? CALL_APPS_DEFAULT : s);
        if (on) next.add(pkg); else next.remove(pkg);
        sp.edit().putStringSet("callsPass", next).apply();
    }

    // ---------- Night block ----------

    /**
     * The general night block (everything under rules 22–06) was removed on 11. 11. 2026: at night only
     * the „Noćno zaključavanje“ mode applies. An old enabled block still applies until the first 06:00
     * (eNight), like any loosening.
     */
    public synchronized boolean nightBlock() {
        return false;
    }

    public synchronized boolean nightBlockNow() {
        roll();
        return eApps == null ? nightBlock() : eNight;
    }

    /** Configured apps without the night block. */
    public synchronized Set<String> nightFree() {
        return new HashSet<>(sp.getStringSet("nightFree", Collections.emptySet()));
    }

    /** Restoring the block applies at once; an exception is asked 06–10:00, applies tomorrow (else false). */
    public synchronized boolean setNightFree(String pkg, boolean free) {
        return change(() -> {
            Set<String> next = nightFree();
            if (free) next.add(pkg); else next.remove(pkg);
            sp.edit().putStringSet("nightFree", next).apply();
        });
    }

    /** Configured apps (package) and sites ("site:domain") outside the total daily limit. */
    public synchronized Set<String> dayFree() {
        return new HashSet<>(sp.getStringSet("dayFree", Collections.emptySet()));
    }

    /** setDayFree result: refused outside 06:00–10:00. */
    public static final int REFUSED = -1;
    public static final int LATER = 0;
    public static final int NOW = 1;

    /**
     * Removing an exception from the total limit applies at once. An exception is requested 06:00–10:00
     * (else REFUSED); it applies at once for one app a day (DayLimit.freeNow, day by the trusted clock,
     * NOW), the others later (LATER).
     */
    public synchronized int setDayFree(String pkg, boolean free) {
        boolean ok = change(() -> {
            Set<String> next = dayFree();
            if (free) next.add(pkg); else next.remove(pkg);
            sp.edit().putStringSet("dayFree", next).apply();
        });
        if (!ok) return REFUSED;
        if (!dayFreeNow(pkg, free)) return LATER;
        // The exception already applies: all snapshots get it, so the morning cut doesn't drop it for a day.
        if (free && !holds.isEmpty()) {
            List<ModeHolds.Hold> next = new ArrayList<>();
            for (ModeHolds.Hold h : holds) next.add(new ModeHolds.Hold(h.until, ModeHolds.withDayFree(h.rules, pkg)));
            holds.clear();
            holds.addAll(next);
            saveHolds();
        }
        return NOW;
    }

    private boolean dayFreeNow(String pkg, boolean free) {
        if (!free || eApps == null || eDayFree.contains(pkg)) return true;
        String today = day();
        if (!DayLimit.freeNow(sp.getString("dayFreeNowDay", null), sp.getString("dayFreeNowPkg", null), today, pkg)) return false;
        // It is in the configured set too, so enforce() (the cut) doesn't remove it.
        eDayFree.add(pkg);
        sp.edit().putString("dayFreeNowDay", today).putString("dayFreeNowPkg", pkg).apply();
        saveEnforced();
        return true;
    }

    /** Apps outside the total daily limit, as currently in effect. */
    public synchronized Set<String> dayFreeNow() {
        roll();
        return new HashSet<>(eApps == null ? dayFree() : eDayFree);
    }

    /** Whether the app is currently outside the total daily limit. */
    public synchronized boolean dayLimitFree(String pkg) {
        roll();
        return (eApps == null ? dayFree() : eDayFree).contains(pkg);
    }

    /** Whether the night block currently locks this app. */
    public synchronized boolean nightBlocksApp(String pkg) {
        if (!nightActive()) return false;
        roll();
        return !(eApps == null ? nightFree() : eNightFree).contains(pkg);
    }

    /** Whether the night block is running: from 22:00 to 06:00 everything under rules is locked. */
    public synchronized boolean nightActive() {
        boolean on = nightBlockNow();
        int h = clock.calendarNow().get(Calendar.HOUR_OF_DAY);
        return on && (h >= DailyCode.LOCK_HOUR || h < DailyCode.NIGHT_END_HOUR);
    }

    // ---------- Sites ----------

    public synchronized List<String> siteList() {
        List<String> l = keysOf(sites);
        Collections.sort(l);
        return l;
    }

    public synchronized List<String> siteListNow() {
        List<String> out = keysOf(enforcedSites());
        Collections.sort(out);
        return out;
    }

    /** Limit in minutes; 0 = always blocked; -1 = the site is not on the list. */
    public synchronized int siteLimit(String domain) {
        JSONObject o = sites.optJSONObject(domain);
        return o == null ? -1 : o.optInt("limit", 0);
    }

    /** Returns false (and changes nothing) if it is a loosening outside 06:00–10:00. */
    public synchronized boolean setSite(String domain, int limitMin) {
        return change(() -> {
            try {
                JSONObject o = new JSONObject();
                o.put("limit", Math.max(0, limitMin));
                sites.put(domain, o);
            } catch (JSONException ignored) {
                // put with a valid key and value does not throw; the data stays as it was
            }
            sp.edit().putString("sites", sites.toString()).apply();
        });
    }

    /** Returns false (and changes nothing) outside 06:00–10:00. */
    public synchronized boolean removeSite(String domain) {
        return change(() -> {
            sites.remove(domain);
            sp.edit().putString("sites", sites.toString()).apply();
        });
    }

    /**
     * „Ukloni iz pravila“: removes the app and sites from all configured rules and modes. Like any
     * loosening, it is requested 06:00–10:00 (else false, nothing changes) and applies tomorrow;
     * shown in „Zakazane promene“.
     */
    public synchronized boolean removeFromRules(String pkg, java.util.Collection<String> domains) {
        return change(() -> removeNoSave(pkg, domains), true);
    }

    private void removeNoSave(String pkg, Collection<String> domains) {
        if (pkg != null) apps.remove(pkg);
        for (String d : domains) sites.remove(d);
        for (DailySchedule.Rule r : modes.schedules) {
            if (pkg != null) r.apps.remove(pkg);
            r.sites.removeAll(domains);
        }
        sp.edit().putString("apps", apps.toString()).putString("sites", sites.toString())
                .putString("schedules", modes.schedulesJson()).apply();
    }

    /** Migration: old removal requests (awaiting confirmation) become removal from the next 06:00. */
    private void migrateRemovals() {
        JSONArray a = parseArray(sp.getString("removals", null));
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Set<String> doms = new HashSet<>();
            JSONArray s = o.optJSONArray("sites");
            for (int j = 0; s != null && j < s.length(); j++) {
                String d = s.optString(j, "");
                if (!d.isEmpty()) doms.add(d);
            }
            String pkg = o.optString("pkg", "");
            if (!pkg.isEmpty() || !doms.isEmpty()) {
                // The old request has already waited: accepted without the window check, with the same wait.
                String p = pkg.isEmpty() ? null : pkg;
                change(() -> removeNoSave(p, doms), false);
            }
        }
        if (sp.contains("removals")) sp.edit().remove("removals").apply();
    }

    // ---------- Day ----------

    /** Key of today ("yyyyMMdd") by trusted time, so moving the clock doesn't reset daily limits. */
    public synchronized String day() {
        Calendar c = clock.calendarNow();
        return UsageCalendar.dayKey(c);
    }

    // ---------- Whether an item is under a rule ----------

    /** Whether the app is under some rule: locked, with a limit or in an enabled mode. */
    public synchronized boolean appGuarded(String pkg) {
        if (appKeysNow().contains(pkg)) return true;
        for (DailySchedule.Rule r : enforced()) if (r.enabled && r.apps.contains(pkg)) return true;
        return false;
    }

    /** Domain from the list or from an enabled mode that covers the host, or null. */
    public synchronized String siteGuarded(String host) {
        String best = matchSiteNow(host);
        for (DailySchedule.Rule r : enforced()) {
            if (!r.enabled) continue;
            String d = DailySchedule.matchDomain(host, r.sites);
            if (d != null && (best == null || d.length() > best.length())) best = d;
        }
        return best;
    }

    /**
     * Whether the total daily limit counts and locks the app: it has its own rule now (lock, limit…)
     * and is not outside the limit. An app that is only in a mode is not.
     */
    public synchronized boolean dayLimitApp(String pkg) {
        return appKeysNow().contains(pkg) && !dayLimitFree(pkg);
    }

    /** Apps under the total daily limit (own rule, without those outside the limit). */
    public synchronized Set<String> dayLimitApps() {
        Set<String> out = new HashSet<>(appKeysNow());
        out.removeAll(dayFreeNow());
        return out;
    }

    /** Sites under the total limit: site list and linked sites of ruled items, not exempt (estimate). */
    Set<String> dayLimitSites() {
        Set<String> out = new HashSet<>(siteKeysNow());
        Set<String> free = dayFreeSet();
        out.removeIf(d -> free.contains(ItemKey.site(d)));
        return out;
    }

    /** Total limit exceptions as currently in effect, without a copy (for the service's check). */
    private Set<String> dayFreeSet() {
        roll();
        return eApps == null ? dayFree() : eDayFree;
    }

    /** Domain under the total limit covering the host, or null: from the site list, not mode-only. */
    public synchronized String dayLimitSite(String host) {
        // A site outside the total limit ("site:domain" in dayFree) doesn't use it up and isn't locked;
        // a listed parent still applies.
        return DomainRules.firstNotFree(matchingSitesNow(host), dayFreeSet());
    }

    // ---------- Rules in effect now (loosening from tomorrow) ----------

    void loadEnforced() {
        migrateCodeConfigured();
        loadHolds();
        eDay = sp.getString("eDay", null);
        if (eDay == null) {
            // First run of this version: what is configured applies.
            copyToEnforced();
            return;
        }
        eApps = parse(sp.getString("eApps", "{}"));
        eSites = parse(sp.getString("eSites", "{}"));
        eNight = sp.getBoolean("eNight", true);
        eProtect = sp.getBoolean("eProtect", false);
        eNightFree.clear();
        eNightFree.addAll(sp.getStringSet("eNightFree", Collections.emptySet()));
        eDayFree.clear();
        eDayFree.addAll(sp.getStringSet("eDayFree", Collections.emptySet()));
        Modes.parseSchedules(sp.getString("eSchedules", "[]"), eSchedules);
        eLinks.clear();
        JSONArray el = parseArray(sp.getString("eLinks", null));
        if (el == null) eLinks.addAll(linkPairs());
        for (int i = 0; el != null && i < el.length(); i++) eLinks.add(el.optString(i));
        if (migrateCodeRegimes(eSchedules, eApps, eSites, sp.getStringSet("eCodeFree", Collections.emptySet()), eLinks)) {
            saveEnforced();
        }
        if (sp.contains("eCodeFree")) sp.edit().remove("eCodeFree").apply();
        enforce();
    }

    /**
     * Once (and whenever a mode with a code is found): a mode no longer locks outside its period. What it
     * was locking becomes „Zaključaj“ (app) or "always blocked" (site), separately in the configured and
     * the effective state, so nothing gets looser and nothing shows up as a scheduled loosening.
     */
    private boolean migrateCodeRegimes(List<DailySchedule.Rule> rules, JSONObject appsJson, JSONObject sitesJson,
                                    Set<String> codeFree, Collection<String> pairs) {
        CodeRegimeMigration.Result m = CodeRegimeMigration.migrate(rules, codeFree, keysOf(sitesJson),
                pkg -> Links.domainsOf(pairs, pkg));
        if (!m.changed) return false;
        try {
            for (String pkg : m.lockApps) {
                AppRule r = appRule(appsJson.optJSONObject(pkg));
                appsJson.put(pkg, toJson(new AppRule(true, r.limit, r.opens, r.session)));
            }
            for (String d : m.blockSites) sitesJson.put(d, new JSONObject().put("limit", 0));
        } catch (JSONException ignored) {
            // put with a valid key and value does not throw
        }
        return true;
    }

    /** Configured state: migration of code modes (see migrateCodeRegimes), before the first enforce(). */
    private void migrateCodeConfigured() {
        Set<String> free = new HashSet<>(sp.getStringSet("codeFree", Collections.emptySet()));
        if (migrateCodeRegimes(modes.schedules, apps, sites, free, linkPairs())) {
            sp.edit().putString("apps", apps.toString()).putString("sites", sites.toString())
                    .putString("schedules", modes.schedulesJson()).apply();
        }
        if (sp.contains("codeFree")) sp.edit().remove("codeFree").apply();
    }

    void copyToEnforced() {
        // The old effective state before overwriting: a mode running now stays until its period ends,
        // and requested loosenings wait until their day (ModeHolds).
        List<DailySchedule.Rule> old = eApps == null ? new ArrayList<>() : new ArrayList<>(eSchedules);
        Calendar now = clock.calendarNow();
        String day = rulesDay();
        setNow(ModeHolds.morning(wantedRules(), old, holds, day, Modes.minuteOf(now), Modes.dayOf(now)));
        List<ModeHolds.Hold> live = ModeHolds.live(holds, day);
        if (live.size() != holds.size()) {
            holds.clear();
            holds.addAll(live);
            saveHolds();
        }
        eDay = day;
        saveEnforced();
    }

    void saveEnforced() {
        sp.edit().putString("eApps", eApps.toString()).putString("eSites", eSites.toString())
                .putString("eSchedules", Modes.schedulesJson(eSchedules)).putString("eDay", eDay)
                .putBoolean("eNight", eNight).putBoolean("eProtect", eProtect)
                .putStringSet("eNightFree", new HashSet<>(eNightFree))
                .putStringSet("eDayFree", new HashSet<>(eDayFree))
                .putString("eLinks", new JSONArray(eLinks).toString()).apply();
        clearRuleCache();
    }

    private void loadHolds() {
        holds.clear();
        JSONArray a = parseArray(sp.getString("holds", null));
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            JSONObject r = o == null ? null : o.optJSONObject("rules");
            String until = o == null ? "" : o.optString("until", "");
            if (r == null || until.length() != 8) continue; // a corrupted record is skipped
            holds.add(new ModeHolds.Hold(until, rulesFromJson(r)));
        }
    }

    private void saveHolds() {
        JSONArray a = new JSONArray();
        for (ModeHolds.Hold h : holds) {
            try {
                a.put(new JSONObject().put("until", h.until).put("rules", rulesJson(h.rules)));
            } catch (JSONException ignored) {
                // put with a valid key and value does not throw
            }
        }
        sp.edit().putString("holds", a.toString()).apply();
    }

    private static JSONObject rulesJson(EnforcedRules r) throws JSONException {
        JSONObject a = new JSONObject(), s = new JSONObject();
        for (Map.Entry<String, AppRule> e : r.apps.entrySet()) a.put(e.getKey(), toJson(e.getValue()));
        for (Map.Entry<String, Integer> e : r.sites.entrySet()) s.put(e.getKey(), new JSONObject().put("limit", e.getValue()));
        return new JSONObject().put("apps", a).put("sites", s)
                .put("schedules", new JSONArray(Modes.schedulesJson(r.schedules)))
                .put("night", r.night).put("protect", r.protect)
                .put("nightFree", new JSONArray(r.nightFree)).put("dayFree", new JSONArray(r.dayFree))
                .put("links", new JSONArray(r.links));
    }

    private static EnforcedRules rulesFromJson(JSONObject o) {
        JSONObject a = o.optJSONObject("apps"), s = o.optJSONObject("sites");
        List<DailySchedule.Rule> schedules = new ArrayList<>();
        JSONArray sch = o.optJSONArray("schedules");
        Modes.parseSchedules(sch == null ? "[]" : sch.toString(), schedules);
        return new EnforcedRules(appMap(a == null ? new JSONObject() : a), siteMap(s == null ? new JSONObject() : s),
                schedules, o.optBoolean("night", false), o.optBoolean("protect", false),
                stringSet(o.optJSONArray("nightFree")), stringSet(o.optJSONArray("dayFree")),
                stringSet(o.optJSONArray("links")));
    }

    private static Set<String> stringSet(JSONArray a) {
        Set<String> out = new HashSet<>();
        for (int i = 0; a != null && i < a.length(); i++) {
            String v = a.optString(i, "");
            if (!v.isEmpty()) out.add(v);
        }
        return out;
    }

    /** Whether a loosening can be requested now (06:00–10:00 by the trusted clock). */
    public synchronized boolean loosenAllowed() {
        return ModeHolds.inWindow(Modes.minuteOf(clock.calendarNow()));
    }

    /** Settings from before the change, to restore when a loosening is refused. */
    private final class Configured {
        final String apps0 = apps.toString(), sites0 = sites.toString(), links0 = links.toString();
        final List<DailySchedule.Rule> schedules0 = modes.schedules();
        final boolean protect0 = sp.getBoolean("protect", false);
        final boolean night0 = sp.getBoolean("night", false);
        final boolean hasNight0 = sp.contains("night");
        final Set<String> nightFree0 = nightFree(), dayFree0 = dayFree();

        void restore() {
            replace(apps, parse(apps0));
            replace(sites, parse(sites0));
            replace(links, parse(links0));
            modes.schedules.clear();
            modes.schedules.addAll(schedules0);
            SharedPreferences.Editor ed = sp.edit().putString("apps", apps0).putString("sites", sites0)
                    .putString("links", links0).putString("schedules", modes.schedulesJson())
                    .putBoolean("protect", protect0)
                    .putStringSet("nightFree", nightFree0).putStringSet("dayFree", dayFree0);
            if (hasNight0) ed.putBoolean("night", night0); else ed.remove("night");
            ed.apply();
        }
    }

    private static void replace(JSONObject target, JSONObject from) {
        for (String k : keysOf(target)) target.remove(k);
        try {
            for (String k : keysOf(from)) target.put(k, from.get(k));
        } catch (JSONException ignored) {
            // a copy of valid JSON does not throw
        }
    }

    /** Every rule setting change: loosening is requested 06:00–10:00 (else false and nothing changes). */
    boolean change(Runnable edit) {
        return change(edit, true);
    }

    /**
     * Change (without enforce), then check: if the configured state is now looser than the old one, it is
     * a loosening. Outside the window the old is restored; otherwise the old is kept as a hold until
     * 06:00 tomorrow. Tightening applies at once.
     */
    synchronized boolean change(Runnable edit, boolean checkWindow) {
        EnforcedRules before = wantedRules();
        Configured saved = new Configured();
        edit.run();
        if (EnforcedRules.loosens(before, wantedRules())) {
            if (checkWindow && !loosenAllowed()) {
                saved.restore();
                return false;
            }
            holds.add(new ModeHolds.Hold(ModeHolds.until(clock.now(), clock.zone()), before));
            saveHolds();
        }
        enforce();
        return true;
    }

    /** The saved array, or null when it is missing or corrupted. */
    static JSONArray parseArray(String s) {
        if (s == null) return null;
        try {
            return new JSONArray(s);
        } catch (JSONException e) {
            return null;
        }
    }

    /** Day for deferred loosenings: changes at 06:00, when the night block ends, not at midnight. */
    String rulesDay() {
        return UsageCalendar.rulesDay(clock.now(), clock.zone(), DailyCode.NIGHT_END_HOUR);
    }

    /** At 06:00 exactly what is configured applies, and all deferred loosenings take effect. */
    void roll() {
        if (eApps == null) return;
        if (!rulesDay().equals(eDay)) copyToEnforced();
    }

    /** After every change: what applies becomes the stricter of old and new settings (EnforcedRules). */
    void enforce() {
        if (eApps == null) return;
        if (!rulesDay().equals(eDay)) {
            copyToEnforced();
            return;
        }
        setNow(EnforcedRules.tighten(nowRules(), wantedRules(), false));
        saveEnforced();
    }

    /** What applies now. */
    EnforcedRules nowRules() {
        return new EnforcedRules(appMap(eApps), siteMap(eSites), eSchedules, eNight, eProtect, eNightFree, eDayFree, eLinks);
    }

    /** What is configured. */
    EnforcedRules wantedRules() {
        return new EnforcedRules(appMap(apps), siteMap(sites), modes.schedules, nightBlock(), protectSelf(),
                nightFree(), dayFree(), new HashSet<>(linkPairs()));
    }

    private void setNow(EnforcedRules r) {
        JSONObject na = new JSONObject(), ns = new JSONObject();
        try {
            for (Map.Entry<String, AppRule> e : r.apps.entrySet()) na.put(e.getKey(), toJson(e.getValue()));
            for (Map.Entry<String, Integer> e : r.sites.entrySet()) ns.put(e.getKey(), new JSONObject().put("limit", e.getValue()));
        } catch (JSONException ignored) {
            // put with a valid key and value does not throw
        }
        eApps = na;
        eSites = ns;
        eSchedules.clear();
        for (DailySchedule.Rule s : r.schedules) eSchedules.add(DailySchedule.copy(s));
        eNight = r.night;
        eProtect = r.protect;
        eNightFree.clear();
        eNightFree.addAll(r.nightFree);
        eDayFree.clear();
        eDayFree.addAll(r.dayFree);
        eLinks.clear();
        eLinks.addAll(r.links);
    }

    /** App rules from JSON; an entry that is not an object (corrupted) is not counted. */
    static Map<String, AppRule> appMap(JSONObject o) {
        Map<String, AppRule> out = new HashMap<>();
        for (String k : keysOf(o)) {
            JSONObject v = o.optJSONObject(k);
            if (v != null) out.put(k, appRule(v));
        }
        return out;
    }

    /** Site limits from JSON (0 = always blocked); an entry that is not an object is not counted. */
    static Map<String, Integer> siteMap(JSONObject o) {
        Map<String, Integer> out = new HashMap<>();
        for (String k : keysOf(o)) {
            JSONObject v = o.optJSONObject(k);
            if (v != null) out.put(k, v.optInt("limit", 0));
        }
        return out;
    }

    /** Modes in effect, with each app's linked site (and the other way around). */
    List<DailySchedule.Rule> enforced() {
        roll();
        if (eApps == null) return modes.schedules;
        if (expanded == null) expanded = Links.expand(eSchedules, eLinks);
        return expanded;
    }

    /** Modes in effect exactly as configured, for display. */
    List<DailySchedule.Rule> enforcedRaw() {
        roll();
        return eApps == null ? modes.schedules : eSchedules;
    }

    JSONObject enforcedApps() {
        roll();
        return eApps == null ? apps : eApps;
    }

    JSONObject enforcedSites() {
        roll();
        return eSites == null ? sites : eSites;
    }

    int rawSite(String domain) {
        JSONObject o = enforcedSites().optJSONObject(domain);
        return o == null ? -1 : o.optInt("limit", 0);
    }

    Set<String> linksNow() {
        roll();
        return eApps == null ? new HashSet<>(linkPairs()) : eLinks;
    }

    /** Locked also when its linked site (or subdomain) is always blocked. */
    public synchronized boolean appLockNow(String pkg) {
        return groupLock(pkg, true);
    }

    /** The smallest limit of the app and its linked site (with subdomains). */
    public synchronized int appLimitNow(String pkg) {
        return groupLimit(pkg, true);
    }

    JSONObject appsOf(boolean now) {
        return now ? enforcedApps() : apps;
    }

    JSONObject sitesOf(boolean now) {
        return now ? enforcedSites() : sites;
    }

    Collection<String> pairsOf(boolean now) {
        return now ? linksNow() : linkPairs();
    }

    /** Sites with a rule that the app's linked site covers (e.g. youtube.com and m.youtube.com). */
    List<String> coveredSites(String pkg, boolean now) {
        List<String> out = new ArrayList<>();
        List<String> bases = Links.domainsOf(pairsOf(now), pkg);
        if (bases.isEmpty()) return out;
        for (String k : keysOf(sitesOf(now))) for (String base : bases) if (Links.covers(base, k)) { out.add(k); break; }
        return out;
    }

    boolean groupLock(String pkg, boolean now) {
        if (appRule(appsOf(now).optJSONObject(pkg)).lock) return true;
        for (String k : coveredSites(pkg, now)) if (sitesOf(now).optJSONObject(k).optInt("limit", 0) == 0) return true;
        return false;
    }

    int groupLimit(String pkg, boolean now) {
        int limit = appRule(appsOf(now).optJSONObject(pkg)).limit;
        for (String k : coveredSites(pkg, now)) limit = RuleMerge.stricterLimit(limit, sitesOf(now).optJSONObject(k).optInt("limit", 0));
        return limit;
    }

    /** The site also gets the rule of the whole item: the app, its site and subdomains. */
    int groupSite(String domain, boolean now) {
        JSONObject o = sitesOf(now).optJSONObject(domain);
        int limit = o == null ? -1 : o.optInt("limit", 0);
        for (String pkg : Links.appsOf(pairsOf(now), domain)) {
            if (groupLock(pkg, now)) return 0;
            int a = groupLimit(pkg, now);
            if (a > 0) limit = limit == 0 ? 0 : limit < 0 ? a : Math.min(limit, a);
        }
        return limit;
    }

    public synchronized int appOpensNow(String pkg) {
        return appRuleNow(pkg).opens;
    }

    public synchronized int appSessionNow(String pkg) {
        return appRuleNow(pkg).session;
    }

    /** The site inherits the linked app's lock (as a permanent block with a code) and limit. */
    public synchronized int siteLimitNow(String domain) {
        return groupSite(domain, true);
    }

    /** Sites with their own rule and linked sites of items that have a rule. */
    Set<String> siteKeysNow() {
        roll();
        if (eApps != null && cacheSiteKeys != null) return cacheSiteKeys;
        Set<String> out = new HashSet<>(keysOf(enforcedSites()));
        for (String p : linksNow()) {
            String pkg = Links.pkgOf(p);
            if (groupLock(pkg, true) || groupLimit(pkg, true) > 0) out.add(Links.domainOf(p));
        }
        Set<String> result = Collections.unmodifiableSet(out);
        if (eApps != null) cacheSiteKeys = result;
        return result;
    }

    /** Apps with their own rule and apps whose site (or subdomain) has a rule. */
    Set<String> appKeysNow() {
        roll();
        if (eApps != null && cacheAppKeys != null) return cacheAppKeys;
        Set<String> out = new HashSet<>(keysOf(enforcedApps()));
        for (String p : linksNow()) {
            String pkg = Links.pkgOf(p);
            if (!coveredSites(pkg, true).isEmpty()) out.add(pkg);
        }
        Set<String> result = Collections.unmodifiableSet(out);
        if (eApps != null) cacheAppKeys = result;
        return result;
    }

    /**
     * Time today, together for the whole item ("package" or "site:domain"): the app and the linked site.
     * The linked site also records time on subdomains, so subdomains are not added separately.
     */
    public synchronized long usedShared(String key) {
        Set<String> pairs = linksNow();
        String pkg = key;
        if (ItemKey.isSite(key)) {
            List<String> owners = Links.appsOf(pairs, ItemKey.name(key));
            if (owners.isEmpty()) return usageLog.usedToday(key);
            pkg = owners.get(0);
        }
        List<String> bases = Links.domainsOf(pairs, pkg);
        if (bases.isEmpty()) return usageLog.usedToday(pkg);
        long site = 0;
        for (String d : bases) site = Math.max(site, usageLog.usedToday(ItemKey.site(d)));
        for (String d : coveredSites(pkg, true)) site = Math.max(site, usageLog.usedToday(ItemKey.site(d)));
        return usageLog.usedToday(pkg) + site;
    }

    public synchronized String matchSiteNow(String host) {
        List<String> matches = matchingSitesNow(host);
        return matches.isEmpty() ? null : matches.get(0);
    }

    /** Every parent limit must be checked and get the time, even with a separate subdomain rule. */
    public synchronized List<String> matchingSitesNow(String host) {
        return DomainRules.matching(host, siteKeysNow());
    }

    // ---------- App and site as one item ----------

    /** Configured "package|domain" pairs: known pairs, except split ones, and those the user linked. */
    List<String> linkPairs() {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String> e : Links.KNOWN.entrySet()) {
            if (!links.has(e.getKey())) out.add(Links.pair(e.getKey(), e.getValue()));
        }
        for (String pkg : keysOf(links)) {
            String d = links.optString(pkg, "");
            if (!d.isEmpty()) out.add(Links.pair(pkg, d));
        }
        return out;
    }

    /** Site linked with the app (configured), or null. */
    public synchronized String linkedSite(String pkg) {
        List<String> d = Links.domainsOf(linkPairs(), pkg);
        return d.isEmpty() ? null : d.get(0);
    }

    /** Apps linked with the site (configured). */
    public synchronized List<String> linkedApps(String domain) {
        return Links.appsOf(linkPairs(), domain);
    }

    /** Configured lock of the whole item (applies from the next 06:00). */
    public synchronized boolean appLockLinked(String pkg) {
        return groupLock(pkg, false);
    }

    public synchronized int appLimitLinked(String pkg) {
        return groupLimit(pkg, false);
    }

    public synchronized int siteLimitLinked(String domain) {
        return groupSite(domain, false);
    }

    /** Configured sites with a rule that the app's linked site covers. */
    public synchronized List<String> linkedSiteRules(String pkg) {
        return coveredSites(pkg, false);
    }

    /**
     * Sum of configured daily limits of apps and sites, each item once (an app with a linked
     * site is one item). The item skipPkg / skipDomain (the one being changed) and apps outside the total
     * limit (dayFree, and "site:domain" sites) are not counted.
     */
    public synchronized int limitsTotal(String skipPkg, String skipDomain) {
        Set<String> pkgs = new HashSet<>(keysOf(apps));
        List<String> pairs = linkPairs();
        List<String> siteKeys = keysOf(sites);
        for (String d : siteKeys) pkgs.addAll(Links.appsOf(pairs, d));
        Set<String> counted = new HashSet<>();
        Set<String> free = dayFree();
        int total = 0;
        for (String pkg : pkgs) {
            // An exempt app doesn't use the total limit; its site in the browser does, so it counts as a site.
            if (free.contains(pkg)) continue;
            List<String> covered = coveredSites(pkg, false);
            counted.addAll(covered);
            if (pkg.equals(skipPkg) || (skipDomain != null && covered.contains(skipDomain))) continue;
            if (groupLock(pkg, false)) continue;
            int l = groupLimit(pkg, false);
            if (l > 0) total += l;
        }
        for (String d : siteKeys) {
            if (counted.contains(d) || d.equals(skipDomain) || free.contains(ItemKey.site(d))) continue;
            boolean nested = false;
            // A subdomain of an exempt parent counts on its own.
            for (String parent : siteKeys) nested |= d.endsWith("." + parent) && !free.contains(ItemKey.site(parent));
            if (nested) continue;
            int l = sites.optJSONObject(d) == null ? 0 : sites.optJSONObject(d).optInt("limit", 0);
            if (l > 0) total += l;
        }
        return total;
    }

    /** Smallest configured limit (> 0) of the domain's parent sites not outside the total limit, or 0. */
    public synchronized int parentSiteLimit(String domain) {
        Map<String, Integer> limits = new HashMap<>();
        Set<String> free = dayFree();
        for (String d : keysOf(sites)) {
            // A parent outside the total limit isn't summed (limitsTotal), so a subdomain under it isn't "inside" it.
            if (free.contains(ItemKey.site(d))) continue;
            limits.put(d, sites.optJSONObject(d) == null ? 0 : sites.optJSONObject(d).optInt("limit", 0));
        }
        return DayLimit.parentLimit(domain, limits);
    }

    /** Cap for the sum of app and site limits; they are lasting, so today's raise does not count. */
    public synchronized int limitBudget() {
        return DayLimit.budget(dayLimits.baseDayLimit());
    }

    /** Linking applies at once; splitting is requested 06:00–10:00 and applies tomorrow (else false). */
    public synchronized boolean setLink(String pkg, String domain) {
        return change(() -> {
            try {
                links.put(pkg, domain == null ? "" : domain);
            } catch (JSONException ignored) {
                // put with a valid key and value does not throw; the data stays as it was
            }
            sp.edit().putString("links", links.toString()).apply();
        });
    }

    /** App name, or the domain for a "site:domain" key. */
    private static String itemName(android.content.pm.PackageManager pm, String key) {
        return ItemKey.isSite(key) ? ItemKey.name(key) : AppLabels.of(pm, key);
    }

    /** Start of the last line of pendingChanges: by when requested loosenings apply at the latest. */
    public static final String PENDING_UNTIL = "Zatražena popuštanja važe najkasnije od ";

    /** Pending loosenings in words (last line: how long the wait is); empty if there are none. */
    public synchronized List<String> pendingChanges(android.content.pm.PackageManager pm) {
        roll();
        List<String> out = new ArrayList<>();
        if (eApps == null) return out;
        if (eProtect && !protectSelf()) out.add("Zaštita Čuvara od isključivanja se isključuje");
        String until = dayLimits.dayLimitOffFrom();
        if (until != null) out.add("Ukupni dnevni limit se isključuje");
        for (String pkg : nightFree()) {
            if (eNightFree.contains(pkg)) continue;
            String name = AppLabels.of(pm, pkg);
            out.add(name + ": bez noćne blokade");
        }
        for (String pkg : dayFree()) {
            if (eDayFree.contains(pkg)) continue;
            String name = itemName(pm, pkg);
            out.add(name + ": van ukupnog dnevnog limita");
        }
        List<String> want = linkPairs();
        for (String p : eLinks) {
            if (want.contains(p)) continue;
            String name = AppLabels.of(pm, Links.pkgOf(p));
            out.add(name + " i " + Links.domainOf(p) + " se razdvajaju");
        }
        for (String pkg : keysOf(eApps)) {
            String name = AppLabels.of(pm, pkg);
            for (String change : AppRule.relaxations(appRuleNow(pkg), appRule(pkg))) out.add(name + ": " + change);
        }
        for (String dom : keysOf(eSites)) {
            String change = EnforcedRules.siteRelaxation(dom, rawSite(dom), siteLimit(dom));
            if (change != null) out.add(change);
        }
        Set<String> described = new HashSet<>();
        List<DailySchedule.Rule> segments = pendingSegments();
        for (DailySchedule.Rule e : segments) {
            if (!described.add(e.id)) continue;
            describeMode(pm, e, segments, out);
        }
        for (ModeHolds.Hold h : ModeHolds.live(holds, rulesDay())) {
            if (until == null || h.until.compareTo(until) > 0) until = h.until;
        }
        if (!out.isEmpty() && until != null) {
            out.add(PENDING_UNTIL + until.substring(6, 8) + ". " + until.substring(4, 6)
                    + "." + " u 06:00");
        }
        return out;
    }

    /** Loosenings of one mode (all its segments in effect compared to the configured one). */
    private void describeMode(android.content.pm.PackageManager pm, DailySchedule.Rule e,
                              List<DailySchedule.Rule> segments, List<String> out) {
        DailySchedule.Rule d = modes.rule(e.id);
        if (d == null) {
            out.add("Režim „" + e.name + "“ se briše");
            return;
        }
        boolean enabled = false, periodRemoved = false;
        Set<String> removedApps = new HashSet<>(), removedSites = new HashSet<>();
        List<String> periods = new ArrayList<>();
        for (DailySchedule.Rule segment : segments) {
            if (!segment.id.equals(e.id)) continue;
            enabled |= segment.enabled;
            periodRemoved |= !DailySchedule.coversWeek(d, segment);
            String period = segment.label() + " " + segment.daysLabel();
            if (segment.enabled && !periods.contains(period)) periods.add(period);
            for (String a : segment.apps) if (!d.apps.contains(a)) removedApps.add(a);
            for (String x : segment.sites) if (!d.sites.contains(x)) removedSites.add(x);
        }
        if (enabled && !d.enabled) out.add("Režim „" + d.name + "“ se isključuje");
        if (d.enabled && periodRemoved) out.add("Režim „" + d.name + "“: " + d.label() + " " + d.daysLabel()
                + " umesto " + String.join(", ", periods));
        if (!removedApps.isEmpty() || !removedSites.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (String a : removedApps) names.add(AppLabels.of(pm, a));
            names.addAll(removedSites);
            out.add("Režim „" + d.name + "“: uklanja se " + NameList.join(names, " i ", " i još "));
        }
    }

    /** Mode segments in effect without already past retained parts (ModeHolds.expiredCarry); display only. */
    private List<DailySchedule.Rule> pendingSegments() {
        Calendar now = clock.calendarNow();
        int m = Modes.minuteOf(now), d = Modes.dayOf(now);
        List<ModeHolds.Hold> live = ModeHolds.live(holds, rulesDay());
        List<DailySchedule.Rule> out = new ArrayList<>();
        for (DailySchedule.Rule r : eSchedules) if (!ModeHolds.expiredCarry(r, modes.schedules, live, m, d)) out.add(r);
        return out;
    }

    /** Cancels loosenings waiting for tomorrow: the settings revert to what applies now. */
    public synchronized void cancelPending() {
        roll();
        if (eApps == null) return;
        dayLimits.keepDayLimit();
        try {
            JSONObject a = new JSONObject(eApps.toString());
            for (String k : keysOf(apps)) apps.remove(k);
            for (String k : keysOf(a)) apps.put(k, a.get(k));
            JSONObject s = new JSONObject(eSites.toString());
            for (String k : keysOf(sites)) sites.remove(k);
            for (String k : keysOf(s)) sites.put(k, s.get(k));
        } catch (JSONException ignored) {
            // a copy of valid JSON does not throw; otherwise the settings stay as they were
        }
        modes.schedules.clear();
        Set<String> ids = new HashSet<>();
        // All of eSchedules: a past retained part becomes a stricter one-day mode, a real mode is never lost.
        for (DailySchedule.Rule r : eSchedules) {
            String id = r.id;
            while (!ids.add(id)) id = Modes.newScheduleId();
            modes.schedules.add(DailySchedule.copy(r, id));
        }
        List<String> want = linkPairs();
        try {
            for (String p : eLinks) if (!want.contains(p)) links.put(Links.pkgOf(p), Links.domainOf(p));
        } catch (JSONException ignored) {
            // put with a valid key and value does not throw; the data stays as it was
        }
        sp.edit().putString("apps", apps.toString()).putString("sites", sites.toString()).putString("links", links.toString())
                .putString("schedules", modes.schedulesJson()).putBoolean("night", eNight).putBoolean("protect", eProtect)
                .putStringSet("nightFree", new HashSet<>(eNightFree))
                .putStringSet("dayFree", new HashSet<>(eDayFree))
                .apply();
        // The configured state now has everything in effect, so requested loosenings are dropped.
        holds.clear();
        saveHolds();
        copyToEnforced();
    }

    // ---------- Saving ----------

    public synchronized void flush() {
        if (!dirty) {
            return;
        }
        sessions.pruneSessions();
        sp.edit().putString("usage", usageLog.usage.toString()).putString("sessions", sessions.sessions.toString()).apply();
        dirty = false;
        lastSave = SystemClock.elapsedRealtime();
    }
}
