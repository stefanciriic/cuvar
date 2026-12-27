package com.cuvar.app.data;

import com.cuvar.app.rules.SessionLimit;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/** Use in one stretch and the mandatory pause after it. */
public final class Sessions {
    private final Store store;

    Sessions(Store store) {
        this.store = store;
    }

    JSONObject sessions; // package -> {u: ms in the stretch, l: last time seen, b: pause until}

    /** How long the mandatory pause lasts after the longest allowed use in one stretch. */
    public static final long SESSION_BREAK_MS = SessionLimit.BREAK_MS;

    /**
     * Adds stretch time for the app with that rule. Leaving for less than the pause doesn't break the stretch,
     * else the limit could be bypassed by briefly going to the home screen. Returns time left until the pause
     * (0 when the pause is just starting), or -1 if the app doesn't have this rule.
     */
    public long addSession(String pkg, long ms) {
        synchronized (store) {
            int cap = store.appSession(pkg);
            if (cap <= 0) return -1;
            long now = store.now();
            JSONObject o = sessions.optJSONObject(pkg);
            try {
                if (o == null) {
                    o = new JSONObject();
                    sessions.put(pkg, o);
                }
                long oldBreak = o.optLong("b", 0);
                if (oldBreak > now) return 0;
                SessionLimit.State st = new SessionLimit.State(o.optLong("u", 0), o.optLong("l", 0), oldBreak);
                long left = SessionLimit.add(st, cap * 60000L, now, ms);
                o.put("u", st.used);
                o.put("l", st.lastSeen);
                if (st.breakUntil != oldBreak) {
                    o.put("b", st.breakUntil);
                    store.sp.edit().putString("sessions", sessions.toString()).apply();
                    return 0;
                }
                store.dirty = true;
                return left;
            } catch (JSONException e) {
                return -1;
            }
        }
    }

    /** How much of the mandatory pause after use in one stretch is left (0 if none or the rule was removed). */
    public long sessionBreakLeft(String pkg) {
        synchronized (store) {
            JSONObject o = sessions.optJSONObject(pkg);
            if (o == null || store.appSession(pkg) <= 0) return 0;
            return SessionLimit.breakLeft(o.optLong("b", 0), store.now());
        }
    }

    /** Doesn't keep sessions for apps that no longer have a rule. */
    void pruneSessions() {
        long now = store.now();
        for (String pkg : Store.keysOf(sessions)) {
            JSONObject o = sessions.optJSONObject(pkg);
            if (o == null) {
                sessions.remove(pkg);
                continue;
            }
            boolean hasRule = store.appSession(pkg) > 0;
            if (SessionLimit.stale(hasRule, o.optLong("b", 0L), o.optLong("l", 0L), now)) sessions.remove(pkg);
        }
    }

    /** Apps currently on a mandatory pause. */
    public List<String> appsOnBreak() {
        synchronized (store) {
            List<String> out = new ArrayList<>();
            for (String pkg : Store.keysOf(sessions)) if (sessionBreakLeft(pkg) > 0) out.add(pkg);
            return out;
        }
    }
}
