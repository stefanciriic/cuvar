package com.cuvar.app;

import com.cuvar.app.rules.ItemKey;
import com.cuvar.app.rules.BlockRules;
import com.cuvar.app.guard.GuardFacts;
import com.cuvar.app.data.AppLabels;
import com.cuvar.app.data.Store;
import com.cuvar.app.web.BrowserWindows;
import com.cuvar.app.guard.AppKinds;
import com.cuvar.app.guard.UsageAccounting;
import com.cuvar.app.guard.BlockScreen;

import com.cuvar.app.guard.BlockOverlayContent;
import com.cuvar.app.guard.ForegroundApp;
import com.cuvar.app.guard.GuardDiagnostics;
import com.cuvar.app.guard.GuardOverlayWindow;
import com.cuvar.app.guard.LoadMeter;
import com.cuvar.app.guard.PauseOverlayContent;
import com.cuvar.app.guard.SystemScreens;
import com.cuvar.app.rules.BlockKind;
import com.cuvar.app.rules.CallOwner;
import com.cuvar.app.rules.DailySchedule;
import com.cuvar.app.rules.DayLimit;
import com.cuvar.app.rules.OpensLimit;
import com.cuvar.app.rules.QuickCover;
import com.cuvar.app.rules.UsageTracker;
import com.cuvar.app.ui.Safe;
import com.cuvar.app.ui.Ui;
import com.cuvar.app.web.BrowserAddressState;
import com.cuvar.app.web.BrowserMonitor;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.cuvar.app.rules.BlockKind.Block;

/**
 * The heart of the app. Watches which app is on screen and which site is open in the browser,
 * measures time and, when needed, shows the block screen over everything.
 */
public class GuardService extends AccessibilityService {

    public static volatile boolean running;
    private static final long TICK_MS = 5000L;
    /** Returning to the same app in less than this does not count as a new open. */
    private static final long OPEN_GRACE_MS = 15000L;

    // Block kinds: described in BlockKind.
    public static final int KIND_LOCK = BlockKind.LOCK;
    public static final int KIND_TIME = BlockKind.TIME;
    public static final int KIND_SITE = BlockKind.SITE;
    public static final int KIND_SITE_TIME = BlockKind.SITE_TIME;
    public static final int KIND_SCHEDULE = BlockKind.SCHEDULE;
    public static final int KIND_NIGHT = BlockKind.NIGHT;
    public static final int KIND_DAY = BlockKind.DAY;
    public static final int KIND_OPENS = BlockKind.OPENS;
    public static final int KIND_PAUSE = BlockKind.PAUSE;
    public static final int PAUSE_SECONDS = 6;
    public static final int KIND_BREAK = BlockKind.BREAK;
    public static final int KIND_CLONER = BlockKind.CLONER;
    public static final int KIND_INAPP = BlockKind.INAPP;
    public static final int KIND_ADDRESS = BlockKind.ADDRESS;
    public static final int KIND_FOCUS = BlockKind.FOCUS;
    public static final int KIND_BROWSER = BlockKind.BROWSER;
    public static final int KIND_UNSEEN_SITE = BlockKind.UNSEEN_SITE;
    /** System windows that appear over an app but do not mean the user has left it. */
    public static final Set<String> TRANSPARENT = new HashSet<>();

    static {
        TRANSPARENT.add("com.android.systemui");
        TRANSPARENT.add("android");
    }

