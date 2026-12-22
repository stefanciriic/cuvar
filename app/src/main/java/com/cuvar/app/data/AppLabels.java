package com.cuvar.app.data;

import android.content.pm.PackageManager;

import com.cuvar.app.i18n.Translit;

/** Installed app name, registered to stay as is (no Cyrillic or translation). */
public final class AppLabels {
    private AppLabels() {
    }

    /** App name, or null if not installed. */
    public static String orNull(PackageManager pm, String pkg) {
        try {
            return Translit.keep(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString());
        } catch (Throwable t) {
            return null;
        }
    }

    /** App name, or the package name if not installed. */
    public static String of(PackageManager pm, String pkg) {
        String label = orNull(pm, pkg);
        return label == null ? pkg : label;
    }
}
