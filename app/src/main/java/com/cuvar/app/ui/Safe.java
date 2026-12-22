package com.cuvar.app.ui;

import android.app.Activity;
import android.view.View;

import com.cuvar.app.guard.GuardDiagnostics;

/**
 * Clicks and scheduled work that must not crash the process: the error is logged and Čuvar carries on.
 * The block screen runs in the service process, so a crash in a quiz or PIN would kill the protection too.
 */
public final class Safe {
    private Safe() {
    }

    public static View.OnClickListener click(String where, View.OnClickListener click) {
        return v -> {
            try {
                click.onClick(v);
            } catch (Throwable error) {
                GuardDiagnostics.report(where, error);
            }
        };
    }

    /** Click with a backup: if the work fails, run fallback (e.g. exit to the home screen). */
    public static View.OnClickListener click(String where, View.OnClickListener click, Runnable fallback) {
        return v -> {
            try {
                click.onClick(v);
            } catch (Throwable error) {
                GuardDiagnostics.report(where, error);
                run(where + "Fallback", fallback);
            }
        };
    }

    /** Run the work right away; the error is reported. */
    public static void run(String where, Runnable work) {
        try {
            if (work != null) work.run();
        } catch (Throwable error) {
            GuardDiagnostics.report(where, error);
        }
    }

    /**
     * Screen drawing: screens run in the same process as the protection, so a crash here would kill it too.
     * On an error the screen is closed with a short message, and the error is logged.
     */
    public static void screen(Activity a, String where, Runnable build) {
        try {
            build.run();
        } catch (Throwable error) {
            GuardDiagnostics.report(where, error);
            run(where + "Toast", () -> Ui.toast(a, "Ekran nije mogao da se otvori. Greška je zabeležena."));
            a.finish();
        }
    }

    /** Work for a Handler (postDelayed): same as run, but as a Runnable. */
    public static Runnable task(String where, Runnable work) {
        return () -> run(where, work);
    }
}
