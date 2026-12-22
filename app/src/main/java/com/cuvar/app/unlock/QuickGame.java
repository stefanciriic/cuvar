package com.cuvar.app.unlock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Short games before unlocking: several quick tasks that must be solved in order before time
 * runs out. A mistake or timeout = a new round. Difficulty (level 0..2) grows with the number of
 * unlocks in the day. No Android classes (tests/QuickGameTest).
 */
public final class QuickGame {
    /** Middle arrow, letter color (Stroop), the odd symbol, remembered cells and cell order. */
    public enum Kind { ARROW, COLOR, ODD, MEMORY, SEQUENCE }

    /** Arrows for the „Strelice“ game: the first two on easier levels, all four on the hardest. */
    public static final String[] ARROWS = {"←", "→", "↑", "↓"};

    /** Colors for the „Boje“ game: clearly visible on a dark background. */
    public static final int[] COLORS = {0xFFEF5350, 0xFF66BB6A, 0xFF42A5F5, 0xFFFFEE58, 0xFFBA68C8, 0xFFFFA726};
    public static final String[] COLOR_NAMES = {"CRVENA", "ZELENA", "PLAVA", "ŽUTA", "LJUBIČASTA", "NARANDŽASTA"};

    /** Symbol pairs for „Uljeza“: only digits and symbols, so Cyrillic doesn't change them. */
    private static final String[][] ODD_PAIRS = {
            {"6", "9"}, {"8", "3"}, {"5", "6"}, {"8", "9"}, {"0", "8"}, {"69", "96"}, {"12", "21"}, {"88", "89"}, {"161", "191"}};

    private static final int[] ROUNDS = {6, 7, 8};
    private static final long[] TIME_MS = {18_000L, 18_000L, 20_000L};
    /** Memory and Sequence: fewer tasks because each must be looked at first. */
    private static final int[] SHOW_ROUNDS = {3, 3, 4};
    private static final long[] SHOW_TIME_MS = {25_000L, 30_000L, 35_000L};

    /** One task: what is written, the offered answers and which one is correct. */
    public static final class Round {
        /** ARROW: row of arrows, the middle one is correct; COLOR: color name; ODD: null. */
        public final String prompt;
        /** COLOR: the color the word is written in. */
        public final int ink;
        /** ARROW: offered directions; ODD: the symbol in each grid cell; COLOR: null. */
        public final String[] options;
        /** COLOR: offered colors. */
        public final int[] colors;
        public final int answer;
        /** ODD, MEMORY, SEQUENCE: number of cells in a grid row. */
        public final int side;
        /** MEMORY: cells to find (in any order); SEQUENCE: cells in order. Otherwise null. */
        public final int[] targets;
        public final boolean ordered;

        Round(String prompt, int ink, String[] options, int[] colors, int answer, int side) {
            this(prompt, ink, options, colors, answer, side, null, false);
        }

        Round(String prompt, int ink, String[] options, int[] colors, int answer, int side, int[] targets, boolean ordered) {
            this.prompt = prompt;
            this.ink = ink;
            this.options = options;
            this.colors = colors;
            this.answer = answer;
            this.side = side;
            this.targets = targets;
            this.ordered = ordered;
        }

        public int count() {
            return options != null ? options.length : colors.length;
        }
    }

    public final Kind kind;
    public final int level;
    public final int rounds;
    public final long timeMs;
    private final Random random;
    private final long started;
    private int done;
    private boolean over;
    private Round round;
    /** How many cells of this task are already tapped (MEMORY, SEQUENCE). */
    private int step;
    private boolean[] hit;

    public QuickGame(Kind kind, int level, Random random, long nowMs) {
        this.kind = kind;
        this.level = level = Math.max(0, Math.min(2, level));
        this.rounds = rounds(kind, level);
        this.timeMs = timeMs(kind, level);
        this.random = random;
        this.started = nowMs;
        round = make(kind, level, random);
    }

    /** How many tasks a round has for the given game and level. */
    public static int rounds(Kind kind, int level) {
        level = Math.max(0, Math.min(2, level));
        return shows(kind) ? SHOW_ROUNDS[level] : ROUNDS[level];
    }

    public static long timeMs(Kind kind, int level) {
        level = Math.max(0, Math.min(2, level));
        return shows(kind) ? SHOW_TIME_MS[level] : TIME_MS[level];
    }

    /** A game that first shows the cells, then hides them. */
    public static boolean shows(Kind kind) {
        return kind == Kind.MEMORY || kind == Kind.SEQUENCE;
    }

    /** Whether this task's cell is already tapped (MEMORY, SEQUENCE). */
    public boolean hit(int option) {
        return hit != null && option >= 0 && option < hit.length && hit[option];
    }

    public Round round() {
        return round;
    }

    /** How many tasks are solved. */
    public int done() {
        return done;
    }

