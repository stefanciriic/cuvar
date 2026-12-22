package com.cuvar.app.data;

import com.cuvar.app.ui.Ui;

import android.os.SystemClock;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Record of when Čuvar was not running (service off, phone restart). */
public final class GuardLog {
    private final Store store;

    GuardLog(Store store) {
        this.store = store;
    }

    long beatSaved;

    /** The service is running; saved at most once a minute, or at once when force. */
    public void guardBeat(boolean force) {
        synchronized (store) {
            long el = SystemClock.elapsedRealtime();
            if (!force && el - beatSaved < 60000L) return;
            saveBeat(false);
        }
    }

    /** The service was stopped (turned off in Accessibility or halted). */
    public void guardStopped() {
        synchronized (store) {
            saveBeat(true);
        }
    }

    void saveBeat(boolean stopped) {
        long el = SystemClock.elapsedRealtime();
        try {
            JSONObject o = new JSONObject();
            o.put("t", store.now());
            o.put("el", el);
            o.put("boot", store.boot);
            o.put("stopped", stopped);
            store.sp.edit().putString("beat", o.toString()).apply();
        } catch (JSONException ignored) {
            // put with a valid key and value does not throw; the data stays as it was
        }
        beatSaved = el;
    }

    /**
     * When the service starts: if since the last sign of life there was time in which Čuvar was not running,
     * it is recorded. Safe Mode shows in the phone having been booted more than once in the meantime.
     */
    public void guardStarted() {
        synchronized (store) {
            JSONObject b = Store.parse(store.sp.getString("beat", "{}"));
            long el = SystemClock.elapsedRealtime();
            long t = store.now();
            if (b.has("t")) {
                int lastBoot = b.optInt("boot", -1);
                long lastT = b.optLong("t");
                if (store.boot != -1 && lastBoot == store.boot) {
                    long gap = el - b.optLong("el", el);
                    if (gap > 2 * 60000L) {
                        logGap(lastT, t, b.optBoolean("stopped") ? "isključen u Pristupačnosti" : "zaustavljen (verovatno zbog baterije)");
                    }
                } else {
                    long bootAt = t - el;
                    if (store.boot != -1 && lastBoot != -1 && store.boot - lastBoot > 1) {
                        logGap(lastT, bootAt, "telefon je paljen bez Čuvara, na primer u Safe Mode-u");
                    }
                    if (el > 3 * 60000L) {
                        logGap(bootAt, t, "posle paljenja telefona nije radio " + Ui.fmt(el));
                    }
                }
            }
            saveBeat(false);
        }
    }

    void logGap(long from, long to, String what) {
        JSONArray a;
        try {
            a = new JSONArray(store.sp.getString("gaps", "[]"));
        } catch (JSONException e) {
            a = new JSONArray();
        }
        try {
            a.put(new JSONObject().put("from", from).put("to", to).put("what", what));
        } catch (JSONException ignored) {
            // put with a valid key and value does not throw; the data stays as it was
        }
        while (a.length() > 20) a.remove(0);
        store.sp.edit().putString("gaps", a.toString()).apply();
    }

    /** Records from last n days, newest first, e.g. "pet 9.10. 14:05–14:40: isključen u Pristupačnosti". */
    public List<String> guardGaps(int days) {
        synchronized (store) {
            List<String> out = new ArrayList<>();
            JSONArray a;
            try {
                a = new JSONArray(store.sp.getString("gaps", "[]"));
            } catch (JSONException e) {
                return out;
            }
            long since = store.now() - days * 86400000L;
            SimpleDateFormat f = new SimpleDateFormat("EEE d.M. HH:mm", Ui.locale());
            SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.US);
            f.setTimeZone(store.clock.zone());
            hm.setTimeZone(store.clock.zone());
            for (int i = a.length() - 1; i >= 0; i--) {
                JSONObject o = a.optJSONObject(i);
                if (o == null || o.optLong("to") < since) continue;
                out.add(f.format(new Date(o.optLong("from"))) + "–" + hm.format(new Date(o.optLong("to")))
                        + ": " + o.optString("what"));
            }
            return out;
        }
    }
}
