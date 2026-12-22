package com.cuvar.app;

import com.cuvar.app.web.Browsers;

/** Known browsers, in-app browsers and the address from the bar text. */
public final class BrowsersTest {
    private static int checks;

    public static void main(String[] args) {
        // Known browsers and the address field.
        check(Browsers.isBrowser("com.android.chrome"), "Chrome je pregledač");
        check(Browsers.isBrowser("org.mozilla.firefox") && Browsers.isBrowser("com.sec.android.app.sbrowser"), "Firefox i Samsung");
        check(!Browsers.isBrowser("com.whatsapp") && !Browsers.isBrowser(null) && !Browsers.isBrowser(""), "Ostalo nije pregledač");
        check("com.android.chrome:id/url_bar".equals(Browsers.addressViewId("com.android.chrome")), "Chrome traka");
        check(Browsers.addressViewId("com.whatsapp") == null && Browsers.addressViewId(null) == null, "Bez trake za ostalo");
        for (String pkg : Browsers.BROWSER_PACKAGES) {
            String id = Browsers.addressViewId(pkg);
            check(id != null && id.startsWith(pkg + ":id/"), "ID trake pripada svom pregledaču: " + pkg);
        }
        check(Browsers.BROWSER_PACKAGES.size() == Browsers.BROWSERS.size(), "Spisak paketa i mapa se slažu");
        boolean fixed = false;
        try {
            Browsers.BROWSERS.put("x", "y");
        } catch (UnsupportedOperationException e) {
            fixed = true;
        }
        check(fixed, "Spisak se ne menja spolja");

        // In-app browser.
        check(Browsers.isInAppBrowserActivity("com.facebook.browser.lite.BrowserLiteActivity"), "Facebook BrowserLite");
        check(Browsers.isInAppBrowserActivity("com.instagram.simplewebview.SimpleWebViewActivity"), "Instagram WebView");
        check(Browsers.isInAppBrowserActivity("org.chromium.chrome.browser.customtabs.CustomTabActivity"), "Custom Tabs");
        check(Browsers.isInAppBrowserActivity("x.InAppBrowserActivity"), "InAppBrowser, bez obzira na velika slova");
        check(!Browsers.isInAppBrowserActivity("com.whatsapp.HomeActivity") && !Browsers.isInAppBrowserActivity(null),
                "Obična aktivnost nije pregledač");

        // The „Nova kartica“ page has no address bar, it is recognized by the search field.
        check("com.android.chrome:id/search_box_text".equals(Browsers.newTabViewId("com.android.chrome:id/url_bar")), "nova kartica");
        check(Browsers.newTabViewId("com.opera.browser:id/url_field") == null && Browsers.newTabViewId(null) == null, "ostali pregledači");

        // Whether the text looks like an address.
        check(Browsers.looksLikeDomain("youtube.com"), "domen");
        check(Browsers.looksLikeDomain("https://m.youtube.com/watch?v=1"), "puna adresa");
        check(Browsers.looksLikeDomain("example.co.uk:8080/a"), "port i putanja");
        check(!Browsers.looksLikeDomain("Pretraži ili upiši adresu"), "tekst sa razmacima nije adresa");
        check(!Browsers.looksLikeDomain("localhost") && !Browsers.looksLikeDomain("a.b"), "bez prave završnice nije adresa");
        check(!Browsers.looksLikeDomain(null) && !Browsers.looksLikeDomain(""), "prazno nije adresa");

        // Domain from the text of an embedded browser's bar.
        check("youtube.com".equals(Browsers.hostFromText("  https://www.YouTube.com/watch?v=1  ")), "čist domen iz adrese");
        check("instagram.com".equals(Browsers.hostFromText("instagram.com")), "samo domen");
        check(Browsers.hostFromText("Podeli") == null, "dugme nije adresa");
        check(Browsers.hostFromText(null) == null, "null");
        StringBuilder longText = new StringBuilder("a.com/");
        while (longText.length() <= 200) longText.append('x');
        check(Browsers.hostFromText(longText) == null, "predugačak tekst (sadržaj stranice) se ne čita kao adresa");
        // A browser without a rule shares the rules with a browser that has them.
        java.util.Set<String> chrome = new java.util.HashSet<>(java.util.Arrays.asList("com.android.chrome"));
        check("com.android.chrome".equals(Browsers.ruledBrowserFor("org.mozilla.firefox", chrome)), "Firefox deli pravila Chrome-a");
        check(Browsers.ruledBrowserFor("com.android.chrome", chrome) == null, "Chrome sa pravilom ostaje svoj");
        check(Browsers.ruledBrowserFor("com.whatsapp", chrome) == null, "Nije pregledač");
        check(Browsers.ruledBrowserFor("org.mozilla.firefox", new java.util.HashSet<String>()) == null, "Nijedan nema pravilo");
        java.util.Set<String> two = new java.util.LinkedHashSet<>(java.util.Arrays.asList("org.mozilla.firefox", "com.brave.browser"));
        check("com.brave.browser".equals(Browsers.ruledBrowserFor("com.android.chrome", two)), "Prvi po redu iz spiska pregledača");
        check(Browsers.ruledBrowserFor(null, chrome) == null && Browsers.ruledBrowserFor("com.android.chrome", null) == null, "null");
        System.out.println("BrowsersTest: " + checks + " checks passed.");
    }

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
}
