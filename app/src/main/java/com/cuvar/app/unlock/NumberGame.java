package com.cuvar.app.unlock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * The „Brojevi redom“ mini game before unlocking: numbers 1..SIZE scattered over a grid,
 * tapped in order before time runs out. A mistake or timeout = new game.
 * No Android classes (tests/NumberGameTest).
 */
public final class NumberGame {
    public static final int SIDE = 5;
    public static final int SIZE = SIDE * SIDE;
    public static final long TIME_MS = 35_000L;

    public enum Tap { OK, WRONG, DONE, LATE, IGNORED }

    /** The number in each grid cell, row by row. */
    public final int side;
    public final int size;
    public final int[] cells;
    private final long started;
    private final long timeMs;
    private int next = 1;
    private boolean over;

    public NumberGame(Random r, long nowMs) {
        this(r, nowMs, SIDE, TIME_MS);
    }

    public NumberGame(Random r, long nowMs, int side, long timeMs) {
        this.side = side;
        this.size = side * side;
        this.timeMs = timeMs;
        cells = new int[size];
        List<Integer> n = new ArrayList<>();
        for (int i = 1; i <= size; i++) n.add(i);
        Collections.shuffle(n, r);
        for (int i = 0; i < size; i++) cells[i] = n.get(i);
        started = nowMs;
    }

    /** The next number to tap. */
    public int next() {
        return next;
    }

    public boolean over() {
        return over;
    }

    public long leftMs(long nowMs) {
        return Math.max(0L, timeMs - (nowMs - started));
    }

    /** Tap on a number; after the game ends taps don't count. */
    public Tap tap(int number, long nowMs) {
        if (over) return Tap.IGNORED;
        if (leftMs(nowMs) == 0) {
            over = true;
            return Tap.LATE;
        }
        if (number < next) return Tap.IGNORED; // already tapped
        if (number != next) {
            over = true;
            return Tap.WRONG;
        }
        next++;
        if (next > size) {
            over = true;
            return Tap.DONE;
        }
        return Tap.OK;
    }
}
