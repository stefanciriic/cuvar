package com.cuvar.app.rules;

/**
 * Only the calling app gets through the block during a call: the first to open a call screen (or the first
 * after the call starts) becomes the call owner. No Android classes (tests/CallOwnerTest).
 */
public final class CallOwner {
    private String owner;

    /** The call has ended: the owner is cleared. */
    public void reset() {
        owner = null;
    }

    /** Whether there is a call owner. */
    public boolean active() {
        return owner != null;
    }

    /** callScreen: a call screen is in front; inCall: a call is in progress (communication mode). */
    public boolean passes(String pkg, boolean callScreen, boolean inCall) {
        if (callScreen) {
            owner = pkg;
            return true;
        }
        if (inCall) {
            if (owner == null) owner = pkg;
            return pkg.equals(owner);
        }
        owner = null;
        return false;
    }
}
