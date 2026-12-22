package com.cuvar.app.data;

import com.cuvar.app.rules.ItemKey;
import com.cuvar.app.rules.UsageCalendar;
import com.cuvar.app.ui.Ui;

import android.os.SystemClock;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/** Measured time, number of opens and notifications per day. */
public final class UsageLog {
    private final Store store;

    UsageLog(Store store) {
        this.store = store;
    }

    JSONObject usage;  // day -> {key: ms}
    JSONObject opens;  // day -> {"app:package" or "try:key": how many times}

    void prune() {
        List<String> days = Store.keysOf(usage);
        Collections.sort(days);
        while (days.size() > 14) {
            usage.remove(days.remove(0));
            store.dirty = true;
        }
    }

    /**
     * Site history is not kept: all "web:" records are deleted (every site used to be measured), as is time
     * of ruled sites from earlier days. Today's time of ruled sites stays because the limit uses it.
     */
    void dropSiteHistory() {
        String today = store.day();
        boolean changed = false;
        for (String dk : Store.keysOf(usage)) {
            JSONObject d = usage.optJSONObject(dk);
            if (d == null) continue;
            for (String k : Store.keysOf(d)) {
                if (k.startsWith("web:") || (ItemKey.isSite(k) && !dk.equals(today))) {
                    d.remove(k);
                    changed = true;
                }
            }
        }
        if (changed) store.sp.edit().putString("usage", usage.toString()).apply();
    }

    /** Interval in trusted time: the part before midnight belongs to the previous day. */
    public void addUsageBetween(String key, long from, long to) {
        synchronized (store) {
            if (from >= to) return;
            for (Map.Entry<String, Long> part : UsageCalendar.split(from, to, store.clock.zone()).entrySet()) {
                JSONObject d = usage.optJSONObject(part.getKey());
                try {
                    if (d == null) {
                        d = new JSONObject();
                        usage.put(part.getKey(), d);
                    }
                    d.put(key, d.optLong(key, 0L) + part.getValue());
                } catch (JSONException ignored) {
                    // put with a valid key and value does not throw; the data stays as it was
                }
            }
            prune();
            store.dirty = true;
            if (SystemClock.elapsedRealtime() - store.lastSave > 20000L) {
                store.flush();
            }
        }
    }

    public long usedToday(String key) {
        synchronized (store) {
            JSONObject d = usage.optJSONObject(store.day());
            return d == null ? 0L : d.optLong(key, 0L);
        }
    }

    public Map<String, Long> todayMap() {
        synchronized (store) {
            Map<String, Long> out = new HashMap<>();
            JSONObject d = usage.optJSONObject(store.day());
            if (d != null) {
                for (String k : Store.keysOf(d)) {
                    if (!k.equals(DayLimits.GUARDED_KEY)) out.put(k, d.optLong(k, 0L));
                }
            }
            return out;
        }
    }

    /** Keys of the last n calendar days up to today (oldest first), including days with no use. */
    public List<String> lastDays(int n) {
        synchronized (store) {
            Calendar c = store.clock.calendarNow();
            c.add(Calendar.DAY_OF_MONTH, -(n - 1));
            List<String> out = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                out.add(UsageCalendar.dayKey(c));
                c.add(Calendar.DAY_OF_MONTH, 1);
            }
            return out;
        }
    }

    /** Whether there is any record for the day (there is none before Čuvar was installed). */
    public boolean hasDay(String dayKey) {
        synchronized (store) {
            return usage.has(dayKey);
        }
    }

    public Map<String, Long> dayMap(String dayKey) {
        synchronized (store) {
            Map<String, Long> out = new HashMap<>();
            JSONObject d = usage.optJSONObject(dayKey);
            if (d != null) {
                for (String k : Store.keysOf(d)) {
                    if (!k.equals(DayLimits.GUARDED_KEY)) out.put(k, d.optLong(k, 0L));
                }
            }
            return out;
        }
    }

    /** A day as "pet 3.10." for display in statistics. */
    public static String dayLabel(String dayKey) {
        try {
            Date d = new SimpleDateFormat("yyyyMMdd", Locale.US).parse(dayKey);
            return new SimpleDateFormat("EEE d.M.", Ui.locale()).format(d);
        } catch (Exception e) {
            return dayKey;
        }
    }

    /** How many times today it was opened ("app:package") or attempted ("try:key"). */
    public int opensToday(String key) {
        synchronized (store) {
            JSONObject d = opens.optJSONObject(store.day());
            return d == null ? 0 : d.optInt(key, 0);
        }
    }

    /** Counts one open or attempt; returns the new count for today. */
    public int countOpen(String key) {
        synchronized (store) {
            String k = store.day();
            JSONObject d = opens.optJSONObject(k);
            try {
                if (d == null) {
                    d = new JSONObject();
                    opens.put(k, d);
                    List<String> days = Store.keysOf(opens);
                    Collections.sort(days);
                    while (days.size() > 14) opens.remove(days.remove(0));
                }
                d.put(key, d.optInt(key, 0) + 1);
            } catch (JSONException ignored) {
                // put with a valid key and value does not throw; the data stays as it was
            }
            store.sp.edit().putString("opens", opens.toString()).apply();
            return d.optInt(key, 0);
        }
    }
}