    public final BrowserWindows windows = new BrowserWindows(this);
    public final AppKinds kinds = new AppKinds(this);
    public final UsageAccounting accounting = new UsageAccounting(this);
    private final GuardFacts facts = new GuardFacts(this);
    public final BlockScreen screen = new BlockScreen(this);
    public final Handler h = new Handler(Looper.getMainLooper());
    public Store store;
    public GuardOverlayWindow overlayWindow;
    public PowerManager power;
    public KeyguardManager keyguard;
    private boolean receiverOn;
    public String currentPkg;    // the app currently on screen
    private String currentHost;   // host currently open in the browser (for time-based modes)
    public DailySchedule.Rule overlayRule; // mode shown on the block screen
    public final UsageTracker usageTracker = new UsageTracker(3 * TICK_MS);
    public final Set<String> visibleHosts = new HashSet<>();
    private final java.util.Map<String, String> windowHosts = new java.util.HashMap<>(); // window package -> site visible in it
    private final Set<String> secondaryContentPackages = new HashSet<>();
    public BrowserMonitor browserMonitor;
    public PauseOverlayContent pauseOverlayContent;
    public BlockOverlayContent blockOverlayContent;
    private BrowserAddressState currentAddress;
    public boolean observationValid;
    private boolean checkPending;
    private boolean contentEvents = true; // whether content change events arrive too (only for browsers)
    private long lastEventCheck;
    private String coverPkg;         // app because of which the cover was put up before the block
    private long coverAt;
    private String seenPkg;          // what the last check saw in front (null = unknown)
    private boolean seenUsable;      // screen on and unlocked at the last check
    private long lastContentCheck; // last check after a content change (SystemClock.elapsedRealtime)
    // Shortest gap between checks while content keeps changing (scrolling): address read ~2.5x/s at most.
    private static final long CONTENT_CHECK_MS = 400L;
    private long ruledSeenAt;     // when a ruled app or a browser was last seen in front (System.currentTimeMillis)
    // This long after a ruled app, a window without rules is not trusted (Android lags in launch animation).
    private static final long RULED_LAG_MS = 3000L;
    private String pendingOpen;      // app just opened; counted once it is actually shown, without a block
    private String opensBlocked;     // app opened after its opens were used up; blocked until it is left
    public final Map<String, String> activityOf = new LinkedHashMap<String, String>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> entry) {
            return size() > 128;
        }
    }; // package -> last shown screen (activity)
    /** Until when „Pristup korišćenju“ may open despite protection (user tapped the button in Čuvar). */
    public static volatile long usageSetupUntil;
    /** User opened „Pristup obaveštenjima“ from Statistics: the screen is not closed for two minutes. */
    private ForegroundApp foreground;
    private AudioManager audio;
    public boolean currentCall;     // in front is the call screen of an app whose calls always get through
    public boolean usageOk;
    private long usageCheckedAt;
    private Set<String> watched;     // packages from which Accessibility sends events
    private boolean currentQuiet;    // in front is an app with no rule at all (maps, calculator...)
    private boolean currentInApp;    // in front is an in-app browser
    public String rawPkg;           // the real package on screen (before recognizing a clone)
    private String pausePkg;         // app just opened that waits for a pause before it is shown
    private String pauseDonePkg;     // app whose pause was just done („Nastavi”)
    private long pauseDoneAt;
    private String lastLeftPkg;      // app that was just left
    private long lastLeftAt;
    private boolean leftBlocked, leftPending, leftPause;
    private long protectToastAt;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            // The tick is scheduled in finally: one error must not stop measuring and limits forever.
            try {
                guarded("watched", GuardService.this::updateWatched);
                guarded("music", () -> {
                    if (screen.overlay == null && overlayWindow != null) overlayWindow.noteMusic(rawPkg);
                });
                // While navigation is in front without „Pristup korišćenju“, its window is not even read periodically;
                // switching to another app is reported by that app.
                guarded("tick", () -> {
                    if (usageOk || !(currentQuiet && screen.overlay == null && kinds.handsOff(rawPkg))) safeCheck();
                });
                guarded("heartbeat", () -> store.guardLog.guardBeat(false));
            } finally {
                h.postDelayed(this, TICK_MS);
            }
        }
    };

    /** With the screen on, Android is asked every 1.5 s for the front app (apps without rules send no events). */
    private final Runnable foregroundPoll = new Runnable() {
        @Override
        public void run() {
            try {
                if (usageOk && foreground != null && power != null && power.isInteractive()) {
                    foreground.refresh(() -> h.post(() -> {
                        String fg = foreground == null ? null : foreground.current();
                        if (fg != null && !fg.equals(rawPkg) && !TRANSPARENT.contains(fg)) safeCheck();
                    }));
                }
            } catch (Throwable error) {
                GuardDiagnostics.report("foregroundPoll", error);
            }
            h.postDelayed(this, 1500L);
        }
    };

    private final Runnable throttled = new Runnable() {
        @Override
        public void run() {
            checkPending = false;
            lastContentCheck = SystemClock.elapsedRealtime();
            safeCheck();
        }
    };

    public final Runnable recheckSoon = new Runnable() {
        @Override
        public void run() {
            safeCheck();
        }
    };

    private final Runnable recheckLater = new Runnable() {
        @Override
        public void run() {
            safeCheck();
        }
    };

    private final Runnable recheckLast = new Runnable() {
        @Override
        public void run() {
            safeCheck();
        }
    };


    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String a = intent == null ? null : intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                // Each step separately: even if measuring fails, the measured time is saved.
                guarded("screenOffAccount", () -> accounting.accountUntilNow(Collections.emptySet()));
                guarded("screenOffOverlay", screen::hideOverlay);
                if (store != null) {
                    guarded("screenOffFlush", store::flush);
                    guarded("screenOffBeat", () -> store.guardLog.guardBeat(true));
                }
                GuardDiagnostics.flush();
            } else {
                h.removeCallbacks(recheckSoon);
                h.postDelayed(recheckSoon, 300);
            }
        }
    };

    /**
     * An app was installed or updated: lists of browsers, apps with an icon and clones are refreshed at once.
     * Otherwise a new browser would work as an ordinary app for up to 5 minutes, without site rules.
     */
    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            try {
                if (browserMonitor != null) browserMonitor.resetApps();
                kinds.launcherApps = null;
                kinds.webApkHosts.clear();
                kinds.clones = null;
                android.net.Uri data = intent == null ? null : intent.getData();
                if (data != null) accounting.forgetTracked(data.getSchemeSpecificPart());
                if (store != null) updateWatched();
                h.removeCallbacks(recheckSoon);
                h.postDelayed(recheckSoon, 300);
            } catch (Throwable error) {
                GuardDiagnostics.report("packageAdded", error);
            }
        }
    };
    private boolean packageReceiverOn;

    /** Whether the user has turned Čuvar on in Accessibility. */
    public static boolean isEnabled(Context c) {
        if (running) {
            return true;
        }
        try {
            String s = Settings.Secure.getString(c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (s == null) {
                return false;
            }
            ComponentName me = new ComponentName(c, GuardService.class);
            String all = s.toLowerCase(Locale.ROOT);
            return all.contains(me.flattenToString().toLowerCase(Locale.ROOT))
                    || all.contains(me.flattenToShortString().toLowerCase(Locale.ROOT));
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        // Startup must not crash: a crash here repeats on every attempt and Android disables Accessibility.
        // Without Store the service stays alive and blocks nothing, and the error shows in diagnostics.
        guarded("script", () -> Ui.loadScript(this));
        try {
            store = Store.get(this);
            Store s = store;
            GuardDiagnostics.useClock(s::now);
        } catch (Throwable error) {
            GuardDiagnostics.report("store", error);
        }
        guarded("unlockSince", () -> store.unlock.unlockSince()); // unlocks are counted from the first run of this version
        try {
            connectParts();
        } catch (Throwable error) {
            GuardDiagnostics.report("connect", error);
        }
        connectSystem();
    }

    /** Parts of the service that draw and read the screen. */
    private void connectParts() {
        browserMonitor = new BrowserMonitor(this);
        overlayWindow = new GuardOverlayWindow(this);
        pauseOverlayContent = new PauseOverlayContent(this, h, store, new PauseOverlayContent.Actions() {
            @Override public boolean isVisible(View view) { return screen.overlay == view; }
            @Override public String appLabel(String packageName) { return GuardService.this.appLabel(packageName); }
            @Override public void close() {
                pausePkg = null;
                performGlobalAction(GLOBAL_ACTION_HOME);
                h.removeCallbacks(recheckSoon);
                h.postDelayed(recheckSoon, 600L);
            }
            @Override public void continueToApp() {
                pauseDonePkg = pausePkg != null ? pausePkg : currentPkg;
                pauseDoneAt = SystemClock.elapsedRealtime();
                pausePkg = null;
                // The pause is done: remove it at once. The check below may return early (the window is not being
                // read right now), and then the screen would stay until the next tick and the button "does nothing".
                if (screen.overlayKind == KIND_PAUSE) screen.hideOverlay();
                safeCheck();
            }
        });
        blockOverlayContent = new BlockOverlayContent(this);
        power = (PowerManager) getSystemService(Context.POWER_SERVICE);
        keyguard = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        watchCallMode();
    }

    private Object modeListener; // AudioManager.OnModeChangedListener (API 31+)

    /** When a call ends, the call owner is cleared at once, even if no app was asked about. */
    private void watchCallMode() {
        if (audio == null || modeListener != null || Build.VERSION.SDK_INT < 31) return;
        guarded("callModeWatch", () -> {
            AudioManager.OnModeChangedListener l = mode -> guarded("callModeChanged", () -> {
                if (mode != AudioManager.MODE_IN_COMMUNICATION) callOwner.reset();
            });
            audio.addOnModeChangedListener(getMainExecutor(), l);
            modeListener = l;
        });
    }

    private void unwatchCallMode() {
        Object l = modeListener;
        modeListener = null;
        if (l == null || audio == null || Build.VERSION.SDK_INT < 31) return;
        guarded("callModeUnwatch", () -> audio.removeOnModeChangedListener((AudioManager.OnModeChangedListener) l));
    }

    /** Events, receivers and the tick; the tick is scheduled even if a step before it fails. */
    private void connectSystem() {
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info != null) {
                info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                        | AccessibilityEvent.TYPE_WINDOWS_CHANGED;
                contentEvents = false;
                info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                        | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
                info.notificationTimeout = 0; // the event arrives at once, without waiting: the block appears before the app
                setServiceInfo(info);
            }
        } catch (Throwable error) {
            GuardDiagnostics.report("serviceInfo", error);
        }

        try {
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_SCREEN_OFF);
            f.addAction(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_USER_PRESENT);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(screenReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(screenReceiver, f);
            }
            receiverOn = true;
        } catch (Throwable error) {
            GuardDiagnostics.report("screenReceiver", error);
        }
        try {
            IntentFilter pf = new IntentFilter();
            pf.addAction(Intent.ACTION_PACKAGE_ADDED);
            pf.addAction(Intent.ACTION_PACKAGE_REPLACED);
            pf.addDataScheme("package");
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(packageReceiver, pf, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(packageReceiver, pf);
            }
            packageReceiverOn = true;
        } catch (Throwable error) {
            GuardDiagnostics.report("packageReceiver", error);
        }

        running = true;
        LoadMeter.GUARD.start(SystemClock.elapsedRealtime());
        guarded("guardStarted", () -> store.guardLog.guardStarted());
        guarded("foreground", () -> {
            if (foreground != null) foreground.close();
            foreground = new ForegroundApp(this);
            if (usageOk) foreground.refresh(() -> h.post(this::safeCheck));
        });
        guarded("watched", this::updateWatched);
        h.removeCallbacks(tick);
        h.postDelayed(tick, TICK_MS);
        h.removeCallbacks(foregroundPoll);
        h.postDelayed(foregroundPoll, 1500L);
        safeCheck();
    }

    /**
     * With „Pristup korišćenju“ granted, Accessibility sends events only from ruled apps, browsers, the
     * home screen and (while protection is on) settings. Maps, calls and everything else then send Čuvar
     * nothing; Čuvar learns from Android that they are in front. Without it, all apps are watched, as before.
     */
    private void updateWatched() {
        long now = SystemClock.elapsedRealtime();
        if (now - usageCheckedAt > 30000L || usageCheckedAt == 0) {
            usageOk = ForegroundApp.granted(this);
            usageCheckedAt = now;
        }
        Set<String> want = new HashSet<>();
        if (!usageOk || store.focus.focusActive()) {
            // Without usage records (or in focus) all apps with an icon and system screens are watched, not navigation.
            want.addAll(kinds.launcherApps());
            want.add("android");
            want.add("com.android.systemui");
            Collections.addAll(want, AppKinds.SETTINGS_APPS);
        }
        want.add(getPackageName());
        want.addAll(kinds.exempt()); // home screen (and recent apps in it), phone, messages
        want.addAll(BrowserMonitor.BROWSER_PACKAGES);
        want.addAll(browserMonitor.webApps());
        want.addAll(store.guardedApps());
        if (store.hasSiteRules() || store.focus.focusHasSites()) Collections.addAll(want, AppKinds.IN_APP_APPS);
        if (store.protectSelf()) Collections.addAll(want, AppKinds.SETTINGS_APPS);
        for (String p : AppKinds.HANDS_OFF) if (kinds.handsOff(p)) want.remove(p);
        if (want.equals(watched)) return;
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info == null) return;
            info.packageNames = want.toArray(new String[0]);
            setServiceInfo(info);
            watched = want;
        } catch (Throwable error) {
            GuardDiagnostics.report("watched", error);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) {
            return;
        }
        try {
            onEvent(event);
        } catch (Throwable error) {
            GuardDiagnostics.report("event", error);
        }
    }

    private void onEvent(AccessibilityEvent event) {
        LoadMeter.GUARD.event();
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence p = event.getPackageName(), cls = event.getClassName();
            if (p != null && store != null && !kinds.quiet(p.toString())) ruledSeenAt = System.currentTimeMillis();
            if (p != null && cls != null) {
                String c = cls.toString();
                // Only the app screen is remembered, not system dialogs and parts of the screen.
                if (c.contains(".") && !c.startsWith("android.") && !c.startsWith("androidx.")) activityOf.put(p.toString(), c);
            }
            if (p != null && !p.toString().equals(rawPkg) && !TRANSPARENT.contains(p.toString()) && store != null) {
                // New app in front: cover at once if it will be blocked, and a check without waiting.
                guarded("cover", () -> coverIfBlocked(p.toString()));
                lastEventCheck = 0L;
            }
        }
        if ((type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED)
                && currentQuiet && screen.overlay == null && !windowsRearranged(event)) {
            // An app without rules is in front. Maps and similar apps send such events in bursts (moving the map,
            // bottom panels), so nothing is read while events come from one app; an app switch is checked at once.
            CharSequence p = event.getPackageName();
            if (kinds.handsOff(rawPkg) && (p == null || p.toString().equals(rawPkg))) return; // navigation in front: nothing is checked
            if (p == null || p.toString().equals(rawPkg)) {
                h.removeCallbacks(recheckLater);
                h.postDelayed(recheckLater, 1200);
                return;
            }
        }
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            // A new window opened: check at once, then twice more because the system is sometimes late.
            // When events arrive in bursts, check at once at most once per 300 ms, to not load the phone.
            long nowEl = SystemClock.elapsedRealtime();
            if (nowEl - lastEventCheck >= 300) {
                lastEventCheck = nowEl;
                safeCheck();
            }
            h.removeCallbacks(recheckSoon);
            h.postDelayed(recheckSoon, 350);
            h.removeCallbacks(recheckLater);
            h.postDelayed(recheckLater, 1200);
            // In split screen Android reports both windows only after 1–2 s: one more check then.
            h.removeCallbacks(recheckLast);
            h.postDelayed(recheckLast, 2500);
        } else if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            // Content changes very often; we care only in a browser (address change).
            CharSequence p = event.getPackageName();
            if (p != null && (wantsContent(p.toString()) || secondaryContentPackages.contains(p.toString())
                    || (currentInApp && p.toString().equals(currentPkg))) && !checkPending) {
                // The first change after idling (a new address) is checked at once, so a blocked site is not seen;
                // changes arriving in bursts wait for one shared check.
                long nowEl = SystemClock.elapsedRealtime();
                long wait = CONTENT_CHECK_MS - (nowEl - lastContentCheck);
                if (wait <= 0) {
                    lastContentCheck = nowEl;
                    safeCheck();
                } else {
                    checkPending = true;
                    h.postDelayed(throttled, wait);
                }
            }
        }
    }

    /**
     * Cover before the block: Android reports a new app before its window can be read, so without this
     * the app would be visible until the check arrives. Only the app's own rule is looked at (no site,
     * call or window); the check after it puts up the real block screen or removes the cover (see QuickCover).
     */
    private void coverIfBlocked(String raw) {
        if (screen.overlay != null || overlayWindow == null || TRANSPARENT.contains(raw) || kinds.quiet(raw)) return;
        String p = kinds.cloneOf(raw);
        if (p.equals(getPackageName()) || p.equals(currentPkg) || kinds.exempt().contains(p) || store.callsPass(p)) return;
        if (power == null || keyguard == null || !power.isInteractive() || keyguard.isKeyguardLocked()) return;
        long nowEl = SystemClock.elapsedRealtime();
        boolean back = p.equals(lastLeftPkg) && nowEl - lastLeftAt < OPEN_GRACE_MS;
        int max = store.appOpens(p);
        boolean opens = max > 0 && OpensLimit.blocked(max, store.usageLog.opensToday(ItemKey.app(p)), back, leftBlocked);
        String appKey = ItemKey.app(p);
        boolean blocked = BlockKind.pick(BlockRules.front(facts, new BlockRules.Front(p, null, false, false, opens, false)),
                this::unlockedNow) != null;
        if (!blocked) {
            boolean justPaused = p.equals(pauseDonePkg) && nowEl - pauseDoneAt < OPEN_GRACE_MS;
            boolean pause = back ? leftPause : store.appGuarded(p) && !justPaused;
            blocked = pause && !unlockedNow(appKey);
        }
        if (!blocked) return;
        overlayWindow.cover();
        if (!overlayWindow.covered()) return;
        coverPkg = p;
        coverAt = nowEl;
        // Android often reports the window as active only some ten milliseconds later: one more quick check.
        h.removeCallbacks(recheckCover);
        h.postDelayed(recheckCover, 120L);
    }

    private final Runnable recheckCover = this::safeCheck;

    /** After a check: block screen is up (cover goes once it is drawn), or decide if the cover is still needed. */
    private void settleCover() {
        if (overlayWindow == null || !overlayWindow.covered()) return;
        if (screen.overlay != null) {
            overlayWindow.uncoverAfterDraw(screen.overlay);
        } else {
            long held = SystemClock.elapsedRealtime() - coverAt;
            if (!QuickCover.lift(seenUsable, seenPkg, coverPkg, held)) return;
            overlayWindow.uncover();
            // Note for diagnostics (Xiaomi): codes only, no package names.
            String seen = seenPkg == null ? "none" : seenPkg.equals(coverPkg) ? "same" : "other";
            GuardDiagnostics.note("cover", "lifted", "seen=" + seen + " w=" + windows.appWindowCount()
                    + " a=" + windows.activeWindowType() + " u=" + (usageOk ? 1 : 0) + " t=" + (held < QuickCover.LAG_MS ? "fast" : held < QuickCover.MAX_MS ? "mid" : "max"));
        }
    }

    /**
     * A window was added, removed or resized (split screen, floating window): checked at once, even when
     * an app without rules is in front, because a blocked app may have appeared in the other window.
     */
    private static boolean windowsRearranged(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOWS_CHANGED || Build.VERSION.SDK_INT < 28) return false;
        int changes = e.getWindowChanges();
        return (changes & (AccessibilityEvent.WINDOWS_CHANGE_ADDED | AccessibilityEvent.WINDOWS_CHANGE_REMOVED
                | AccessibilityEvent.WINDOWS_CHANGE_BOUNDS)) != 0;
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        if (store != null) {
            store.guardLog.guardStopped();
        }
        shutdown();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    private void shutdown() {
        running = false;
        h.removeCallbacksAndMessages(null);
        unwatchCallMode();
        if (foreground != null) {
            guarded("foregroundClose", foreground::close);
            foreground = null;
        }
        // Even if measuring or removing the window fails, receivers are unregistered and data is saved.
        guarded("stopAccount", () -> accounting.accountUntilNow(Collections.emptySet()));
        guarded("stopOverlay", screen::hideOverlay);
        if (overlayWindow != null) guarded("stopCover", overlayWindow::uncover);
        if (receiverOn) {
            try {
                unregisterReceiver(screenReceiver);
            } catch (Throwable ignored) {
                // the receiver is already unregistered
            }
            receiverOn = false;
        }
        if (packageReceiverOn) {
            try {
                unregisterReceiver(packageReceiver);
            } catch (Throwable ignored) {
                // the receiver is already unregistered
            }
            packageReceiverOn = false;
        }
        if (store != null) {
            guarded("stopFlush", store::flush);
        }
        GuardDiagnostics.flush();
    }

    /**
     * Entry from Android (event, receiver, scheduled job): errors are reported and the service keeps running.
     * An uncaught error kills the whole process, and after a few crashes Android disables Accessibility.
     */
    private static void guarded(String where, Runnable work) {
        Safe.run(where, work);
    }

    public void safeCheck() {
        // Settle the OLD app/site before check() changes the observed context or shows a block.
        guarded("accountBefore", () -> accounting.accountUntilNow(null));
        // Music is logged before the front app changes, so it is known which app it started from.
        guarded("musicBefore", () -> {
            if (screen.overlay == null && overlayWindow != null) overlayWindow.noteMusic(rawPkg);
        });
        long started = System.nanoTime();
        try {
            check();
        } catch (Throwable error) {
            observationValid = false;
            GuardDiagnostics.report("check", error);
        } finally {
            LoadMeter.GUARD.check(System.nanoTime() - started);
            guarded("settleCover", this::settleCover);
            try {
                accounting.accountUntilNow(accounting.usageKeys());
            } catch (Throwable error) {
                GuardDiagnostics.report("usageContext", error);
                guarded("usageReset", () -> accounting.accountUntilNow(Collections.emptySet()));
            }
        }
    }

    private final CallOwner callOwner = new CallOwner();

    /**
     * Whether a call is in front in an app whose calls always get through: the call screen (incoming,
     * outgoing, ongoing) or an internet call in progress (a Telegram call has no separate screen), but
     * only for the calling app.
     */
    private boolean callPasses(String pkg, String raw) {
        if (!store.callsPass(pkg)) return false;
        String cls = activityOf.get(raw);
        boolean callScreen = cls != null && SystemScreens.callScreen(cls);
        boolean inCall = false;
        try {
            inCall = audio != null && audio.getMode() == AudioManager.MODE_IN_COMMUNICATION;
        } catch (Throwable ignored) {
            // without the audio state there is no internet call: only the call screen counts
        }
        return callOwner.passes(pkg, callScreen, inCall);
    }

    /** The main decision: what is on screen and whether it should be blocked. */
    private void check() {
        observationValid = false;
        seenPkg = null;
        seenUsable = false;
        if (store == null || power == null || keyguard == null) {
            return;
        }
        if (callOwner.active()) {
            try {
                if (audio == null || audio.getMode() != AudioManager.MODE_IN_COMMUNICATION) callOwner.reset();
            } catch (Throwable ignored) {
                callOwner.reset(); // without the audio state it is unknown whether the call is ongoing
            }
        }
        if (!power.isInteractive()) {
            screen.hideOverlay();
            return;
        }
        if (keyguard.isKeyguardLocked()) {
            screen.hideOverlay();
            return;
        }

        // An app without rules (Maps, calculator...) is not touched at all: Android tells which one is in front
        // („Pristup korišćenju“), so its window is not read. Windows are read only when a ruled app, a browser
        // or protected settings are in front, or when it is unknown what is in front.
        AccessibilityNodeInfo root = null;
        String pkg = null;
        // While the cover is up, a ruled app is just opening: the window must be read.
        boolean covering = overlayWindow != null && overlayWindow.covered();
        boolean fromForeground = false; // package from Android, window not read
        if (usageOk && foreground != null && screen.overlay == null && !covering) {
            String fg = foreground.current();
            // Android is sometimes late with the record: if a ruled app reported after it, the window is read.
            if (fg != null && !TRANSPARENT.contains(fg) && kinds.quiet(fg)
                    && (kinds.handsOff(fg) || (foreground.since() > ruledSeenAt && windows.appWindowCount() < 2))) {
                pkg = fg;
                fromForeground = true;
            }
        }
        if (pkg == null) {
            // First only the top of the screen is taken, without other content: enough for apps without rules.
            root = Build.VERSION.SDK_INT >= 33 ? getRootInActiveWindow(0) : getRootInActiveWindow();
            pkg = root == null || root.getPackageName() == null ? null : root.getPackageName().toString();
            if (pkg != null && !pkg.equals(getPackageName()) && !TRANSPARENT.contains(pkg)) {
                long nowMs = System.currentTimeMillis();
                // A window without rules right after a ruled app may be stale (home screen in an animation).
                if (!kinds.quiet(pkg)) ruledSeenAt = nowMs;
                else if (nowMs - ruledSeenAt >= RULED_LAG_MS || nowMs < ruledSeenAt) ruledSeenAt = 0L;
            }
        }
        if (pkg == null && usageOk && foreground != null && screen.overlay == null && !covering) {
            // The window cannot be read: which app did Android launch last.
            String fg = foreground.current();
            if (fg != null && kinds.quiet(fg)) {
                pkg = fg;
                fromForeground = true;
            }
        }
        // The front window already read is not checked again among the others; the focused window still is
        // (MIUI: home screen is active, a ruled app is focused). Our screen in front, or a package from
        // Android without reading the window: as before, so the window of Maps etc. is never read.
        int frontId = fromForeground ? BrowserWindows.FOCUSED : root == null ? -1
                : root.getPackageName() != null && getPackageName().equals(root.getPackageName().toString())
                ? BrowserWindows.FOCUSED : root.getWindowId();
        seenUsable = true;
        if (pkg != null && !TRANSPARENT.contains(pkg)) seenPkg = kinds.cloneOf(pkg);
        if (pkg == null || TRANSPARENT.contains(pkg)) {
            blockOtherWindows(frontId);
            return;
        }
        boolean quiet = screen.overlay == null && kinds.quiet(pkg) && (kinds.handsOff(pkg) || windows.appWindowCount() < 2);
        if (!quiet && root == null) {
            blockOtherWindows(frontId);
            return;
        }
        // The whole top of the screen (with part of the content) is needed only for an in-app browser, where the
        // address is searched across the screen. In browsers it is read directly from the address field,
        // without reading the page.
        if (!quiet && Build.VERSION.SDK_INT >= 33 && kinds.inAppBrowser(pkg)) {
            AccessibilityNodeInfo full = getRootInActiveWindow();
            if (full != null && full.getPackageName() != null && pkg.equals(full.getPackageName().toString())) root = full;
        }
        currentQuiet = quiet;
        observationValid = true;
        windowHosts.clear();
        visibleHosts.clear();
        secondaryContentPackages.clear();
        String raw = pkg;
        if (screen.overlay != null && pkg.equals(getPackageName())) {
            if (currentPkg == null) return;
            pkg = currentPkg; // recheck the rules while our screen is over the app too
            raw = rawPkg != null ? rawPkg : currentPkg;
        } else {
            pkg = kinds.cloneOf(pkg); // an app clone (e.g. Instagram 2) falls under the rules of the original
        }
        // Another browser with the same rules (Chrome → Brave): its pop-up does not inherit the previous address.
        if (!raw.equals(rawPkg)) currentAddress = null;
        rawPkg = raw;

        if (!pkg.equals(currentPkg)) {
            long nowEl = SystemClock.elapsedRealtime();
            // A short exit (sharing, file picker, permission) and return is not a new open.
            boolean back = pkg.equals(lastLeftPkg) && nowEl - lastLeftAt < OPEN_GRACE_MS;
            // The saved state belongs to the app we are returning to. Before we record
            // the state of the app we are leaving, take its snapshot;
            // otherwise A -> B -> A would restore the state of app B.
            boolean returnBlocked = leftBlocked;
            boolean returnPending = leftPending;
            boolean returnPause = leftPause;
            if (currentPkg != null) {
                lastLeftPkg = currentPkg;
                lastLeftAt = nowEl;
                // State of the app being left: returning resumes exactly from there (block, pause, uncounted open).
                leftBlocked = currentPkg.equals(opensBlocked);
                leftPending = currentPkg.equals(pendingOpen);
                leftPause = currentPkg.equals(pausePkg);
            }
            currentPkg = pkg;
            if (browserMonitor != null) browserMonitor.reopened(raw);
            setContentEvents(wantsContent(pkg));
            currentHost = null;
            currentAddress = null;
            int max = store.appOpens(pkg);
            opensBlocked = max > 0 && OpensLimit.blocked(max, store.usageLog.opensToday(ItemKey.app(pkg)), back, returnBlocked)
                    ? pkg : null;
            if (back) {
                // The opens limit may have been raised in Čuvar in the meantime: the released open is a new one and counts.
                boolean released = returnBlocked && opensBlocked == null && max > 0;
                pendingOpen = returnPending || released ? pkg : null;
                pausePkg = returnPause ? pkg : null;
            } else {
                pendingOpen = opensBlocked == null && max > 0 ? pkg : null;
                // After „Nastavi” a brief wrong window reading does not bring the pause back again.
                boolean justPaused = pkg.equals(pauseDonePkg) && nowEl - pauseDoneAt < OPEN_GRACE_MS;
                pausePkg = store.appGuarded(pkg) && !kinds.exempt().contains(pkg) && !justPaused ? pkg : null;
            }
        }

        currentCall = false;
        if (quiet) {
            // App without rules: only logged as in front (for measuring), no reading of the screen or other windows.
            currentInApp = false;
            currentHost = null;
            currentAddress = null;
            setContentEvents(false);
            if (!blockOtherWindows(frontId)) screen.hideOverlay();
            return;
        }

        if (store.protectSelf() && kinds.guardsSelf(root, pkg)) {
            // A screen on which Čuvar could be disabled, stopped or deleted: close it.
            screen.hideOverlay();
            performGlobalAction(GLOBAL_ACTION_BACK);
            performGlobalAction(GLOBAL_ACTION_HOME);
            long nowEl = SystemClock.elapsedRealtime();
            if (nowEl - protectToastAt > 5000L) {
                protectToastAt = nowEl;
                Ui.toast(this, "Čuvar je zaštićen od isključivanja. Zaštita se gasi u Čuvaru.");
            }
            return;
        }

        if (callPasses(pkg, raw)) {
            // Voice or video call (WhatsApp, Viber...): passes through night, limits, modes and pause,
            // does not count as an open and does not use up the limit. The messages window stays under the rules.
            currentCall = true;
            currentInApp = false;
            currentHost = null;
            currentAddress = null;
            pendingOpen = null;
            setContentEvents(false);
            if (!blockOtherWindows(frontId)) screen.hideOverlay();
            return;
        }

        String urlBarId = BrowserMonitor.addressViewId(raw);
        boolean inApp = urlBarId == null && kinds.inAppBrowser(raw);
        String apkHost = urlBarId == null && !inApp ? kinds.webApkHost(raw) : null;
        if (inApp != currentInApp) {
            currentInApp = inApp;
            currentHost = null;
            currentAddress = null;
            setContentEvents(inApp || wantsContent(pkg));
        }
        AccessibilityNodeInfo addressRoot = null;
        if (urlBarId != null && !root.getPackageName().toString().equals(getPackageName())) {
            // A bubble, menu or tip over a page is a separate window with no address bar: read from the main window.
            addressRoot = windows.browserAddressRoot(root, raw, urlBarId);
            currentAddress = browserMonitor.readAddress(addressRoot, urlBarId, activityOf.get(raw), currentAddress);
            currentHost = currentAddress.host();
        } else if (inApp && !root.getPackageName().toString().equals(getPackageName())) {
            String host = browserMonitor.inAppHost(root);
            currentHost = host;
        } else if (apkHost != null) {
            currentHost = apkHost.isEmpty() ? null : apkHost;
        }
        boolean browsing = urlBarId != null || inApp || apkHost != null;
        if (browsing && currentHost != null) visibleHosts.add(currentHost);

        // All rules in force now, from the strictest (see BlockRules).
        // Unlocking one item does not open the others (an unlocked browser does not open a blocked site).
        String appKey = ItemKey.app(pkg);
        int dayLimit = store.dayLimits.dayLimit();
        if (dayLimit > 0) {
            long used = store.dayLimits.guardedToday();
            if (DayLimit.warn(dayLimit, used) && store.dayLimits.firstDayLimitWarning()) {
                long left = dayLimit * 60000L - used;
                Ui.toast(this, "Čuvar: do dnevnog limita ostalo je " + Ui.fmt(left) + ".");
            }
            if (DayLimit.reached(dayLimit, used)) store.dayLimits.markDayLimitHit();
        }
        boolean unresolved = currentAddress != null && currentAddress.unresolved(SystemClock.elapsedRealtime());
        List<Block> blocks = BlockRules.front(facts, new BlockRules.Front(pkg, currentHost, browsing,
                inApp || apkHost != null, pkg.equals(opensBlocked), unresolved));

        // Every window on screen is checked even when another block wins, to measure time of all visible sites.
        windowHosts.put(raw, currentHost);
        blocks.addAll(BlockRules.windows(facts, otherWindows(raw, urlBarId, addressRoot, frontId), this::unlockedNow));
        setContentEvents(wantsContent(pkg) || inApp || !secondaryContentPackages.isEmpty());

        // Unlocking with the daily code lasts 5 minutes, then there is no unlocking for an hour (see Store),
        // except one emergency unlock per day. A mode and a used-up limit are never unlocked.
        Block show = BlockKind.pick(blocks, this::unlockedNow);
        if (show == null && pkg.equals(pausePkg)) {
            if (unlockedNow(appKey)) {
                pausePkg = null; // just unlocked with the code: without another pause
            } else {
                show = new Block(appKey, KIND_PAUSE, null, false);
            }
        }
        long coolLeft = show == null || hard(show.kind) || show.kind == KIND_PAUSE ? 0 : store.unlock.cooldownLeft(show.key);

        // After „Zatvori“ the same site is still open: back once more, without a new screen and attempt.
        if (show != null && show.kind != KIND_PAUSE && screen.exitBlocked(show.key, show.kind)) return;
        if (show != null && show.kind != KIND_PAUSE && (screen.overlay == null || !show.key.equals(screen.overlayKey) || screen.overlayKind == KIND_PAUSE)) {
            store.usageLog.countOpen("try:" + show.key); // a new attempt to open something blocked
        }
        if (show == null && pkg.equals(pendingOpen)) {
            store.usageLog.countOpen(ItemKey.app(pkg)); // an open is counted only when the app is actually seen
            pendingOpen = null;
        }

        if (show != null) {
            screen.showOverlay(show.key, show.kind, show.rule, coolLeft > 0, show.code, blockBounds(show.key));
            if (screen.cooldownLabel != null && coolLeft > 0) {
                screen.cooldownLabel.setText(BlockScreen.cooldownText(coolLeft));
            }
        } else {
            // The „sajt je blokiran“ message stays until closed, even once the browser is back on an allowed page.
            if (screen.holdsNotice(pkg)) return;
            screen.hideOverlay();
            screen.overlayFailures = 0;
            screen.overlayRetryAt = 0L;
        }
    }

    /** Other windows on screen (split screen, floating window): the app and site visible in them. */
    private List<BlockRules.Window> otherWindows(String raw, String urlBarId, AccessibilityNodeInfo addressRoot,
                                                 int frontId) {
        List<BlockRules.Window> others = new ArrayList<>();
        for (BrowserWindows.AppWindow other : windows.otherAppWindows(frontId)) {
            if (BrowserWindows.isSameBrowserWindow(other, raw, urlBarId, addressRoot)) continue;
            // Call screen and navigation (Maps) pass as in front: not blocked even when in another window.
            if (callPasses(other.pkg, other.rawPkg) || kinds.handsOff(other.rawPkg)) continue;
            String id = BrowserMonitor.addressViewId(other.rawPkg);
            boolean embedded = id == null && kinds.inAppBrowser(other.rawPkg);
            if (id != null || embedded) secondaryContentPackages.add(other.rawPkg);
            String host = null;
            boolean addressUnknown = false;
            if (id != null) {
                BrowserAddressState address = browserMonitor.readAddress(other.root, id, activityOf.get(other.rawPkg), null);
                host = address.host();
                addressUnknown = address.unresolved(SystemClock.elapsedRealtime());
            } else if (embedded) {
                host = browserMonitor.inAppHost(other.root);
            }
            if (host != null) visibleHosts.add(host);
            windowHosts.put(other.rawPkg, host);
            others.add(new BlockRules.Window(other.pkg, host, addressUnknown, embedded && host == null));
        }
        return others;
    }

    /**
     * The front window is not read (unknown, system, app without rules, call), but in split screen the
     * other half is still checked: otherwise a blocked app could be used there without a block.
     * Returns true when a block is shown. frontId: the window already read (see otherAppWindows).
     */
    private boolean blockOtherWindows(int frontId) {
        // Usual case (the only app window is already read): without reading content.
        if (!windows.hasOtherAppWindow(frontId)) return false;
        visibleHosts.clear();
        secondaryContentPackages.clear();
        windowHosts.clear();
        Block show = BlockKind.pick(BlockRules.windows(facts, otherWindows(null, null, null, frontId), this::unlockedNow), this::unlockedNow);
        if (show == null) return false;
        long coolLeft = hard(show.kind) ? 0 : store.unlock.cooldownLeft(show.key);
        screen.showOverlay(show.key, show.kind, show.rule, coolLeft > 0, show.code, blockBounds(show.key));
        return true;
    }

    /** With several apps on screen, window of a blocked app or blocked-site browser; else null (full screen). */
    public android.graphics.Rect blockBounds(String key) {
        if (ItemKey.isApp(key)) {
            String app = ItemKey.name(key);
            return windows.boundsOf(p -> app.equals(p) || app.equals(kinds.cloneOf(p)));
        }
        if (ItemKey.isSite(key)) {
            String domain = ItemKey.name(key);
            return windows.boundsOf(p -> {
                String host = windowHosts.get(p);
                return host != null && (host.equals(domain) || host.endsWith("." + domain));
            });
        }
        return null;
    }

    /**
     * Screen content changes are needed only for the browser address. While another app is in front,
     * Čuvar does not receive them, so apps (e.g. constantly redrawing maps) need not send them.
     */
    private void setContentEvents(boolean on) {
        if (on == contentEvents) return;
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info == null) return;
            if (on) {
                info.eventTypes |= AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
            } else {
                info.eventTypes &= ~AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED;
            }
            // While content changes are watched (browser), events are batched briefly so there are not too many.
            info.notificationTimeout = on ? 50 : 0;
            setServiceInfo(info);
            contentEvents = on;
        } catch (Throwable error) {
            GuardDiagnostics.report("contentEvents", error);
        }
    }

    public static boolean hard(int kind) {
        return BlockKind.hard(kind);
    }

    private boolean wantsContent(String p) {
        return (BrowserMonitor.isBrowser(p) && (store == null || store.hasSiteRules() || store.focus.focusHasSites()))
                || (AppKinds.settingsLike(p) && store != null && store.protectSelf());
    }

    /** The item was just unlocked with the code or an emergency unlock. */
    private boolean unlockedNow(String key) {
        return store.unlock.unlockLeft(key) > 0 || store.unlock.emergencyLeft(key) > 0;
    }

    public String appLabel(String pkg) {
        return AppLabels.of(getPackageManager(), pkg);
    }

    // ---------- Block screen ----------

}
