package com.cuvar.app.guard;

import java.util.Locale;

/** Recognizing system screens by package, activity or text (without reading app content). */
public final class SystemScreens {
    /** Words from the app uninstall screen (in the installer and Play Store Čuvar may only be updated). */
    public static final String[] UNINSTALL = {"uninstall", "deinstal", "деинстал", "ukloni", "уклони", "obriši", "обриши", // no translation: words from the system screen
            "izbriši", "избриши", "delete", "remove"}; // no translation

    /** Digital Wellbeing (Google, Samsung): AppKinds.SETTINGS_APPS uses this list to track events. */
    public static final String[] WELLBEING_APPS = {"com.google.android.apps.wellbeing", "com.samsung.android.forest"};

    private SystemScreens() {
    }

    /** Call screen by name (e.g. VoipActivityV2, PhoneFragmentActivity, RtcCallActivity), not history. */
    public static boolean callScreen(String cls) {
        String n = cls.substring(cls.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (n.contains("log") || n.contains("history") || n.contains("link") || n.contains("setting")
                || n.contains("info") || n.contains("contact") || n.contains("picker") || n.contains("permission")) {
            return false;
        }
        return n.contains("call") || n.contains("voip") || n.startsWith("phone");
    }

    /** Phone settings, app install/uninstall, Play Store, Digital Wellbeing and such system screens. */
    public static boolean settingsLike(String p) {
        return wellbeing(p) || p.contains("settings") || p.contains("packageinstaller") || p.contains("permissioncontroller")
                || p.contains("securitycenter") || p.contains("safecenter") || p.contains("accessibility")
                || p.equals("com.android.vending") || p.equals("com.samsung.android.lool");
    }

    /** Digital Wellbeing (Google and Samsung): Čuvar can be paused or given a timer there. */
    public static boolean wellbeing(String p) {
        for (String w : WELLBEING_APPS) {
            if (w.equals(p)) return true;
        }
        return false;
    }

    /** Installer screen or Play Store: Čuvar may be updated there, only uninstalling is closed. */
    public static boolean installer(String p) {
        return p.contains("packageinstaller") || p.equals("com.android.vending");
    }

    /** Whether screen text mentions Čuvar (but not „čuvar ekrana“, which is a screen setting). */
    public static boolean namesGuard(String text) {
        String s = text.toLowerCase(Locale.ROOT).replaceAll("(čuvar|чувар)[a-zа-я]* (ekrana|екрана)", ""); // no translation: screen recognition
        return s.contains("čuvar") || s.contains("чувар"); // no translation: name on the system screen
    }
}
