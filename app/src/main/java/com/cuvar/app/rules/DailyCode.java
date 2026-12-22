package com.cuvar.app.rules;

import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The 4-digit daily code. Computed from a secret key (random, only on this phone) and the day,
 * without internet. A new code starts every day at 17:00 and is valid until 17:00 the next day.
 */
public final class DailyCode {
    public static final int CHANGE_HOUR = 17;
    /** From this hour the code is no longer valid and the night block begins. */
    public static final int LOCK_HOUR = 22;
    /** The night block lasts until this hour in the morning. */
    public static final int NIGHT_END_HOUR = 6;

    private DailyCode() {
    }

    /** The code's day ("yyyyMMdd"): before 17:00 yesterday's still applies. */
    public static String dayKey(long millis, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone, Locale.US);
        c.setTimeInMillis(millis);
        if (c.get(Calendar.HOUR_OF_DAY) < CHANGE_HOUR) c.add(Calendar.DAY_OF_MONTH, -1);
        return UsageCalendar.dayKey(c);
    }

    public static String code(byte[] key, String dayKey) {
        return code(key, dayKey, 0);
    }

    /** The code for the n-th use that day; n == 0 gives the same code as before single-use codes. */
    public static String code(byte[] key, String dayKey, int n) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] h = mac.doFinal(("cuvar-dan:" + dayKey + (n > 0 ? ":" + n : "")).getBytes(StandardCharsets.UTF_8));
            int o = h[h.length - 1] & 0x0f;
            int v = ((h[o] & 0x7f) << 24) | ((h[o + 1] & 0xff) << 16) | ((h[o + 2] & 0xff) << 8) | (h[o + 3] & 0xff);
            return String.format(Locale.US, "%04d", v % 10000);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** The smallest m > n whose code differs from the code for n (a new one never looks like the just used). */
    public static int nextUse(byte[] key, String dayKey, int n) {
        String used = code(key, dayKey, n);
        int m = n + 1;
        while (code(key, dayKey, m).equals(used)) m++;
        return m;
    }
}
