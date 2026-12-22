package com.cuvar.app;

import android.app.Application;
import android.os.StrictMode;

import com.cuvar.app.data.Store;
import com.cuvar.app.guard.GuardDiagnostics;
import com.cuvar.app.ui.Safe;
import com.cuvar.app.ui.Ui;

/** Process startup: the error log and recording crashes before Android handles them. */
public final class CuvarApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        GuardDiagnostics.init(this);
        Ui.warmUp(this);
        // Rules are read from disk right away, on a background thread: screen and protection then do not wait
        // for them on the main thread. Store.get is synchronized, so an early caller just waits for that object.
        new Thread(() -> Safe.run("storePreload", () -> Store.get(this)), "cuvar-store").start();
        if (BuildConfig.DEBUG) {
            // Debug build only: slow work on the main thread and forgotten resources show up in logcat.
            StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads().detectDiskWrites().detectCustomSlowCalls().penaltyLog().build());
            StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder()
                    .detectLeakedClosableObjects().detectActivityLeaks().detectLeakedRegistrationObjects()
                    .penaltyLog().build());
        }
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                GuardDiagnostics.crash(error);
            } catch (Throwable ignored) {
                // logging must not prevent normal crash handling
            }
            // The crash is not swallowed: Android still kills the process and restarts the service.
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }
}
