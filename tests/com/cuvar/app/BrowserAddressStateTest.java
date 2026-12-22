package com.cuvar.app;

import com.cuvar.app.web.BrowserAddressState;

public final class BrowserAddressStateTest {
    private static int checks;

    public static void main(String[] args) {
        BrowserAddressState s = new BrowserAddressState();
        s.missing(100);
        check(!s.unresolved(3099), "wait briefly for toolbar to render");
        check(s.unresolved(3100), "missing address becomes explicit after grace");
        s.editing();
        check(!s.unresolved(10000), "typing an address is not a missing toolbar");
        s.readable("example.com");
        s.missing(11000);
        check(!s.unresolved(13000) && "example.com".equals(s.host()), "briefly missing toolbar keeps verified host");
        check(!s.unresolved(600000) && "example.com".equals(s.host()),
                "toolbar hidden while reading a long page keeps the verified host and does not lock");
        s.readable("other.org");
        check("other.org".equals(s.host()) && !s.unresolved(600000), "toolbar shown again replaces the host");
        s.missing(700000);
        check(!s.unresolved(900000) && "other.org".equals(s.host()), "hiding again keeps the new host");
        s.readable(null);
        check(s.host() == null && !s.unresolved(900000), "empty new tab clears old host");
        s.missing(910000);
        check(!s.unresolved(912999), "unverified window waits for the toolbar");
        check(s.unresolved(913000), "unverified window does not inherit old host and fails closed");
        BrowserAddressState r = new BrowserAddressState();
        r.missing(0);
        r.reopened();
        r.missing(600000);
        check(!r.unresolved(600000), "reopened browser waits again for the toolbar");
        check(r.unresolved(603000), "reopened browser still fails closed after the wait");
        BrowserAddressState k = new BrowserAddressState();
        k.readable("example.com");
        k.reopened();
        k.missing(600000);
        check("example.com".equals(k.host()) && !k.unresolved(700000), "reopening keeps a verified host");
        BrowserAddressState h = new BrowserAddressState();
        h.missing(0);
        h.internalScreen();
        check(h.host() == null && !h.unresolved(600000), "Chrome history screen without address bar does not lock");
        check(BrowserAddressState.isInternalScreen("org.chromium.chrome.browser.history.HistoryActivity"), "history activity");
        check(BrowserAddressState.isInternalScreen("org.chromium.chrome.browser.bookmarks.BookmarkActivity"), "bookmarks");
        check(BrowserAddressState.isInternalScreen("org.chromium.chrome.browser.download.DownloadActivity"), "downloads");
        check(!BrowserAddressState.isInternalScreen("org.chromium.chrome.browser.ChromeTabbedActivity"), "tabs show websites");
        check(!BrowserAddressState.isInternalScreen("org.chromium.chrome.browser.customtabs.CustomTabActivity"), "custom tabs show websites");
        check(!BrowserAddressState.isInternalScreen(null), "unknown screen fails closed");
        check(BrowserAddressState.isInternalAddress("chrome://history"), "chrome history page");
        check(BrowserAddressState.isInternalAddress("about:blank"), "about page");
        check(!BrowserAddressState.isInternalAddress("youtube.com"), "website");
        check(!BrowserAddressState.isInternalAddress("https://www.youtube.com/watch?v=1"), "website with scheme");
        check(!BrowserAddressState.isInternalAddress("view-source:https://youtube.com"), "view-source still shows the site");
        String tabs = "org.chromium.chrome.browser.ChromeTabbedActivity";
        BrowserAddressState search = new BrowserAddressState();
        search.noWebsite();
        search.missing(0);
        check(search.host() == null && !search.unresolved(600000), "scrolling search results or a new tab does not lock");
        search.readable("blocked.com");
        check("blocked.com".equals(search.host()), "a page opened from search results is recognized");
        search.readable(null);
        search.missing(0);
        check(search.unresolved(3000), "empty toolbar is not a confirmation");

        BrowserAddressState page = new BrowserAddressState();
        page.readable("example.com");
        page.readOn(tabs);
        page.missing(0);
        BrowserAddressState popup = new BrowserAddressState();
        popup.inheritFrom(page, tabs);
        popup.missing(0);
        check("example.com".equals(popup.host()) && !popup.unresolved(600000), "popup keeps the site under it");
        BrowserAddressState dialog = new BrowserAddressState();
        dialog.inheritFrom(page, "org.chromium.chrome.browser.contextmenu.ContextMenuDialog");
        check("example.com".equals(dialog.host()), "dialog class name is not another screen");
        BrowserAddressState second = new BrowserAddressState();
        second.inheritFrom(popup, tabs);
        check("example.com".equals(second.host()), "popup over popup keeps the site");
        BrowserAddressState other = new BrowserAddressState();
        other.inheritFrom(page, "org.chromium.chrome.browser.customtabs.CustomTabActivity");
        other.missing(0);
        check(other.host() == null && other.unresolved(3000), "another browser screen inherits nothing and fails closed");
        BrowserAddressState bad = new BrowserAddressState();
        bad.readable("blocked.com");
        BrowserAddressState overBad = new BrowserAddressState();
        overBad.inheritFrom(bad, null);
        check("blocked.com".equals(overBad.host()), "popup does not hide a blocked site");
        page.readable("own.org");
        page.inheritFrom(bad, tabs);
        check("own.org".equals(page.host()), "a verified window keeps its own address");
        BrowserAddressState fresh = new BrowserAddressState();
        fresh.inheritFrom(new BrowserAddressState(), tabs);
        fresh.inheritFrom(null, tabs);
        fresh.missing(0);
        check(fresh.unresolved(3000), "nothing verified, nothing inherited");

        // The name of the new screen arrives only after the first check: what was taken over is erased.
        String webApp = "org.chromium.chrome.browser.webapps.SameTaskWebApkActivity";
        BrowserAddressState under = new BrowserAddressState();
        under.readable("example.com");
        under.readOn(tabs);
        BrowserAddressState late = new BrowserAddressState();
        late.inheritFrom(under, tabs);
        late.missing(0);
        late.inheritFrom(late, webApp);
        late.missing(500);
        check(late.host() == null && !late.unresolved(3499) && late.unresolved(3500), "late screen name drops the inherited site");
        late.inheritFrom(under, webApp);
        check(late.host() == null, "another screen does not inherit again");
        BrowserAddressState noName = new BrowserAddressState();
        BrowserAddressState noNameUnder = new BrowserAddressState();
        noNameUnder.readable("example.com");
        noName.inheritFrom(noNameUnder, tabs);
        check(noName.host() == null, "unknown screen under a known one inherits nothing");
        BrowserAddressState stays = new BrowserAddressState();
        stays.inheritFrom(under, tabs);
        under.readable("blocked.com");
        stays.inheritFrom(under, tabs);
        check("blocked.com".equals(stays.host()), "open popup follows the page under it");
        stays.readable("own.org");
        stays.inheritFrom(under, webApp);
        check("own.org".equals(stays.host()), "address read in the window itself is not dropped");
        under.noWebsite();
        BrowserAddressState overSearch = new BrowserAddressState();
        overSearch.inheritFrom(under, tabs);
        overSearch.missing(0);
        check(overSearch.host() == null && !overSearch.unresolved(600000), "popup over search results does not lock");
        overSearch.reopened();
        overSearch.editing();
        overSearch.missing(0);
        check(!overSearch.unresolved(600000), "return and typing keep the confirmed search");
        under.internalScreen();
        under.missing(0);
        check(under.unresolved(3000), "internal screen clears the confirmation");
        System.out.println("BrowserAddressStateTest: " + checks + " checks passed.");
    }

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
}
