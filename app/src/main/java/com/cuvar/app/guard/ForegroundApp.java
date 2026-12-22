package com.cuvar.app.guard;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.Build;
import android.os.Process;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Which app is in front, as Android itself records it ("Usage access" permission).
 * This doesn't touch other apps, so Čuvar follows only apps with a rule and browsers via Accessibility.
 */
public final class ForegroundApp {

    private final UsageStatsManager usm;
    private long lastQuery;
    private volatile String last;
    private volatile long lastAt;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "cuvar-usage-events");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean queryPending = new AtomicBoolean();

    public ForegroundApp(Context c) {
        usm = (UsageStatsManager) c.getSystemService(Context.USAGE_STATS_SERVICE);
    }

    /** Stops the background thread when the service stops; nothing is reported after that. */
    public void close() {
        worker.shutdownNow();
    }

    /** Whether the user granted Čuvar usage access. */
    public static boolean granted(Context c) {
        try {
            AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            int mode = Build.VERSION.SDK_INT >= 29
                    ? ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName())
                    : ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** When the app from current() came to the front (System.currentTimeMillis), or 0. */
    public long since() {
        return lastAt;
    }

    /** The last app that came to the front, or null if unknown. */
    public String current() {
        return last;
    }

    /** UsageStats IPC and event iteration can be slow on vendor builds; never run it on the service/UI thread. */
    public void refresh(Runnable onUpdated) {
        if (usm == null || worker.isShutdown() || !queryPending.compareAndSet(false, true)) return;
        try {
            worker.execute(() -> query(onUpdated));
        } catch (RuntimeException rejected) {
            // The thread is stopped (service shutting down): the next call must not wait forever.
            queryPending.set(false);
        }
    }

    private void query(Runnable onUpdated) {
        String old;
        synchronized (this) { old = last; }
        try {
            // The phone clock is needed here: UsageStats records events by it (doesn't decide about rules).
            long now = System.currentTimeMillis();
            long from = lastQuery == 0 ? now - 10 * 60000L : Math.min(lastQuery - 2000L, now - 1000L);
            UsageEvents events = usm.queryEvents(from, now);
            UsageEvents.Event e = new UsageEvents.Event();
            String found = old;
            long foundAt = lastAt;
            while (events != null && events.hasNextEvent()) {
                events.getNextEvent(e);
                if (e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND && e.getPackageName() != null) {
                    found = e.getPackageName();
                    foundAt = e.getTimeStamp();
                }
            }
            synchronized (this) {
                last = found;
                lastAt = foundAt;
                lastQuery = now;
            }
        } catch (Throwable error) {
            // The last known app stays; a passing UsageStats error must not stop the rules.
            GuardDiagnostics.report("usageEvents", error);
        } finally {
            queryPending.set(false);
            try {
                if (onUpdated != null && !worker.isShutdown()) onUpdated.run();
            } catch (Throwable error) {
                GuardDiagnostics.report("usageEventsDone", error);
            }
        }
    }
}
