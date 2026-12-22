package com.cuvar.app.rules;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Once: the mode "asks for the daily code outside the period" no longer exists. What it kept locked
 * outside its time becomes a normal lock (app) or a permanent block (site), so nothing gets looser.
 * A disabled mode with a code just loses the code, since it didn't lock before either.
 */
public final class CodeRegimeMigration {
    private CodeRegimeMigration() {
    }

    /** What to lock: apps (lock) and sites (limit 0 = always blocked). */
    public static final class Result {
        public final Set<String> lockApps = new HashSet<>();
        public final Set<String> blockSites = new HashSet<>();
        /** Whether there were modes with a code (there are none after the call). */
        public boolean changed;
    }

    /**
     * Changes the modes in place (code = false) and returns what to lock.
     *
     * @param schedules modes (configured or in effect)
     * @param codeFree  apps that were free outside modes (along with their linked site)
     * @param siteKeys  sites with their own rule; one covering a locked app's site is blocked itself too
     * @param domainsOf linked sites of an app
     */
    public static Result migrate(List<DailySchedule.Rule> schedules, Set<String> codeFree, Collection<String> siteKeys,
                                 Function<String, ? extends Collection<String>> domainsOf) {
        Result out = new Result();
        for (DailySchedule.Rule r : schedules) {
            if (!r.code) continue;
            out.changed = true;
            r.code = false;
            if (!r.enabled) continue;
            for (String pkg : r.apps) if (!codeFree.contains(pkg)) out.lockApps.add(pkg);
            for (String site : r.sites) if (!freed(site, codeFree, domainsOf)) out.blockSites.add(site);
        }
        // Like „Zaključaj“ in the app card: its site's own rule also becomes a permanent block.
        for (String pkg : out.lockApps) {
            for (String base : domainsOf.apply(pkg)) {
                for (String k : siteKeys) if (covers(base, k)) out.blockSites.add(k);
            }
        }
        return out;
    }

    /** The site of an app that was free outside modes was free too. */
    private static boolean freed(String site, Set<String> codeFree, Function<String, ? extends Collection<String>> domainsOf) {
        for (String pkg : codeFree) {
            for (String d : domainsOf.apply(pkg)) if (covers(d, site)) return true;
        }
        return false;
    }

    private static boolean covers(String base, String domain) {
        return DailySchedule.matchDomain(domain, Collections.singleton(base)) != null;
    }
}
