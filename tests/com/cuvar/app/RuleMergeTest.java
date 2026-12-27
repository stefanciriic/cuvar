package com.cuvar.app;

import com.cuvar.app.rules.RuleMerge;

/** Merging the rules of one item: the stricter one applies. */
public final class RuleMergeTest {
    private static int checks;

    public static void main(String[] args) {
        check(RuleMerge.stricterLimit(0, 0) == 0, "Oba bez limita");
        check(RuleMerge.stricterLimit(0, 30) == 30, "Samo drugi ima limit");
        check(RuleMerge.stricterLimit(30, 0) == 30, "Samo prvi ima limit");
        check(RuleMerge.stricterLimit(30, 60) == 30, "Prvi je manji");
        check(RuleMerge.stricterLimit(60, 30) == 30, "Drugi je manji");
        check(RuleMerge.stricterLimit(-5, 10) == 10, "Negativno je isto što i bez limita");
        check(RuleMerge.stricterLimit(10, -5) == 10, "Negativno je isto što i bez limita");
        check(RuleMerge.stricterLimit(-5, -5) == 0, "Negativno oba: bez limita");

        check(!RuleMerge.anyAppRule(false, 0, 0, 0), "Prazno pravilo se ne čuva");
        check(RuleMerge.anyAppRule(true, 0, 0, 0), "Zaključavanje");
        check(RuleMerge.anyAppRule(false, 0, 3, 0), "Broj otvaranja");
        check(RuleMerge.anyAppRule(false, 0, 0, 20), "Najduže u komadu");
        System.out.println("RuleMergeTest: " + checks + " checks passed.");
    }

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
}
