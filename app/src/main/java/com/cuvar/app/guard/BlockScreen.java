package com.cuvar.app.guard;

import com.cuvar.app.rules.ItemKey;
import com.cuvar.app.rules.UnlockCost;
import com.cuvar.app.GuardService;
import com.cuvar.app.rules.DailySchedule;
import com.cuvar.app.web.BrowserMonitor;

import android.os.Build;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

/** Block screen over everything: showing, hiding, "back" and exiting to the browser's home page. */
public final class BlockScreen {
    private final GuardService svc;

    public BlockScreen(GuardService svc) {
        this.svc = svc;
    }

    public View overlay;
    public String overlayKey;
    public int overlayKind;
    private boolean overlayCooling;   // the pause after an unlock is being shown
    private boolean overlayCode;      // unlocked with the daily code instead of a PIN
    public TextView cooldownLabel;  // countdown to the next possible unlock
    public int overlayFailures;
    public long overlayRetryAt;
    // Blocked site: browser sent back at once, the block screen only says what happened („Zatvori“).
    private String noticeKey;       // the site that message is shown for
    private String noticeBrowser;   // the browser that was sent back
    private String backedKey;       // the site for which back was last pressed
    private long backedAt;
    // Exit after „Zatvori“: back in the browser, again if the same site still shows (see exitBlocked).
    private String exitKey;
    private String exitBrowser;
    private int exitBacks;
    private long exitAt;
    private static final long EXIT_MS = 3000L;
    private static final int EXIT_MAX_BACKS = 3;
    private static final long BACK_RETRY_MS = 10000L;
    // When back leaves the browser (site opened from another app), the message stays this long at least.
    private static final long NOTICE_MIN_MS = 3000L;
    private android.graphics.Rect overlayBounds; // the window the block covers in split screen, or null
    /** The block covers one half of the split screen: the button goes home (leaving split screen). */
    public boolean splitExit;
    // While the block covers one window, follow its bounds (divider moved, keyboard pushes window up).
    private static final long FOLLOW_MS = 400L;
    private final Runnable followBounds = new Runnable() {
        @Override
        public void run() {
            if (overlay == null || overlayBounds == null || overlayKey == null) return;
            com.cuvar.app.ui.Safe.run("followBounds", () -> {
                // After going back the browser no longer shows the blocked site, so the window is found by browser.
                String browser = noticeKey != null && noticeKey.equals(overlayKey) ? noticeBrowser : null;
                android.graphics.Rect b = browser != null ? svc.windows.boundsOf(browser::equals) : svc.blockBounds(overlayKey);
                if (b != null && !b.equals(overlayBounds)) {
                    svc.overlayWindow.move(overlay, b);
                    overlayBounds = b;
                }
            });
            svc.h.postDelayed(this, FOLLOW_MS);
        }
    };

    public static String cooldownText(long left) {
        long min = (left + 59999L) / 60000L;
        return "Otključavanje je iskorišćeno. Sledeće je moguće za " + min + " min.";
    }

    /** The block is about a page in the browser on screen (a site or an unconfirmed address). */
    private boolean inBrowserPage(String key, int kind) {
        return (ItemKey.isSite(key) || kind == GuardService.KIND_ADDRESS || kind == GuardService.KIND_UNSEEN_SITE) && browserForCurrentBlock() != null;
    }

    /** Blocked site in a real browser (not an unconfirmed address or in-app browser): goes back. */
    public boolean sitePage(String key, int kind) {
        return ItemKey.isSite(key) && inBrowserPage(key, kind);
    }

    /**
     * Whether the screen with the sent-back-site message should stay: until „Zatvori“ is pressed or the
     * browser is left, and for the first NOTICE_MIN_MS even outside it (back may have closed the tab).
     */
    public boolean holdsNotice(String front) {
        if (overlay == null || noticeKey == null || !noticeKey.equals(overlayKey)) return false;
        return (front != null && front.equals(noticeBrowser)) || SystemClock.elapsedRealtime() - backedAt < NOTICE_MIN_MS;
    }

    public String browserForCurrentBlock() {
        // first the browser that is really in front (currentPkg may be the browser whose rules are shared)
        if (svc.rawPkg != null && BrowserMonitor.isBrowser(svc.rawPkg)) return svc.rawPkg;
        return svc.currentPkg != null && BrowserMonitor.isBrowser(svc.currentPkg) ? svc.currentPkg : null;
    }

