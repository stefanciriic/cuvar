package com.cuvar.app.guard;

import com.cuvar.app.rules.ItemKey;
import com.cuvar.app.GuardService;
import com.cuvar.app.data.DayLimits;
import com.cuvar.app.data.Sessions;
import com.cuvar.app.rules.LimitWarnings;
import com.cuvar.app.rules.UsageTracker;
import com.cuvar.app.ui.Ui;

import android.content.Context;
import android.os.SystemClock;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Records measured time for the app and site in front, and warns near the end of the limit. */
public final class UsageAccounting {
    private final GuardService svc;

    public UsageAccounting(GuardService svc) {
        this.svc = svc;
    }

    private final LimitWarnings limitWarnings = new LimitWarnings();

    public Set<String> usageKeys() {
        Set<String> keys = new HashSet<>();
        if (!svc.observationValid || svc.store == null || svc.power == null || svc.keyguard == null || !svc.power.isInteractive()
                || svc.keyguard.isKeyguardLocked() || svc.screen.overlay != null || svc.currentPkg == null) return keys;
        if (svc.currentCall) return keys; // a call doesn't use up the app limit or the total daily limit
        if (tracked(svc, svc.currentPkg)) keys.add(svc.currentPkg);
        for (String host : svc.visibleHosts) {
            // Only time on sites with a rule is measured (for the limit); no history of other sites is kept.
            for (String domain : svc.store.matchingSitesNow(host)) keys.add(ItemKey.site(domain));
        }
        if (countsForDayLimit()) keys.add(DayLimits.GUARDED_KEY);
        return keys;
    }

    /**
     * The total daily limit counts only what it also locks: an app or site with its own rule.
     * Mode-only items, maps, calls and everything else don't use it. An app outside the total limit (dayFree)
     * doesn't use it, but a listed site seen inside it does.
     */
    private boolean countsForDayLimit() {
        if (svc.kinds.exempt().contains(svc.currentPkg)) return false;
        if (svc.kinds.dayGuarded(svc.currentPkg)) return true;
        for (String host : svc.visibleHosts) if (svc.store.dayLimitSite(host) != null) return true;
        return false;
    }

    public void accountUntilNow(Set<String> nextKeys) {
        if (svc.store == null) return;
        try {
            long elapsed = SystemClock.elapsedRealtime();
            long epoch = svc.store.now();
            UsageTracker.Interval interval = nextKeys == null ? svc.usageTracker.checkpoint(elapsed, epoch)
                    : svc.usageTracker.transition(elapsed, epoch, nextKeys);
            if (interval == null) return;
            long dt = interval.toMs - interval.fromMs;
            for (String key : interval.keys) {
                svc.store.usageLog.addUsageBetween(key, interval.fromMs, interval.toMs);
                if (ItemKey.isSite(key) || key.startsWith("web:") || key.equals(DayLimits.GUARDED_KEY)) continue;
                long left = svc.store.sessions.addSession(key, dt);
                if (left > 0 && left <= 60000L && left + dt > 60000L) {
                    Ui.toast(svc, "Čuvar: još minut u komadu, pa pauza od "
                            + Sessions.SESSION_BREAK_MS / 60000L + " min.");
                }
            }
        } catch (Throwable error) {
            GuardDiagnostics.report("usage", error);
        }
    }

    private static final Map<String, Boolean> TRACKED = new HashMap<>();

    /**
     * Only time of apps with an icon in the menu is measured. System windows without an icon
     * (biometrics, permissions, installer) don't enter statistics or limits.
     */
    public static synchronized void forgetTracked(String pkg) {
        if (pkg != null) TRACKED.remove(pkg);
    }

    public static synchronized boolean tracked(Context c, String pkg) {
        Boolean t = TRACKED.get(pkg);
        if (t == null) {
            try {
                t = c.getPackageManager().getLaunchIntentForPackage(pkg) != null;
            } catch (Throwable e) {
                t = true;
            }
            TRACKED.put(pkg, t);
        }
        return t;
    }

    /**
     * Warning 5 and 1 min before the app or site limit runs out, once per threshold a day,
     * so there is time to finish without a sudden cutoff.
     */
    public void warnLimit(String key, String name, int limitMin, long used) {
        long left = limitMin * 60000L - used;
        if (left <= 0 || left > LimitWarnings.FIRST_MS) return;
        if (!limitWarnings.shouldWarn(key, svc.store.day(), left)) return;
        Ui.toast(svc, "Čuvar: limit ističe za " + Ui.fmt(left + 59999L) + " – " + name);
    }
}
