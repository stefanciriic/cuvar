package com.cuvar.app;

import com.cuvar.app.rules.OpensLimit;

public class OpensLimitTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        check(!OpensLimit.blocked(0, 9, false, false), "no rule");
        check(!OpensLimit.blocked(5, 4, false, false), "opens left");
        check(OpensLimit.blocked(5, 5, false, false), "opens used up");
        check(!OpensLimit.blocked(5, 5, true, false), "short return continues the last allowed open");
        check(OpensLimit.blocked(5, 5, true, true), "short return keeps the block");
        check(!OpensLimit.blocked(10, 5, true, true), "raised limit releases at once");
        check(!OpensLimit.blocked(0, 5, true, true), "removed rule releases at once");
        System.out.println("OpensLimitTest OK");
    }
}
