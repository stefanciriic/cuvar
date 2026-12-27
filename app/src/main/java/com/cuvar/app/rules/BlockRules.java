package com.cuvar.app.rules;

import com.cuvar.app.rules.BlockKind.Block;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Which blocks apply now to the front app and to the other windows on screen.
 * The order in the list matters: BlockKind.pick shows the first block that applies.
 */
public final class BlockRules {
    private BlockRules() {
    }

    /** Rule state read from Store and app kinds; the test substitutes its own. */
    public interface Facts {
        /** Phone, SMS, home screen: never blocked. */
        boolean exempt(String pkg);
        /** An app under some rule, even only in a mode (for the night). */
        boolean guarded(String pkg);
        boolean dayLimitReached();
        /** App under the total daily limit: own all-day rule, not outside the limit (see DayLimit.coversApp). */
        boolean dayGuarded(String pkg);
        /** A domain from the site list (not only from a mode) that covers host, or null: under the total limit. */
        String daySite(String host);
        boolean nightActive();
        boolean nightBlocksApp(String pkg);
        /** A domain with a rule (list or mode) that covers host, or null. */
        String siteGuarded(String host);
        boolean focusActive();
        boolean focusAllowsApp(String pkg);
        boolean focusAllowsSite(String host);
        boolean onBreak(String pkg);
        DailySchedule.Rule scheduleApp(String pkg);
        DailySchedule.Rule scheduleSite(String host);
        boolean appLock(String pkg);
        int appLimit(String pkg);
        long usedApp(String pkg);
        List<String> matchingSites(String host);
        int siteLimit(String domain);
        long usedSite(String domain);
        boolean unknownBrowser(String pkg);
        boolean cloner(String pkg);
        boolean hasSiteRules();
        /** Some site is now blocked with no unlocking (see BlockKind.unseenSite). */
        boolean hardSiteBlock();
        /** Warning before the limit runs out (may show a message). */
        void warnApp(String pkg, int limit, long used);
        void warnSite(String domain, int limit, long used);
    }

    /** The front app and what is known about the site in it. */
    public static final class Front {
        public final String pkg;
        public final String host;          // the visible site, or null
        public final boolean browsing;     // browser, in-app browser or WebAPK
        public final boolean embedded;     // in-app browser or WebAPK (the address is not read from the bar)
        public final boolean opensBlocked; // today's opens are used up
        public final boolean addressUnresolved;

        public Front(String pkg, String host, boolean browsing, boolean embedded, boolean opensBlocked, boolean addressUnresolved) {
            this.pkg = pkg;
            this.host = host;
            this.browsing = browsing;
            this.embedded = embedded;
            this.opensBlocked = opensBlocked;
            this.addressUnresolved = addressUnresolved;
        }
    }

    /** Another window on screen (split screen, floating window). */
    public static final class Window {
        public final String pkg;
        public final String host;            // the site that was read, or null
        public final boolean addressUnknown; // a browser whose address is not yet confirmed
        public final boolean embeddedUnknown; // in-app browser without a visible address

        public Window(String pkg, String host, boolean addressUnknown, boolean embeddedUnknown) {
            this.pkg = pkg;
            this.host = host;
            this.addressUnknown = addressUnknown;
            this.embeddedUnknown = embeddedUnknown;
        }
    }

    /**
     * All rules for the front app, from the strictest: total daily limit, night, focus, opens, pause,
     * time mode, then app and site.
     */
    public static List<Block> front(Facts f, Front s) {
        List<Block> out = new ArrayList<>();
        String pkg = s.pkg;
        String appKey = ItemKey.app(pkg);
        boolean web = s.browsing && s.host != null;
        boolean exempt = f.exempt(pkg);
        if (f.dayLimitReached() && !exempt) {
            String site = web ? f.daySite(s.host) : null;
            if (f.dayGuarded(pkg)) {
                out.add(new Block(appKey, BlockKind.DAY, null, false));
            } else if (site != null) {
                out.add(new Block(ItemKey.site(site), BlockKind.DAY, null, false));
            }
        }
        if (f.nightActive() && !exempt) {
            String site = web ? f.siteGuarded(s.host) : null;
            // A browser without a night block does not free the sites with rules that are opened in it.
            if (f.guarded(pkg) && f.nightBlocksApp(pkg)) {
                out.add(new Block(appKey, BlockKind.NIGHT, null, false));
            } else if (site != null) {
                out.add(new Block(ItemKey.site(site), BlockKind.NIGHT, null, false));
            }
        }
        Block focus = focus(f, pkg, web ? s.host : null);
        if (focus != null) out.add(focus);
        // An exempt app gets none of its own blocks (as in appOnly); the site open in it still counts.
        if (s.opensBlocked && !exempt) out.add(new Block(appKey, BlockKind.OPENS, null, false));
        if (!exempt && f.onBreak(pkg)) out.add(new Block(appKey, BlockKind.BREAK, null, false));
        DailySchedule.Rule rule = exempt ? null : f.scheduleApp(pkg);
        if (rule != null) out.add(new Block(appKey, BlockKind.SCHEDULE, rule, false));
        DailySchedule.Rule siteRule = web ? f.scheduleSite(s.host) : null;
        if (siteRule != null) {
            out.add(new Block(ItemKey.site(DailySchedule.matchDomain(s.host, siteRule.sites)), BlockKind.SCHEDULE, siteRule, false));
        }
        if (rule == null && !exempt) {
            int limit = f.appLimit(pkg);
            boolean timeUp = limit > 0 && f.usedApp(pkg) >= limit * 60000L;
            if (limit > 0 && !timeUp) f.warnApp(pkg, limit, f.usedApp(pkg));
            if (f.appLock(pkg) || timeUp) {
                out.add(new Block(appKey, timeUp ? BlockKind.TIME : BlockKind.LOCK, null, true));
            }
        }
        if (f.unknownBrowser(pkg)) out.add(new Block(appKey, unseen(f, BlockKind.BROWSER), null, true));
        if (f.cloner(pkg)) out.add(new Block(appKey, BlockKind.CLONER, null, true));
        if (s.embedded && s.host == null && f.hasSiteRules()) {
            // Address not visible and there are site rules: else a blocked site would open via a link in the app.
            out.add(new Block(appKey, unseen(f, BlockKind.INAPP), null, true));
        }
        if (s.addressUnresolved && f.hasSiteRules()) out.add(new Block(appKey, unseen(f, BlockKind.ADDRESS), null, true));
        if (s.browsing) siteLimits(f, out, s.host, true);
        return out;
    }

