package com.cuvar.app.guard;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Local diagnostics: an error goes to logcat (at most once a minute per place) and to an on-phone
 * log. Never the error message, addresses, packages or screen content (see ErrorLog).
 */
public final class GuardDiagnostics {
    private static final String FILE = "cuvar_errors";
    private static final String KEY = "log";
    private static final long SAVE_EVERY_MS = 10000L;
    private static final Map<String, Long> LAST = new HashMap<>();
    private static SharedPreferences prefs;
    private static ErrorLog log;
    private static long savedAt;
    private static boolean dirty;
    /** Clock shown in the log; the service swaps it for the trusted one (store.now()) once started. */
    private static volatile LongSupplier clock = System::currentTimeMillis;

    private GuardDiagnostics() { }

    /** Called once, at process start. A separate file, so corrupted settings don't break the log. */
    public static synchronized void init(Context c) {
        if (prefs != null) return;
        try {
            prefs = c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
            log = ErrorLog.parse(prefs.getString(KEY, ""));
        } catch (Throwable error) {
            log = new ErrorLog();
            Log.e("CuvarGuard", "diagnosticsInit:" + error.getClass().getSimpleName());
        }
    }

    public static void useClock(LongSupplier now) {
        if (now != null) clock = now;
    }

    public static synchronized void report(String operation, Throwable error) {
        long el = SystemClock.elapsedRealtime();
        record(operation, error);
        if (dirty && el - savedAt >= SAVE_EVERY_MS) save(false);
        Long last = LAST.get(operation);
        if (last != null && el - last < 60000L) return;
        LAST.put(operation, el);
        Log.e("CuvarGuard", operation + ": " + (error == null ? "?" : error.getClass().getSimpleName())
                + " @" + ErrorLog.frame(error));
    }

    /** Note without an error (e.g. curtain lifted without a block);
     *  detail is only codes, never a package, address or text. */
    public static synchronized void note(String where, String type, String detail) {
        if (log == null) return;
        log.record(where, type, detail, now());
        dirty = true;
        if (SystemClock.elapsedRealtime() - savedAt >= SAVE_EVERY_MS) save(false);
    }

    /** Uncaught crash: written at once (commit), because the process disappears afterwards. */
    public static synchronized void crash(Throwable error) {
        record("crash", error);
        save(true);
    }

    /** Writes what hasn't been saved (e.g. when the service shuts down). */
    public static synchronized void flush() {
        if (dirty) save(false);
    }

    public static synchronized List<ErrorLog.Entry> entries() {
        return log == null ? new ErrorLog().entries() : log.entries();
    }

    public static synchronized void clear() {
        if (log == null) return;
        log.clear();
        save(false);
    }

    private static void record(String operation, Throwable error) {
        if (log == null) return;
        log.record(operation, error, now());
        dirty = true;
    }

    private static long now() {
        try {
            return clock.getAsLong();
        } catch (Throwable ignored) {
            return System.currentTimeMillis(); // only for display in the log, not for rules
        }
    }

    private static void save(boolean now) {
        if (prefs == null || log == null) return;
        try {
            SharedPreferences.Editor e = prefs.edit().putString(KEY, log.serialize());
            if (now) e.commit(); else e.apply();
            dirty = false;
            savedAt = SystemClock.elapsedRealtime();
        } catch (Throwable error) {
            Log.e("CuvarGuard", "diagnosticsSave:" + error.getClass().getSimpleName());
        }
    }
}
