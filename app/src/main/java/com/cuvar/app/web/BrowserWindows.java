package com.cuvar.app.web;

import com.cuvar.app.GuardService;
import com.cuvar.app.guard.GuardDiagnostics;

import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.List;

/** Windows on screen: the main browser window with the address and other app windows (split screen). */
public final class BrowserWindows {
    private final GuardService svc;

    public BrowserWindows(GuardService svc) {
        this.svc = svc;
    }

    public static final class AppWindow {
        public final String pkg;
        public final String rawPkg;
        public final AccessibilityNodeInfo root;

        public AppWindow(String pkg, String rawPkg, AccessibilityNodeInfo root) {
            this.pkg = pkg;
            this.rawPkg = rawPkg;
            this.root = root;
        }
    }

    /**
     * The browser window with the address bar. When a browser bubble, menu or tip (a small separate window
     * without the bar) is in front, the main window of the same browser is looked up on screen.
     * If there is none, the front window stays.
     */
    public AccessibilityNodeInfo browserAddressRoot(AccessibilityNodeInfo root, String raw, String urlBarId) {
        if (hasNode(root, urlBarId)) return root;
        try {
            for (AccessibilityWindowInfo w : svc.getWindows()) {
                if (w == null || w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                if (w.getId() == root.getWindowId()) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null || r.getPackageName() == null || !raw.equals(r.getPackageName().toString())) continue;
                if (hasNode(r, urlBarId)) return r;
            }
        } catch (Throwable error) {
            GuardDiagnostics.report("addressWindow", error);
        }
        return root;
    }

    private static boolean hasNode(AccessibilityNodeInfo root, String id) {
        if (root == null) return false;
        try {
            List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(id);
            return nodes != null && !nodes.isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Another window of the same browser already checked (main window read instead of the bubble)
     * or just its bubble/menu without an address bar. A real second browser window (split screen)
     * has one.
     */
    public static boolean isSameBrowserWindow(AppWindow other, String raw, String urlBarId,
                                               AccessibilityNodeInfo addressRoot) {
        if (urlBarId == null || !other.rawPkg.equals(raw)) return false;
        if (addressRoot != null && other.root.getWindowId() == addressRoot.getWindowId()) return true;
        return !hasNode(other.root, urlBarId);
    }

    /** When our block screen is in front: the active or focused window (app under the block) is skipped. */
    public static final int FOCUSED = -2;

    /**
     * Other visible app windows; root is kept so site rules can be checked too.
     * Only the window check() already read (frontWindowId) is skipped; -1: none.
     * On MIUI the home screen can be active while an app with a rule is focused, so focus is ignored.
     * A sole app window is read only when not already read (a system window over it, Xiaomi).
     */
    public List<AppWindow> otherAppWindows(int frontWindowId) {
        List<AppWindow> out = new ArrayList<>();
        try {
            List<AccessibilityWindowInfo> apps = appWindows();
            // Only the already read app is on screen (usual case): don't ask the app for content needlessly.
            if (!AppWindowScan.hasOther(apps.size(), frontWindowId, apps.size() == 1 ? apps.get(0).getId() : -1)) return out;
            for (AccessibilityWindowInfo w : apps) {
                if (frontWindowId == FOCUSED ? (w.isActive() || w.isFocused()) : w.getId() == frontWindowId) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null || r.getPackageName() == null) continue;
                String p = r.getPackageName().toString();
                if (p.equals(svc.getPackageName()) || GuardService.TRANSPARENT.contains(p)) continue;
                out.add(new AppWindow(svc.kinds.cloneOf(p), p, r));
            }
        } catch (Throwable error) {
            GuardDiagnostics.report("otherWindows", error);
        }
        return out;
    }

    /**
     * Bounds of the window of the app whose package matches, when several apps are on screen (split screen,
     * floating window); otherwise null, so the block covers the whole screen. Also null if not found.
     */
    public android.graphics.Rect boundsOf(java.util.function.Predicate<String> matches) {
        try {
            List<AccessibilityWindowInfo> apps = appWindows();
            if (apps.size() < 2) return null;
            for (AccessibilityWindowInfo w : apps) {
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null || r.getPackageName() == null) continue;
                if (!matches.test(r.getPackageName().toString())) continue;
                android.graphics.Rect b = new android.graphics.Rect();
                w.getBoundsInScreen(b);
                return b.isEmpty() ? null : b;
            }
        } catch (Throwable error) {
            GuardDiagnostics.report("windowBounds", error);
        }
        return null;
    }

    /** Whether otherAppWindows(frontWindowId) has anything to read; only window id and type, no content. */
    public boolean hasOtherAppWindow(int frontWindowId) {
        try {
            List<AccessibilityWindowInfo> apps = appWindows();
            return AppWindowScan.hasOther(apps.size(), frontWindowId, apps.size() == 1 ? apps.get(0).getId() : -1);
        } catch (Throwable error) {
            GuardDiagnostics.report("otherWindows", error);
            return false;
        }
    }

    private List<AccessibilityWindowInfo> appWindows() {
        List<AccessibilityWindowInfo> apps = new ArrayList<>();
        for (AccessibilityWindowInfo w : svc.getWindows()) {
            if (isAppOrLargeOverlay(w)) apps.add(w);
        }
        return apps;
    }

    /** An app window, or a large system window (a floating window over other apps). */
    private boolean isAppOrLargeOverlay(AccessibilityWindowInfo w) {
        if (w == null) return false;
        if (w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION) return true;
        if (w.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) return false;
        // area is checked before getRoot(), so small windows (bars, navigation) don't drain the battery
        android.graphics.Rect b = new android.graphics.Rect();
        w.getBoundsInScreen(b);
        android.util.DisplayMetrics dm = svc.getResources().getDisplayMetrics();
        return AppWindowScan.largeOverlay(b.width(), b.height(), dm.widthPixels, dm.heightPixels);
    }

    /** Type code of the active window for diagnostics (no package): app|sys|ime|acc|split|none|other. */
    public String activeWindowType() {
        try {
            for (AccessibilityWindowInfo w : svc.getWindows()) {
                if (w == null || !w.isActive()) continue;
                switch (w.getType()) {
                    case AccessibilityWindowInfo.TYPE_APPLICATION: return "app";
                    case AccessibilityWindowInfo.TYPE_SYSTEM: return "sys";
                    case AccessibilityWindowInfo.TYPE_INPUT_METHOD: return "ime";
                    case AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY: return "acc";
                    case AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER: return "split";
                    default: return "other";
                }
            }
        } catch (Throwable ignored) {
            // just a note: without a window list "none" is written
        }
        return "none";
    }

    /** Number of app windows on screen (split screen, floating window); doesn't read app content. */
    public int appWindowCount() {
        int n = 0;
        try {
            for (AccessibilityWindowInfo w : svc.getWindows()) {
                if (w != null && w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION) n++;
            }
        } catch (Throwable ignored) {
            // without a window list returns 0, same as one app on screen (the usual case)
        }
        return n;
    }
}
