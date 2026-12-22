package com.cuvar.app.rules;

/** Key of an item under a rule: "app:package" or "site:domain" (block, opens, site time). */
public final class ItemKey {
    public static final String APP = "app:";
    public static final String SITE = "site:";

    private ItemKey() {
    }

    public static String app(String pkg) {
        return APP + pkg;
    }

    public static String site(String domain) {
        return SITE + domain;
    }

    public static boolean isApp(String key) {
        return key != null && key.startsWith(APP);
    }

    public static boolean isSite(String key) {
        return key != null && key.startsWith(SITE);
    }

    /** Package or domain from the key; a key without a known prefix is returned as is. */
    public static String name(String key) {
        if (isApp(key)) return key.substring(APP.length());
        if (isSite(key)) return key.substring(SITE.length());
        return key;
    }
}
