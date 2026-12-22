package com.cuvar.app.rules;

/** Whether Čuvar is assigned to an Accessibility shortcut (Settings.Secure value, ':'-separated). */
public final class AccessibilityShortcut {
    private AccessibilityShortcut() {}

    /** Exact component comparison: `com.cuvar.app` doesn't match `com.cuvar.app.debug` or vice versa. */
    public static boolean contains(String value, String pkg, String serviceClass) {
        if (value == null || pkg == null || serviceClass == null) return false;
        for (String part : value.split(":")) {
            String c = part.trim();
            int slash = c.indexOf('/');
            if (slash <= 0 || slash == c.length() - 1) continue;
            String p = c.substring(0, slash);
            String cls = c.substring(slash + 1);
            if (cls.startsWith(".")) cls = p + cls; // short form: com.cuvar.app/.GuardService
            if (p.equalsIgnoreCase(pkg) && cls.equalsIgnoreCase(serviceClass)) return true;
        }
        return false;
    }
}