    /** Blocks for the other windows on screen; each is checked even when another block already wins. */
    public static List<Block> windows(Facts f, List<Window> windows, Predicate<String> unlocked) {
        List<Block> out = new ArrayList<>();
        for (Window w : windows) {
            Block b = appOnly(f, w.pkg, unlocked);
            if (b != null) out.add(b);
            String appKey = ItemKey.app(w.pkg);
            if (w.addressUnknown && f.hasSiteRules()) out.add(new Block(appKey, unseen(f, BlockKind.ADDRESS), null, true));
            if (w.embeddedUnknown && f.hasSiteRules()) out.add(new Block(appKey, unseen(f, BlockKind.INAPP), null, true));
            Block focus = focus(f, w.pkg, w.host);
            if (focus != null) out.add(focus);
            if (w.host != null) windowSite(f, out, w.pkg, w.host);
        }
        return out;
    }

    /**
     * The block for an app that is on screen but not focused (without sites and open counts), or null.
     * The first in order; an unlocked item does not block, except with a hard block.
     */
    public static Block appOnly(Facts f, String p, Predicate<String> unlocked) {
        if (f.exempt(p)) return null;
        String k = ItemKey.app(p);
        Block b = null;
        if (f.dayLimitReached() && f.dayGuarded(p)) {
            b = new Block(k, BlockKind.DAY, null, false);
        } else if (f.guarded(p) && f.nightBlocksApp(p)) {
            b = new Block(k, BlockKind.NIGHT, null, false);
        } else if (f.onBreak(p)) {
            b = new Block(k, BlockKind.BREAK, null, false);
        } else {
            DailySchedule.Rule rule = f.scheduleApp(p);
            if (rule != null) {
                b = new Block(k, BlockKind.SCHEDULE, rule, false);
            } else {
                int limit = f.appLimit(p);
                boolean timeUp = limit > 0 && f.usedApp(p) >= limit * 60000L;
                if (f.appLock(p) || timeUp) {
                    b = new Block(k, timeUp ? BlockKind.TIME : BlockKind.LOCK, null, true);
                } else if (f.unknownBrowser(p)) {
                    b = new Block(k, unseen(f, BlockKind.BROWSER), null, true);
                } else if (f.cloner(p)) {
                    b = new Block(k, BlockKind.CLONER, null, true);
                }
            }
        }
        if (b != null && !BlockKind.hard(b.kind) && unlocked.test(k)) return null;
        return b;
    }

    /** Focus blocks everything except the chosen apps and sites; host is null when no site is visible. */
    static Block focus(Facts f, String pkg, String host) {
        if (!f.focusActive() || f.exempt(pkg) || f.focusAllowsApp(pkg)) return null;
        if (host != null && f.focusAllowsSite(host)) return null;
        return new Block(ItemKey.app(pkg), BlockKind.FOCUS, null, false);
    }

    /** A site in another window: daily limit, night, mode, then the site limit. */
    static void windowSite(Facts f, List<Block> out, String pkg, String host) {
        if (!f.exempt(pkg)) {
            String daySite = f.dayLimitReached() ? f.daySite(host) : null;
            if (daySite != null) out.add(new Block(ItemKey.site(daySite), BlockKind.DAY, null, false));
            String guardedSite = f.nightActive() ? f.siteGuarded(host) : null;
            if (guardedSite != null) out.add(new Block(ItemKey.site(guardedSite), BlockKind.NIGHT, null, false));
        }
        DailySchedule.Rule rule = f.scheduleSite(host);
        if (rule != null) {
            out.add(new Block(ItemKey.site(DailySchedule.matchDomain(host, rule.sites)), BlockKind.SCHEDULE, rule, false));
        }
        siteLimits(f, out, host, false);
    }

    /** Listed sites covering host: always blocked or limit used up; else a warning before it runs out. */
    static void siteLimits(Facts f, List<Block> out, String host, boolean warn) {
        for (String domain : f.matchingSites(host)) {
            int limit = f.siteLimit(domain);
            String key = ItemKey.site(domain);
            if (limit == 0) {
                out.add(new Block(key, BlockKind.SITE, null, true));
            } else if (limit > 0 && f.usedSite(domain) >= limit * 60000L) {
                out.add(new Block(key, BlockKind.SITE_TIME, null, true));
            } else if (limit > 0 && warn) {
                f.warnSite(domain, limit, f.usedSite(domain));
            }
        }
    }

    private static int unseen(Facts f, int softKind) {
        return BlockKind.unseenSite(softKind, f.hardSiteBlock());
    }
}
