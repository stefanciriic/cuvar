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
    private boolean noSite; // traka je pročitana i u njoj nije sajt (nova kartica, tekst pretrage)
    private boolean inherited; // preuzeto iz prozora ispod (inheritFrom), nije pročitano u ovom prozoru
    private String screen;  // ekran pregledača na kome je traka poslednji put pročitana
    private long missingSince = -1;
    private boolean missing;

    public void readable(String value) {
        host = value;
        noSite = false;
        inherited = false;
        missing = false;
        missingSince = -1;
    }

    /** Traka se vidi, ali u njoj nije sajt: nova kartica, tekst pretrage ili interna stranica pregledača. */
    public void noWebsite() {
        readable(null);
        noSite = true;
    }

    /** Ekran na kome je traka upravo pročitana; nazivi prozorčića (dijalog, meni) se preskaču. */
    public void readOn(String activity) {
        if (isActivity(activity)) screen = activity;
    }

    /**
     * Iskačući prozor istog pregledača nema svoju traku: preuzima ono što je potvrđeno u prozoru ispod njega.
     * Drugi ekran (npr. link otvoren u novom prozoru) ne preuzima ništa, jer može da prikaže drugi sajt. Naziv ekrana
     * ponekad stigne posle prve provere, pa se preuzeto tada briše i čekanje na traku kreće iznova.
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

    /** Traka u ovom prozoru još nije pročitana, niti je nešto preuzeto iz prozora ispod. */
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
     * Pregledač je ponovo otvoren: čekanje na adresnu traku kreće iznova. Inače bi „nema trake“ zapamćeno
     * pre izlaska odmah zaključalo pregledač pri povratku, pre nego što se traka stigne nacrtati.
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
