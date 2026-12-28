package com.cuvar.app.data;

import com.cuvar.app.rules.AppRule;
import com.cuvar.app.rules.CodeRegimeMigration;
import com.cuvar.app.rules.ItemKey;
import com.cuvar.app.rules.DailyCode;
import com.cuvar.app.rules.DayLimit;
import com.cuvar.app.rules.DailySchedule;
import com.cuvar.app.rules.FixedPeriods;
import com.cuvar.app.rules.DomainRules;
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
    final JSONObject links;   // package -> domain of its site; "" = a known pair that was split (see Links)
    // Caches of the configured rules (see clearRuleCache).
    List<DailySchedule.Rule> expanded;           // modes with linked items
    Set<String> cacheLinks;                      // "package|domain" pairs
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
        usageLog.prune();
        migrateCodeRegimes();
        modes.fixPeriods(); // after the code migration: it turns fixed modes on, and an enabled mode with a code would lock its items all day
        migrateRemovals();
        dropScheduled();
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
            int max = appOpens(pkg);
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

    public synchronized void setApp(String pkg, boolean lock, int limitMin, int maxOpens, int sessionMin) {
        change(() -> {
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

    /** Turning on and off both apply at once. */
    public synchronized void setProtectSelf(boolean on) {
        change(() -> sp.edit().putBoolean("protect", on).apply());
    }

    // The service asks for these rules several times per screen check, and they rarely change: computed
    // once, cleared on every rule change (change).
    Set<String> cacheAppKeys, cacheSiteKeys, cacheGuarded;
    Boolean cacheSiteRules;

    void clearRuleCache() {
        expanded = null;
        cacheLinks = null;
        cacheAppKeys = null;
        cacheSiteKeys = null;
        cacheGuarded = null;
        cacheSiteRules = null;
    }

    /** All apps that currently have some rule (lock, limit or time mode). */
    public synchronized Set<String> guardedApps() {
        if (cacheGuarded != null) return new HashSet<>(cacheGuarded);
        Set<String> out = new HashSet<>(appKeysNow());
        for (DailySchedule.Rule r : enforced()) if (r.enabled) out.addAll(r.apps);
        cacheGuarded = out;
        return new HashSet<>(out);
    }

    /** Whether there is any rule for sites (the list or an enabled mode with sites). */
    public synchronized boolean hasSiteRules() {
        if (cacheSiteRules != null) return cacheSiteRules;
        boolean any = !siteKeysNow().isEmpty();
        for (DailySchedule.Rule r : enforced()) if (r.enabled && !r.sites.isEmpty()) any = true;
        cacheSiteRules = any;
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
     * the „Noćno zaključavanje“ mode applies.
     */
    public synchronized boolean nightBlock() {
        return false;
    }

    /** Configured apps without the night block. */
    public synchronized Set<String> nightFree() {
        return new HashSet<>(sp.getStringSet("nightFree", Collections.emptySet()));
    }

    /** Configured apps (package) and sites ("site:domain") outside the total daily limit. */
    public synchronized Set<String> dayFree() {
        return new HashSet<>(sp.getStringSet("dayFree", Collections.emptySet()));
    }

    /** An exemption from the total limit, and removing one, apply at once. */
    public synchronized void setDayFree(String key, boolean free) {
        change(() -> {
            Set<String> next = dayFree();
            if (free) next.add(key); else next.remove(key);
            sp.edit().putStringSet("dayFree", next).apply();
        });
    }

    /** Whether the app is currently outside the total daily limit. */
    public synchronized boolean dayLimitFree(String pkg) {
        return dayFreeSet().contains(pkg);
    }

    /** Whether the night block currently locks this app. */
    public synchronized boolean nightBlocksApp(String pkg) {
        if (!nightActive()) return false;
        return !nightFree().contains(pkg);
    }

    /** Whether the night block is running: from 22:00 to 06:00 everything under rules is locked. */
    public synchronized boolean nightActive() {
        boolean on = nightBlock();
        int h = clock.calendarNow().get(Calendar.HOUR_OF_DAY);
        return on && (h >= DailyCode.LOCK_HOUR || h < DailyCode.NIGHT_END_HOUR);
    }

    // ---------- Sites ----------

    public synchronized List<String> siteList() {
        List<String> l = keysOf(sites);
        Collections.sort(l);
        return l;
    }

    /** Limit in minutes; 0 = always blocked; -1 = the site is not on the list. */
    public synchronized int siteLimit(String domain) {
        JSONObject o = sites.optJSONObject(domain);
        return o == null ? -1 : o.optInt("limit", 0);
    }

    public synchronized void setSite(String domain, int limitMin) {
        change(() -> {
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

    public synchronized void removeSite(String domain) {
        change(() -> {
            sites.remove(domain);
            sp.edit().putString("sites", sites.toString()).apply();
        });
    }

    /**
     * „Ukloni iz pravila“: removes the app and sites from all rules and modes, at once. A running fixed
     * mode (FixedPeriods) keeps them; returns whether anything was kept.
     */
    public synchronized boolean removeFromRules(String pkg, java.util.Collection<String> domains) {
        int[] now = modes.minuteAndDay();
        Set<String> lockedIds = new HashSet<>();
        boolean kept = false;
        for (DailySchedule.Rule r : modes.schedules) {
            if (!FixedPeriods.locked(r, now[0], now[1])) continue;
            lockedIds.add(r.id);
            kept |= pkg != null && r.apps.contains(pkg) && !FixedPeriods.removable(r, pkg, now[0], now[1]);
            kept |= !Collections.disjoint(r.sites, domains);
        }
        change(() -> {
            for (DailySchedule.Rule r : modes.schedules) {
                if (pkg != null && FixedPeriods.removable(r, pkg, now[0], now[1])) r.apps.remove(pkg);
            }
            removeItems(pkg, domains, lockedIds);
        });
        return kept;
    }

    /** Modes in keepIds stay as they are. */
    private void removeItems(String pkg, Collection<String> domains, Set<String> keepIds) {
        if (pkg != null) apps.remove(pkg);
        for (String d : domains) sites.remove(d);
        for (DailySchedule.Rule r : modes.schedules) {
            if (keepIds.contains(r.id)) continue;
            if (pkg != null) r.apps.remove(pkg);
            r.sites.removeAll(domains);
        }
        sp.edit().putString("apps", apps.toString()).putString("sites", sites.toString())
                .putString("schedules", modes.schedulesJson()).apply();
    }

    /** Migration: old removal requests (awaiting confirmation) are carried out. */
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
                change(() -> removeItems(pkg.isEmpty() ? null : pkg, doms, Collections.emptySet()));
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
        out.removeAll(dayFreeSet());
        return out;
    }

    /** Sites under the total limit: site list and linked sites of ruled items, not exempt (estimate). */
    Set<String> dayLimitSites() {
        Set<String> out = new HashSet<>(siteKeysNow());
        Set<String> free = dayFreeSet();
        out.removeIf(d -> free.contains(ItemKey.site(d)));
        return out;
    }

    /** Total limit exemptions without a copy (for the service's check); read only. */
    private Set<String> dayFreeSet() {
        return sp.getStringSet("dayFree", Collections.emptySet());
    }

    /** Domain under the total limit covering the host, or null: from the site list, not mode-only. */
    public synchronized String dayLimitSite(String host) {
        // A site outside the total limit ("site:domain" in dayFree) doesn't use it up and isn't locked;
        // a listed parent still applies.
        return DomainRules.firstNotFree(matchingSitesNow(host), dayFreeSet());
    }

    // ---------- Rule changes ----------

    /**
     * Once (and whenever a mode with a code is found): a mode no longer locks outside its period. What it
     * was locking becomes „Zaključaj“ (app) or "always blocked" (site), so nothing gets looser.
     */
    private void migrateCodeRegimes() {
        Set<String> free = new HashSet<>(sp.getStringSet("codeFree", Collections.emptySet()));
        List<String> pairs = linkPairs();
        CodeRegimeMigration.Result m = CodeRegimeMigration.migrate(modes.schedules, free, keysOf(sites),
                pkg -> Links.domainsOf(pairs, pkg));
        if (m.changed) {
            change(() -> {
                try {
                    for (String pkg : m.lockApps) {
                        AppRule r = appRule(pkg);
                        apps.put(pkg, toJson(new AppRule(true, r.limit, r.opens, r.session)));
                    }
                    for (String d : m.blockSites) sites.put(d, new JSONObject().put("limit", 0));
                } catch (JSONException ignored) {
                    // put with a valid key and value does not throw
                }
                sp.edit().putString("apps", apps.toString()).putString("sites", sites.toString())
                        .putString("schedules", modes.schedulesJson()).apply();
            });
        }
        if (sp.contains("codeFree")) sp.edit().remove("codeFree").apply();
    }

    /**
     * Once: earlier versions kept the stricter old rules until 06:00 in separate keys. The settings
     * already have the requested loosenings, so without those keys they apply at once.
     */
    private void dropScheduled() {
        dayLimits.applyScheduledOff();
        if (!sp.contains("eDay") && !sp.contains("holds")) return;
        SharedPreferences.Editor e = sp.edit();
        for (String k : new String[]{"eDay", "eApps", "eSites", "eSchedules", "eNight", "eProtect", "eNightFree",
                "eDayFree", "eLinks", "eCodeFree", "holds", "dayFreeNowDay", "dayFreeNowPkg"}) e.remove(k);
        e.apply();
    }

    /** Every rule change goes through here: tightening and loosening both apply at once. */
    synchronized void change(Runnable edit) {
        edit.run();
        clearRuleCache();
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

    /** Modes with each app's linked site (and the other way around). */
    List<DailySchedule.Rule> enforced() {
        if (expanded == null) expanded = Links.expand(modes.schedules, linksNow());
        return expanded;
    }

    Set<String> linksNow() {
        if (cacheLinks == null) cacheLinks = Collections.unmodifiableSet(new HashSet<>(linkPairs()));
        return cacheLinks;
    }

    /** Locked also when its linked site (or subdomain) is always blocked. */
    public synchronized boolean appLockNow(String pkg) {
        return groupLock(pkg);
    }

    /** The smallest limit of the app and its linked site (with subdomains). */
    public synchronized int appLimitNow(String pkg) {
        return groupLimit(pkg);
    }

    /** Sites with a rule that the app's linked site covers (e.g. youtube.com and m.youtube.com). */
    List<String> coveredSites(String pkg) {
        List<String> out = new ArrayList<>();
        List<String> bases = Links.domainsOf(linksNow(), pkg);
        if (bases.isEmpty()) return out;
        for (String k : keysOf(sites)) for (String base : bases) if (Links.covers(base, k)) { out.add(k); break; }
        return out;
    }

    boolean groupLock(String pkg) {
        if (appRule(pkg).lock) return true;
        for (String k : coveredSites(pkg)) if (siteLimit(k) == 0) return true;
        return false;
    }

    int groupLimit(String pkg) {
        int limit = appRule(pkg).limit;
        for (String k : coveredSites(pkg)) limit = RuleMerge.stricterLimit(limit, siteLimit(k));
        return limit;
    }

    /** The site also gets the rule of the whole item: the app, its site and subdomains. */
    int groupSite(String domain) {
        int limit = siteLimit(domain);
        for (String pkg : Links.appsOf(linksNow(), domain)) {
            if (groupLock(pkg)) return 0;
            int a = groupLimit(pkg);
            if (a > 0) limit = limit == 0 ? 0 : limit < 0 ? a : Math.min(limit, a);
        }
        return limit;
    }

    /** The site inherits the linked app's lock (as a permanent block with a code) and limit. */
    public synchronized int siteLimitNow(String domain) {
        return groupSite(domain);
    }

    /** Sites with their own rule and linked sites of items that have a rule. */
    Set<String> siteKeysNow() {
        if (cacheSiteKeys != null) return cacheSiteKeys;
        Set<String> out = new HashSet<>(keysOf(sites));
        for (String p : linksNow()) {
            String pkg = Links.pkgOf(p);
            if (groupLock(pkg) || groupLimit(pkg) > 0) out.add(Links.domainOf(p));
        }
        Set<String> result = Collections.unmodifiableSet(out);
        cacheSiteKeys = result;
        return result;
    }

    /** Apps with their own rule and apps whose site (or subdomain) has a rule. */
    Set<String> appKeysNow() {
        if (cacheAppKeys != null) return cacheAppKeys;
        Set<String> out = new HashSet<>(keysOf(apps));
        for (String p : linksNow()) {
            String pkg = Links.pkgOf(p);
            if (!coveredSites(pkg).isEmpty()) out.add(pkg);
        }
        Set<String> result = Collections.unmodifiableSet(out);
        cacheAppKeys = result;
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
        for (String d : coveredSites(pkg)) site = Math.max(site, usageLog.usedToday(ItemKey.site(d)));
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

    /** Configured sites with a rule that the app's linked site covers. */
    public synchronized List<String> linkedSiteRules(String pkg) {
        return coveredSites(pkg);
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
            List<String> covered = coveredSites(pkg);
            counted.addAll(covered);
            if (pkg.equals(skipPkg) || (skipDomain != null && covered.contains(skipDomain))) continue;
            if (groupLock(pkg)) continue;
            int l = groupLimit(pkg);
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

    /**
     * Linking (or splitting, domain == null) applies at once. Refused (false) if a running fixed mode
     * (FixedPeriods) would lose an app or site that way.
     */
    public synchronized boolean setLink(String pkg, String domain) {
        List<String> pairs = linkPairs();
        pairs.removeIf(p -> Links.pkgOf(p).equals(pkg));
        if (domain != null && !domain.isEmpty()) pairs.add(Links.pair(pkg, domain));
        int[] now = modes.minuteAndDay();
        if (FixedPeriods.loosens(enforced(), Links.expand(modes.schedules, pairs), now[0], now[1])) return false;
        change(() -> {
            try {
                links.put(pkg, domain == null ? "" : domain);
            } catch (JSONException ignored) {
                // put with a valid key and value does not throw; the data stays as it was
            }
            sp.edit().putString("links", links.toString()).apply();
        });
        return true;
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
