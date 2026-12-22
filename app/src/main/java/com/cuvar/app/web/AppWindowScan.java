package com.cuvar.app.web;

/** Whether there are app windows other than the one check() already read (without reading content). */
public final class AppWindowScan {
    private AppWindowScan() {
    }

    /**
     * appCount: number of app windows; frontWindowId: the window read (negative: none was read
     * or our own screen is in front); onlyAppWindowId: id of the only app window when appCount is 1.
     * A single window that was not read (a system window is in front, over the app, Xiaomi) is checked.
     */
    public static boolean hasOther(int appCount, int frontWindowId, int onlyAppWindowId) {
        if (appCount >= 2) return true;
        if (appCount < 1 || frontWindowId < 0) return false;
        return onlyAppWindowId != frontWindowId;
    }

    /** A large system window (floating „chat head“ spread over the screen): area at least 20% of it. */
    public static boolean largeOverlay(int w, int h, int screenW, int screenH) {
        if (w <= 0 || h <= 0 || screenW <= 0 || screenH <= 0) return false;
        return (long) w * h * 5L >= (long) screenW * screenH;
    }
}
