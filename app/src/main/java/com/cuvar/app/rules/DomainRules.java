package com.cuvar.app.rules;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Parent domain rules apply even when a subdomain has its own rule. */
public final class DomainRules {
    private DomainRules() { }

    public static List<String> matching(String host, Collection<String> domains) {
        List<String> matches = new ArrayList<>();
        if (host == null) return matches;
        for (String domain : domains) {
            if (host.equals(domain) || host.endsWith("." + domain)) matches.add(domain);
        }
        matches.sort((a, b) -> {
            int length = Integer.compare(b.length(), a.length());
            return length != 0 ? length : a.compareTo(b);
        });
        return matches;
    }
    /** First domain (narrowest first) whose "site:domain" key is not exempt (dayFree), or null. */
    public static String firstNotFree(List<String> matches, Collection<String> freeKeys) {
        for (String d : matches) if (!freeKeys.contains(ItemKey.site(d))) return d;
        return null;
    }
}
