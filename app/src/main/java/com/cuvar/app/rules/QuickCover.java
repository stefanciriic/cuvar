package com.cuvar.app.rules;

/**
 * Cover before the block: as soon as Android reports a blocked app opening, the screen is covered with
 * a blank background, and only then comes the real block screen. Here is only when the cover is removed.
 */
public final class QuickCover {
    /** The longest the cover may stay (it does not catch touch, but hides the screen). */
    public static final long MAX_MS = 1500L;
    /** How late Android may be with the window: during that, another app on top does not remove the cover. */
    public static final long LAG_MS = 300L;

    private QuickCover() {
    }

    /**
     * Whether the cover is removed after a check (when the block screen is not shown).
     * seen: the app the check saw in front (null = unknown), cover: the app the cover was put up for.
     */
    public static boolean lift(boolean screenUsable, String seen, String cover, long sinceMs) {
        if (!screenUsable || sinceMs >= MAX_MS || sinceMs < 0) return true;
        if (seen == null) return false;
        // The app was seen and is not blocked; another app after the lag means the user has left.
        return seen.equals(cover) || sinceMs >= LAG_MS;
    }
}