    /**
     * Exit from the block screen. Blocked site in a browser: stay in the browser, just go back
     * in the same tab. Everything else: the phone's home screen.
     */
    public void leaveBlock(String key, int kind) {
        try {
            leave(key, kind);
        } catch (Throwable error) {
            GuardDiagnostics.report("leaveBlock", error);
            // Exit must always work: home screen, then a new check (the block returns if it still applies).
            try {
                svc.performGlobalAction(GuardService.GLOBAL_ACTION_HOME);
            } catch (Throwable ignored) {
                // there is no other way out; the window is still removed below
            }
            try {
                hideOverlay();
            } catch (Throwable e2) {
                GuardDiagnostics.report("leaveBlockHide", e2);
            }
            svc.h.removeCallbacks(svc.recheckSoon);
            svc.h.postDelayed(svc.recheckSoon, 600);
        }
    }

    private void leave(String key, int kind) {
        if (key.equals(noticeKey)) {
            // The browser is already back on the previous page: just remove the screen. If the site still shows
            // (back had nowhere to go), the next check goes back again (exitBlocked).
            String browser = noticeBrowser;
            hideOverlay();
            startExit(key, browser, 1);
            svc.h.removeCallbacks(svc.recheckSoon);
            svc.h.postDelayed(svc.recheckSoon, 300);
            return;
        }
        if (inBrowserPage(key, kind)) {
            // Page in a browser: back in the same tab, without a new tab.
            String browser = browserForCurrentBlock();
            hideOverlay();
            startExit(key, browser, 1);
            // Short wait for the browser to regain focus once our window is gone.
            svc.h.postDelayed(this::pressBack, 150L);
            return;
        }
        hideOverlay();
        svc.performGlobalAction(GuardService.GLOBAL_ACTION_HOME);
        svc.h.removeCallbacks(svc.recheckSoon);
        svc.h.postDelayed(svc.recheckSoon, 600);
    }

    private void startExit(String key, String browser, int backs) {
        exitKey = key;
        exitBrowser = browser;
        exitBacks = backs;
        exitAt = SystemClock.elapsedRealtime();
    }

    private void pressBack() {
        com.cuvar.app.ui.Safe.run("exitBack", () -> {
            try {
                svc.performGlobalAction(GuardService.GLOBAL_ACTION_BACK);
            } finally {
                svc.h.removeCallbacks(svc.recheckSoon);
                svc.h.postDelayed(svc.recheckSoon, 700);
            }
        });
    }

    /**
     * After „Zatvori“ on a browser page: if the same site still shows (redirect, back had nowhere to
     * go), go back once or twice more, then home. While the browser changes pages, a brief
     * „nepoznata adresa“ makes no new screen. Returns true if handled this way (no screen or attempts).
     */
    public boolean exitBlocked(String key, int kind) {
        if (exitKey == null) return false;
        if (SystemClock.elapsedRealtime() - exitAt >= EXIT_MS) {
            exitKey = null;
            return false;
        }
        String front = browserForCurrentBlock();
        if (front == null || !front.equals(exitBrowser)) return false;
        if (key.equals(exitKey) && inBrowserPage(key, kind)) {
            hideOverlay();
            if (exitBacks < EXIT_MAX_BACKS) {
                exitBacks++;
                exitAt = SystemClock.elapsedRealtime();
                pressBack();
            } else {
                exitKey = null;
                svc.performGlobalAction(GuardService.GLOBAL_ACTION_HOME);
            }
            return true;
        }
        return (kind == GuardService.KIND_ADDRESS || kind == GuardService.KIND_UNSEEN_SITE)
                && key.equals(ItemKey.app(exitBrowser));
    }

