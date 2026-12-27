package com.cuvar.app;

import com.cuvar.app.rules.AppRule;

/** An app rule: whether it restricts anything, and negative values. */
public final class AppRuleTest {
    private static int checks;

    public static void main(String[] args) {
        AppRule none = AppRule.NONE;
        check(!none.any(), "Prazno pravilo ništa ne ograničava");
        check(new AppRule(true, 0, 0, 0).any() && new AppRule(false, 0, 3, 0).any() && new AppRule(false, 0, 0, 20).any(),
                "Svaki deo je pravilo");
        AppRule neg = new AppRule(false, -5, -1, -9);
        check(neg.limit == 0 && neg.opens == 0 && neg.session == 0 && !neg.any(), "Negativno je bez limita");
        System.out.println("AppRuleTest: " + checks + " checks passed.");
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }
}