    public boolean over() {
        return over;
    }

    public long leftMs(long nowMs) {
        return Math.max(0L, timeMs - (nowMs - started));
    }

    /** Tap on an offered answer (index); a correct one moves to the next task. */
    public NumberGame.Tap tap(int option, long nowMs) {
        if (over) return NumberGame.Tap.IGNORED;
        if (leftMs(nowMs) == 0) {
            over = true;
            return NumberGame.Tap.LATE;
        }
        if (round.targets != null) {
            if (hit == null) hit = new boolean[round.count()];
            if (option < 0 || option >= hit.length) return NumberGame.Tap.IGNORED;
            if (hit[option]) return NumberGame.Tap.IGNORED;
            boolean ok = round.ordered ? round.targets[step] == option : contains(round.targets, option);
            if (!ok) {
                over = true;
                return NumberGame.Tap.WRONG;
            }
            hit[option] = true;
            step++;
            if (step < round.targets.length) return NumberGame.Tap.OK;
        } else if (option != round.answer) {
            over = true;
            return NumberGame.Tap.WRONG;
        }
        step = 0;
        hit = null;
        done++;
        if (done >= rounds) {
            over = true;
            return NumberGame.Tap.DONE;
        }
        round = make(kind, level, random);
        return NumberGame.Tap.OK;
    }

    static Round make(Kind kind, int level, Random r) {
        if (kind == Kind.ARROW) return arrow(level, r);
        if (kind == Kind.COLOR) return color(level, r);
        if (kind == Kind.MEMORY) return cells(level == 2 ? 5 : 4, memoryTiles(level), false, r);
        if (kind == Kind.SEQUENCE) return cells(level == 2 ? 4 : 3, sequenceTiles(level), true, r);
        return odd(level, r);
    }

    /** Sequence: how many cells light up in turn (3x3 grid, 4x4 on the hardest). */
    public static int sequenceTiles(int level) {
        return 5 + Math.max(0, Math.min(2, level));
    }

    /** Memory: how many cells light up (4x4 grid, 5x5 on the hardest). */
    public static int memoryTiles(int level) {
        return 6 + Math.max(0, Math.min(2, level));
    }

    private static boolean contains(int[] a, int v) {
        for (int x : a) if (x == v) return true;
        return false;
    }

    /** Empty grid with n different cells to remember (in order or not). */
    private static Round cells(int side, int n, boolean ordered, Random r) {
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < side * side; i++) all.add(i);
        Collections.shuffle(all, r);
        int[] targets = new int[n];
        for (int i = 0; i < n; i++) targets[i] = all.get(i);
        String[] blank = new String[side * side];
        java.util.Arrays.fill(blank, "");
        return new Round(null, 0, blank, null, targets[0], side, targets, ordered);
    }

    private static Round arrow(int level, Random r) {
        int dirs = level == 0 ? 2 : 4;
        int len = 7;
        int mid = r.nextInt(dirs);
        // The surrounding arrows mostly differ from the middle one, to confuse.
        int around = r.nextInt(4) == 0 ? mid : (mid + 1 + r.nextInt(dirs - 1)) % dirs;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < len; i++) {
            int d = i == len / 2 ? mid : level > 0 && r.nextInt(3) == 0 ? r.nextInt(dirs) : around;
            if (i > 0) b.append(' ');
            b.append(ARROWS[d]);
        }
        String[] options = new String[dirs];
        System.arraycopy(ARROWS, 0, options, 0, dirs);
        return new Round(b.toString(), 0, options, null, mid, 0);
    }

    private static Round color(int level, Random r) {
        int n = level == 0 ? 4 : 6;
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < COLORS.length; i++) idx.add(i);
        Collections.shuffle(idx, r);
        List<Integer> shown = new ArrayList<>(idx.subList(0, n));
        int ink = shown.get(0);
        // The word is always a different color: you tap the letter color, not what it says.
        int word = shown.get(1 + r.nextInt(n - 1));
        Collections.shuffle(shown, r);
        int[] colors = new int[n];
        for (int i = 0; i < n; i++) colors[i] = COLORS[shown.get(i)];
        return new Round(COLOR_NAMES[word], COLORS[ink], null, colors, shown.indexOf(ink), 0);
    }

    private static Round odd(int level, Random r) {
        int side = level == 2 ? 6 : 5;
        String[] pair = ODD_PAIRS[r.nextInt(ODD_PAIRS.length)];
        boolean flip = r.nextBoolean();
        String base = flip ? pair[1] : pair[0], other = flip ? pair[0] : pair[1];
        String[] cells = new String[side * side];
        int answer = r.nextInt(cells.length);
        for (int i = 0; i < cells.length; i++) cells[i] = i == answer ? other : base;
        return new Round(null, 0, cells, null, answer, side);
    }
}
