package com.cuvar.app.rules;

/** One app's rule: lock, daily limit, number of opens and longest session (0 = none). */
public final class AppRule {
    public static final AppRule NONE = new AppRule(false, 0, 0, 0);

    public final boolean lock;
    public final int limit;
    public final int opens;
    public final int session;

    public AppRule(boolean lock, int limit, int opens, int session) {
        this.lock = lock;
        this.limit = Math.max(0, limit);
        this.opens = Math.max(0, opens);
        this.session = Math.max(0, session);
    }

    /** Whether the rule restricts anything at all (otherwise it isn't saved). */
    public boolean any() {
        return RuleMerge.anyAppRule(lock, limit, opens, session);
    }
}
