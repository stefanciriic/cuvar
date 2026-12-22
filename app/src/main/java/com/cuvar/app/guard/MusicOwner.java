package com.cuvar.app.guard;

/**
 * Whose music is playing: the app that was in front when the music started.
 * The block screen stops only a locked app's music, not Spotify and the like in the background.
 */
public final class MusicOwner {
    /** Music was playing before the first check, so who started it is unknown: treated as another's. */
    public static final String UNKNOWN = "";

    private MusicOwner() {
    }

    /**
     * New owner after a check. When music starts, the owner is the front app; while it plays, the owner stays;
     * when it stops, there is no owner (null). first: the first check, so unknown if music just started.
     */
    public static String next(boolean first, boolean wasPlaying, boolean playing, String owner, String front) {
        if (!playing) return null;
        if (first) return UNKNOWN;
        if (!wasPlaying) return front == null ? UNKNOWN : front;
        return owner == null ? UNKNOWN : owner;
    }

    /** Whether the music belongs to another app, so the block screen for {@code front} must not stop it. */
    public static boolean belongsToOther(boolean playing, String owner, String front) {
        return playing && front != null && !front.equals(owner);
    }
}
