package com.cuvar.app.rules;

import java.util.List;
import java.util.function.Predicate;

/** Block kinds and the choice of the one shown. GuardService.KIND_* are the same numbers. */
public final class BlockKind {
    public static final int LOCK = 1;       // app locked (unlocked with the daily code)
    public static final int TIME = 2;       // the app's daily limit is used up
    public static final int SITE = 3;       // site always blocked
    public static final int SITE_TIME = 4;  // the site's daily limit is used up
    public static final int SCHEDULE = 5;   // time-based mode
    // 6 was CODE (outside the period of a mode with a code), removed 14. 11. 2026; the number is not reused.
    public static final int DAY = 7;        // total daily limit used up, nothing is unlocked until midnight
    public static final int NIGHT = 8;      // night block from 22:00, nothing is unlocked until 06:00
    public static final int OPENS = 9;      // the app's opens for today are used up
    public static final int BROWSER = 10;   // a browser whose address Čuvar cannot see, while there are site rules
    public static final int PAUSE = 11;     // short pause before opening a ruled app, after which it continues
    public static final int BREAK = 12;     // mandatory pause after the longest use in one stretch
    public static final int CLONER = 13;    // a cloning app (Parallel Space etc.), while there are app rules
    public static final int INAPP = 14;     // an in-app browser (Instagram, Facebook) whose address is not visible
    public static final int ADDRESS = 15;   // a supported browser, but the address is not confirmed yet
    public static final int FOCUS = 16;     // manual mode: only the chosen apps/sites are allowed
    /**
     * A browser (unknown, in-app or with no address read) while some site is blocked with no unlocking
     * (active mode or used-up site limit). A code would open that site there too, so no unlocking.
     */
    public static final int UNSEEN_SITE = 17;

    private BlockKind() {
    }

    /** Blocks not unlocked even with the code: mode, night, focus, used-up limit, opens, stretch pause. */
    public static boolean hard(int kind) {
        return kind == SCHEDULE || kind == DAY || kind == NIGHT || kind == TIME || kind == SITE_TIME
                || kind == OPENS || kind == BREAK || kind == FOCUS || kind == UNSEEN_SITE;
    }

    /**
     * Block of a browser whose site Čuvar cannot see: normally unlocked with the code, but not while some
     * site is blocked with no unlocking, because that site would then open in this browser.
     */
    public static int unseenSite(int softKind, boolean hardSiteBlock) {
        return hardSiteBlock ? UNSEEN_SITE : softKind;
    }

    /** One rule that is currently blocking an app or site. */
    public static final class Block {
        public final String key;   // "app:package" or "site:domain"
        public final int kind;
        public final DailySchedule.Rule rule;
        public final boolean code; // unlocked with the daily code

        public Block(String key, int kind, DailySchedule.Rule rule, boolean code) {
            this.key = key;
            this.kind = kind;
            this.rule = rule;
            this.code = code;
        }
    }

    /**
     * The first block in force now, in order from the strictest. A hard one always applies; the others
     * do not while their item is unlocked. Unlocking one item does not open the others. Null if none blocks.
     */
    public static Block pick(List<Block> blocks, Predicate<String> unlocked) {
        for (Block b : blocks) {
            if (hard(b.kind) || !unlocked.test(b.key)) return b;
        }
        return null;
    }
}
