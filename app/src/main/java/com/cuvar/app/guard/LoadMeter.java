package com.cuvar.app.guard;

/**
 * How much the Čuvar service works: number of screen checks and time they take, since service start.
 * Shown in Podešavanja → Opterećenje telefona. Remembers nothing about apps or sites.
 */
public final class LoadMeter {
    public static final LoadMeter GUARD = new LoadMeter();

    private long startedMs;
    private long checks;
    private long events;
    private long totalNs;
    private long maxNs;

    /** The service was (re)started: counting starts from zero. nowMs is time since phone boot. */
    public synchronized void start(long nowMs) {
        startedMs = nowMs;
        checks = 0;
        events = 0;
        totalNs = 0;
        maxNs = 0;
    }

    public synchronized void event() {
        events++;
    }

    /** One screen check took ns nanoseconds. */
    public synchronized void check(long ns) {
        if (ns < 0) ns = 0;
        checks++;
        totalNs += ns;
        if (ns > maxNs) maxNs = ns;
    }

    public synchronized Snapshot snapshot(long nowMs) {
        return new Snapshot(Math.max(0L, nowMs - startedMs), checks, events, totalNs, maxNs);
    }

    /** State at one moment, with computed averages. */
    public static final class Snapshot {
        public final long upMs, checks, events, totalNs, maxNs;

        public Snapshot(long upMs, long checks, long events, long totalNs, long maxNs) {
            this.upMs = upMs;
            this.checks = checks;
            this.events = events;
            this.totalNs = totalNs;
            this.maxNs = maxNs;
        }

        public double perMinute() {
            return upMs <= 0 ? 0 : checks * 60000.0 / upMs;
        }

        public double avgMs() {
            return checks == 0 ? 0 : totalNs / 1e6 / checks;
        }

        public double maxMs() {
            return maxNs / 1e6;
        }
    }

    /** Share of time in percent, e.g. process CPU time against the time the process has been running. */
    public static double percent(long partMs, long wholeMs) {
        return wholeMs <= 0 ? 0 : partMs * 100.0 / wholeMs;
    }
}
