package com.cuvar.app.guard;

import com.cuvar.app.rules.ForegroundTime;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.SystemClock;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Time per app for statistics display, from Android's records (same source as Digital Wellbeing).
 * Čuvar's own measuring skips calls and time when it didn't see what's in front, so it showed less.
 * Limits still use Čuvar's measuring by the trusted clock. The query runs on a separate thread
 * (slow on some phones).
 */
public final class AndroidUsage {
    private AndroidUsage() { }

    private static final long TODAY_FRESH_MS = 30000L;
    private static final Map<String, Map<String, Long>> CACHE = new HashMap<>();
    private static final Map<String, Long> CACHED_AT = new HashMap<>();
    private static final Map<String, Long> CACHED_UNTIL = new HashMap<>();
    private static final Set<String> PENDING = new HashSet<>();
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "cuvar-usage-day");
        t.setDaemon(true);
        return t;
    });

    /**
     * Time per package for day "yyyyMMdd" if already computed, else null. When data is missing or stale,
     * it is computed in the background and then onReady is called (on the background thread).
     */
    public static Map<String, Long> day(Context c, String dayKey, String todayKey, Runnable onReady) {
        if (!ForegroundApp.granted(c)) return null;
        Context app = c.getApplicationContext();
        synchronized (CACHE) {
            Map<String, Long> m = CACHE.get(dayKey);
            Long at = CACHED_AT.get(dayKey);
            Long until = CACHED_UNTIL.get(dayKey);
            // A day computed while still running doesn't cover the whole day: recompute after midnight.
            boolean stale = m == null || at == null || until == null
                    || ForegroundTime.needsReload(true, until, dayEnd(dayKey),
                    SystemClock.elapsedRealtime() - at, TODAY_FRESH_MS);
            if (stale && PENDING.add(dayKey)) {
                try {
                    WORKER.execute(() -> load(app, dayKey, onReady));
                } catch (RuntimeException rejected) {
                    PENDING.remove(dayKey);
                }
            }
            return m;
        }
    }

    /** End of day "yyyyMMdd" (start of the next one) in ms. */
    private static long dayEnd(String dayKey) {
        try {
            Calendar cal = Calendar.getInstance();
            cal.setTime(new SimpleDateFormat("yyyyMMdd", Locale.US).parse(dayKey));
            cal.add(Calendar.DAY_OF_MONTH, 1);
            return cal.getTimeInMillis();
        } catch (java.text.ParseException bad) {
            return Long.MIN_VALUE; // invalid key: treated as covered, no recomputation
        }
    }

    private static void load(Context c, String dayKey, Runnable onReady) {
        boolean ok = false;
        try {
            Calendar cal = Calendar.getInstance();
            cal.setTime(new SimpleDateFormat("yyyyMMdd", Locale.US).parse(dayKey));
            long from = cal.getTimeInMillis();
            long end = dayEnd(dayKey);
            // The phone clock is needed here: Android records events by it (display only, not rules).
            long to = Math.min(end, System.currentTimeMillis());
            Map<String, Long> result = Collections.emptyMap();
            if (to > from) {
                UsageStatsManager usm = (UsageStatsManager) c.getSystemService(Context.USAGE_STATS_SERVICE);
                // Three hours before midnight, to know what was already open when the day started.
                UsageEvents events = usm == null ? null : usm.queryEvents(from - 3 * 3600000L, to);
                List<ForegroundTime.Event> list = new ArrayList<>();
                UsageEvents.Event e = new UsageEvents.Event();
                while (events != null && events.hasNextEvent()) {
                    events.getNextEvent(e);
                    int type = e.getEventType();
                    if (type == ForegroundTime.RESUMED || type == ForegroundTime.PAUSED || type == ForegroundTime.STOPPED
                            || type == ForegroundTime.SCREEN_OFF || type == ForegroundTime.KEYGUARD_SHOWN
                            || type == ForegroundTime.SHUTDOWN) {
                        list.add(new ForegroundTime.Event(e.getTimeStamp(), type, e.getPackageName(), e.getClassName()));
                    }
                }
                if (!list.isEmpty()) result = ForegroundTime.perApp(list, from, to);
            }
            synchronized (CACHE) {
                CACHE.put(dayKey, result);
                CACHED_AT.put(dayKey, SystemClock.elapsedRealtime());
                CACHED_UNTIL.put(dayKey, to);
            }
            ok = true;
        } catch (Throwable error) {
            GuardDiagnostics.report("androidUsage", error);
        } finally {
            synchronized (CACHE) { PENDING.remove(dayKey); }
        }
        if (ok && onReady != null) {
            try {
                onReady.run();
            } catch (Throwable error) {
                GuardDiagnostics.report("androidUsageDone", error);
            }
        }
    }
}
