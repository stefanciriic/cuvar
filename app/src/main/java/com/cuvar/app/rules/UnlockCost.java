package com.cuvar.app.rules;

/**
 * The cost of unlocking grows with the number of unlocks that day: the game is harder, quizzes require
 * more correct in a row, and after MAX unlocks there are none until tomorrow. No Android classes
 * (tests/UnlockCostTest).
 */
public final class UnlockCost {
    /** How many code unlocks there are in one day. */
    public static final int MAX = 3;

    public final int side;
    public final long timeMs;
    public final int answers;

    private UnlockCost(int side, long timeMs, int answers) {
        this.side = side;
        this.timeMs = timeMs;
        this.answers = answers;
    }

    /** The cost of the next unlock when there have been done today; null when there are no more. */
    public static UnlockCost next(int done) {
        if (done < 0) done = 0;
        if (done >= MAX) return null;
        if (done == 0) return new UnlockCost(5, 35_000L, 1);
        if (done == 1) return new UnlockCost(6, 50_000L, 2);
        return new UnlockCost(6, 42_000L, 3);
    }

    /** Emergency unlock has its own restriction, so even after MAX it gets the hardest game. */
    public static UnlockCost emergency(int done) {
        UnlockCost c = next(done);
        return c != null ? c : next(MAX - 1);
    }
}
