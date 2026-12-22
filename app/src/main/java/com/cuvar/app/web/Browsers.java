package com.cuvar.app.web;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Known browsers and recognizing an address from text, without Android (tested on the computer). */
public final class Browsers {
    private static final Pattern IN_APP_BROWSER = Pattern.compile(
            "(?i).*(browserlite|inappbrowser|browseractivity|webviewactivity|webbrowser|customtab).*");
    private static final Pattern DOMAIN = Pattern.compile(
            "(?i)^(https?://)?([a-z0-9-]+\\.)+[a-z]{2,}(:[0-9]+)?([/?#]\\S*)?$");

    /** browser package -> ID of the address field */
    public static final Map<String, String> BROWSERS;
    public static final Set<String> BROWSER_PACKAGES;

    static {
        Map<String, String> browsers = new LinkedHashMap<>();
        browsers.put("com.android.chrome", "com.android.chrome:id/url_bar");
        browsers.put("com.chrome.beta", "com.chrome.beta:id/url_bar");
        browsers.put("com.brave.browser", "com.brave.browser:id/url_bar");
        browsers.put("com.microsoft.emmx", "com.microsoft.emmx:id/url_bar");
        browsers.put("com.vivaldi.browser", "com.vivaldi.browser:id/url_bar");
        browsers.put("com.sec.android.app.sbrowser", "com.sec.android.app.sbrowser:id/location_bar_edit_text");
        browsers.put("org.mozilla.firefox", "org.mozilla.firefox:id/mozac_browser_toolbar_url_view");
        browsers.put("com.chrome.dev", "com.chrome.dev:id/url_bar");
        browsers.put("com.chrome.canary", "com.chrome.canary:id/url_bar");
        browsers.put("com.kiwibrowser.browser", "com.kiwibrowser.browser:id/url_bar");
        // Addresses for these browsers are not checked on a phone; if not found, same as with no address read.
        browsers.put("org.mozilla.firefox_beta", "org.mozilla.firefox_beta:id/mozac_browser_toolbar_url_view");
        browsers.put("org.mozilla.fenix", "org.mozilla.fenix:id/mozac_browser_toolbar_url_view");
        browsers.put("org.mozilla.focus", "org.mozilla.focus:id/mozac_browser_toolbar_url_view");
        browsers.put("com.opera.browser", "com.opera.browser:id/url_field");
        browsers.put("com.opera.mini.native", "com.opera.mini.native:id/url_field");
        browsers.put("com.duckduckgo.mobile.android", "com.duckduckgo.mobile.android:id/omnibarTextInput");
        BROWSERS = Collections.unmodifiableMap(browsers);
        BROWSER_PACKAGES = Collections.unmodifiableSet(new LinkedHashSet<>(browsers.keySet()));
    }

    private Browsers() {
    }

    public static boolean isBrowser(String pkg) {
        return pkg != null && BROWSERS.containsKey(pkg);
    }

    /**
     * A known browser without its own rule shares the rules of the first (in list order) known browser
     * that has them. Returns that browser, or null when pkg is not a known browser, has its own rule,
     * or no other has one.
     */
    public static String ruledBrowserFor(String pkg, Collection<String> guarded) {
        if (!isBrowser(pkg) || guarded == null || guarded.contains(pkg)) return null;
        for (String b : BROWSER_PACKAGES) if (guarded.contains(b)) return b;
        return null;
    }

    /** ID of the address field in a browser, or null when the package is not a known browser. */
    public static String addressViewId(String pkg) {
        return pkg == null ? null : BROWSERS.get(pkg);
    }

    /**
     * The search field on the „Nova kartica“ page (Chrome and relatives), which has no address bar;
     * null for others.
     */
    public static String newTabViewId(String addressViewId) {
        String bar = ":id/url_bar";
        if (addressViewId == null || !addressViewId.endsWith(bar)) return null;
        return addressViewId.substring(0, addressViewId.length() - bar.length()) + ":id/search_box_text";
    }

    /** An app screen that is an embedded browser (Facebook, Instagram, Custom Tabs...). */
    public static boolean isInAppBrowserActivity(String activity) {
        return activity != null && IN_APP_BROWSER.matcher(activity).matches();
    }

    public static boolean looksLikeDomain(String text) {
        return text != null && DOMAIN.matcher(text).matches();
    }

    /** Domain from an embedded browser's bar text, or null if it is not an address (or is too long). */
    public static String hostFromText(CharSequence value) {
        if (value == null || value.length() > 200) return null;
        String text = value.toString().trim();
        return looksLikeDomain(text) ? Hosts.hostOf(WebAddress.real(text)) : null;
    }
}
