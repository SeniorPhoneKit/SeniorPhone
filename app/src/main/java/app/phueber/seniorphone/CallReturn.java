package app.phueber.seniorphone;

/**
 * Whether the call screen comes back after it was left during a call. Pure,
 * so it is unit tested; CallService asks every second while a call is live
 * and the screen is not showing.
 *
 * Pressing Home during a call hides Hang up, and with the home screen locked
 * (and perhaps the pull-down blocked) a senior finds no way back to it. The
 * helper, who unlocked the home screen, may leave the call screen as on any
 * phone.
 */
final class CallReturn {
    enum Do {
        /** Nothing to come back to, or it is there already: stop asking. */
        STOP,
        /** Not now, but perhaps in a moment: ask again. */
        WAIT,
        /** Open the call screen. */
        OPEN
    }

    private CallReturn() {}

    /**
     * live: a call is on. showing: the call screen is (it stays "showing"
     * under a dialog). screenOn: the phone is in use, not off at the ear.
     * keyguard: Android's own lock screen is up; it shows the call's
     * notification with Hang up, and the emergency dialer opens from it, which
     * nothing may cover.
     */
    static Do next(boolean live, boolean showing, boolean screenOn, boolean keyguard,
                   java.util.function.BooleanSupplier launcherLocked) {
        if (!live || showing) return Do.STOP;
        if (!screenOn || keyguard) return Do.WAIT;
        // Asked last and only when it matters: it is a question to another app.
        return launcherLocked.getAsBoolean() ? Do.OPEN : Do.WAIT;
    }
}
