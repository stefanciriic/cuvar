package com.cuvar.app.web;

/**
 * Address confidence for one browser window. A toolbar hidden by scrolling or fullscreen keeps the host
 * last verified in that window, because the browser shows the toolbar again when another page loads.
 * The same holds for a toolbar last seen without a website (new tab, search text). A popup window has no toolbar
 * of its own and takes over what was verified in the window under it (see inheritFrom).
 * A window whose address was never read fails closed after a short grace period.
 */
public final class BrowserAddressState {
    public static final long UNKNOWN_GRACE_MS = 3000L;
    /** Browser screens that never show a web page (history, bookmarks, downloads, settings). */
    private static final java.util.regex.Pattern INTERNAL_SCREEN = java.util.regex.Pattern.compile(
            "(?i)^(History|Bookmarks?|Downloads?|Settings|Preferences|ManageSpace|RecentTabs)\\w*Activity$");
    /** Browser's own pages (chrome://history, about:blank...), never a website. */
    private static final java.util.regex.Pattern INTERNAL_ADDRESS = java.util.regex.Pattern.compile(
            "(?i)^\\s*(chrome|chrome-native|chrome-search|edge|brave|vivaldi|kiwi|samsung|internet-native|about):.*");
    private String host;
    private boolean noSite; // the bar was read and it holds no site (new tab, search text)
    private boolean inherited; // taken over from the window below (inheritFrom), not read in this window
    private String screen;  // the browser screen on which the bar was last read
    private long missingSince = -1;
    private boolean missing;

    public void readable(String value) {
        host = value;
        noSite = false;
        inherited = false;
        missing = false;
        missingSince = -1;
    }

    /** The bar is visible but holds no site: new tab, search text or the browser's internal page. */
    public void noWebsite() {
        readable(null);
        noSite = true;
    }

    /** The screen on which the bar was just read; names of small windows (dialog, menu) are skipped. */
    public void readOn(String activity) {
        if (isActivity(activity)) screen = activity;
    }

    /**
     * A popup window of the same browser has no bar of its own: it takes over what was confirmed in the
     * window below it. A different screen (e.g. a link opened in a new window) takes over nothing,
     * since it can show another site. The screen name sometimes arrives after the first check, so what
     * was taken over is then erased and the wait for the bar restarts.
     */
    public void inheritFrom(BrowserAddressState below, String activity) {
        if (verified() && !inherited) return;
        if (inherited && isActivity(activity) && !activity.equals(screen)) readable(null);
        if (below == null || below == this || !below.verified()) return;
        if (isActivity(activity) && !activity.equals(below.screen)) return;
        host = below.host;
        noSite = below.noSite;
        screen = below.screen;
        inherited = true;
    }

    /** The bar in this window has not been read yet, nor was anything taken over from the window below. */
    public boolean unverified() {
        return !verified();
    }

    private boolean verified() {
        return host != null || noSite;
    }

    private static boolean isActivity(String name) {
        return name != null && name.substring(name.lastIndexOf('.') + 1).contains("Activity");
    }

    /** A browser screen without an address bar that cannot show a website, e.g. Chrome history. */
    public void internalScreen() {
        host = null;
        noSite = false;
        inherited = false;
        missing = false;
        missingSince = -1;
    }

    public static boolean isInternalScreen(String activity) {
        if (activity == null) return false;
        String simple = activity.substring(activity.lastIndexOf('.') + 1);
        return INTERNAL_SCREEN.matcher(simple).matches();
    }

    public static boolean isInternalAddress(String text) {
        return text != null && INTERNAL_ADDRESS.matcher(text).matches();
    }

    public void editing() {
        missing = false;
        missingSince = -1;
    }

    public void missing(long elapsedMs) {
        missing = true;
        if (missingSince < 0) missingSince = elapsedMs;
    }

    /**
     * The browser was opened again: the wait for the address bar starts over. Otherwise „nema trake“
     * remembered before leaving would lock the browser right on return, before the bar is drawn.
     */
    public void reopened() {
        if (host != null) return;
        missing = false;
        missingSince = -1;
    }

    public String host() {
        return host;
    }

    public boolean unresolved(long elapsedMs) {
        return missing && !verified() && missingSince >= 0 && elapsedMs - missingSince >= UNKNOWN_GRACE_MS;
    }
}