    /** Wrapper that turns the system "back" (key or gesture) into leaving the page (like „Zatvori“). */
    private View backCatcher(View inner, final String key, final int kind) {
        FrameLayout wrap = new FrameLayout(svc) {
            @Override
            public boolean dispatchKeyEvent(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                    if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) leaveBlock(key, kind);
                    return true;
                }
                return super.dispatchKeyEvent(e);
            }
        };
        wrap.setFocusable(true);
        wrap.setFocusableInTouchMode(true);
        wrap.addView(inner, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        if (Build.VERSION.SDK_INT >= 33) {
            // Android 16 sends "back" as a callback, not as a key.
            wrap.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                private android.window.OnBackInvokedDispatcher dispatcher;
                private android.window.OnBackInvokedCallback callback;

                @Override
                public void onViewAttachedToWindow(View v) {
                    v.requestFocus();
                    dispatcher = v.findOnBackInvokedDispatcher();
                    if (dispatcher != null) {
                        callback = () -> leaveBlock(key, kind);
                        dispatcher.registerOnBackInvokedCallback(
                                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
                    }
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    if (dispatcher != null && callback != null) {
                        dispatcher.unregisterOnBackInvokedCallback(callback);
                        dispatcher = null;
                        callback = null;
                    }
                }
            });
        }
        return wrap;
    }

    /**
     * bounds: the blocked app's window in split screen (the block covers only it, the other half works),
     * or null for the whole screen.
     */
    public void showOverlay(String key, int kind, DailySchedule.Rule rule, boolean cooling, boolean code,
                            android.graphics.Rect bounds) {
        if (overlay != null && key.equals(overlayKey) && kind == overlayKind && sameRule(rule, svc.overlayRule)
                && cooling == overlayCooling && code == overlayCode && (bounds == null) == (overlayBounds == null)) {
            if (bounds != null && !bounds.equals(overlayBounds)) {
                // The split screen divider was moved: the block follows the window.
                svc.overlayWindow.move(overlay, bounds);
                overlayBounds = bounds;
            }
            return;
        }
        if (overlay == null && overlayRetryAt > SystemClock.elapsedRealtime()) return;
        // Replacing one block screen with another: curtain on top, so the app isn't seen in between.
        if (overlay != null) svc.overlayWindow.cover();
        hideOverlay();
        try {
            boolean notice = false;
            String browser = browserForCurrentBlock();
            long now = SystemClock.elapsedRealtime();
            // When the site can be unlocked now (game/quiz, then code), it stays under; „Zatvori“ removes it.
            // Mode, used-up limit and night: the browser is sent back at once.
            if (sitePage(key, kind) && !canUnlock(kind, cooling, code)
                    && !(key.equals(backedKey) && now - backedAt < BACK_RETRY_MS)) {
                // The browser is sent back to the previous page in the same tab at once, without a new tab.
                svc.performGlobalAction(GuardService.GLOBAL_ACTION_BACK);
                backedKey = key;
                backedAt = now;
                notice = true;
                // After NOTICE_MIN_MS a new check removes the message if the browser is no longer in front.
                svc.h.postDelayed(svc::safeCheck, NOTICE_MIN_MS + 100L);
            }
            // In split screen „Zatvori“ goes to the home screen, so it is named that way.
            splitExit = bounds != null && !notice;
            View v = svc.blockOverlayContent.build(key, kind, rule, cooling, code);
            // For a site in a browser our screen also catches system "back": otherwise the browser would get it,
            // close a tab with no history and leave the app instead of returning you to the home page.
            // The message after going back and a half-screen block don't take focus.
            boolean catchBack = inBrowserPage(key, kind) && !notice && bounds == null;
            if (catchBack) v = backCatcher(v, key, kind);
            svc.overlayWindow.show(v, catchBack, svc.rawPkg, bounds);
            overlay = v;
            svc.overlayWindow.uncoverAfterDraw(v);
            overlayBounds = bounds;
            svc.h.removeCallbacks(followBounds);
            if (bounds != null) svc.h.postDelayed(followBounds, FOLLOW_MS);
            overlayKey = key;
            overlayKind = kind;
            svc.overlayRule = rule;
            overlayCooling = cooling;
            overlayCode = code;
            noticeKey = notice ? key : null;
            noticeBrowser = notice ? browser : null;
            overlayFailures = 0;
            overlayRetryAt = 0L;
        } catch (Throwable t) {
            GuardDiagnostics.report("showOverlay", t);
            svc.overlayWindow.uncover();
            overlay = null;
            overlayKey = null;
            cooldownLabel = null;
            overlayFailures = Math.min(5, overlayFailures + 1);
            long delay = Math.min(30000L, 1000L << Math.min(overlayFailures - 1, 4));
            overlayRetryAt = SystemClock.elapsedRealtime() + delay;
            svc.h.removeCallbacks(svc.recheckSoon);
            svc.h.postDelayed(svc.recheckSoon, delay);
        }
    }

    /** The block screen offers an unlock (same conditions as in BlockOverlayContent). */
    private boolean canUnlock(int kind, boolean cooling, boolean code) {
        return code && !cooling && !GuardService.hard(kind) && svc.store.unlock.dailyCodeVisible()
                && UnlockCost.next(svc.store.unlock.unlocksToday()) != null;
    }

    /** Removes the block screen if it is shown for exactly this item (e.g. just unlocked). */
    public void hideIfShowing(String key) {
        if (overlay != null && key.equals(overlayKey)) hideOverlay();
    }

    public void hideOverlay() {
        if (overlay != null) {
            svc.overlayWindow.hide(overlay);
            overlay = null;
            noticeKey = null;
            overlayBounds = null;
            noticeBrowser = null;
            overlayKey = null;
            overlayKind = 0;
            svc.overlayRule = null;
            overlayCooling = false;
            overlayCode = false;
        }
        cooldownLabel = null;
    }

    /** Same mode with the same name and period; otherwise the block screen needs refreshing. */
    private static boolean sameRule(DailySchedule.Rule a, DailySchedule.Rule b) {
        if (a == null || b == null) return a == b;
        return a.id.equals(b.id) && a.name.equals(b.name) && a.start == b.start && a.end == b.end
                && a.days == b.days && a.code == b.code;
    }

    public void overlayGlobalBack() {
        svc.performGlobalAction(GuardService.GLOBAL_ACTION_BACK);
    }
}
