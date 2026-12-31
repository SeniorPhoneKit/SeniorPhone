package app.phueber.seniorphone;

import java.util.Locale;

/**
 * Which touches count as a tap, against fingers that brush the screen by
 * accident: the helper's setting, and the decision for one finger. Pure (no
 * android.* imports), unit tested; {@link TouchGuard} feeds it the fingers of a
 * window. The same class in every Senior app; the setting is made once, in
 * SeniorLauncher.
 */
final class Touch {
    static final int MAX_HOLD_MS = 1000;
    static final int STEP_MS = 25;

    /** The helper's setting. */
    static final class Setting {
        /** Android's own taps. The default. */
        static final Setting NORMAL = new Setting(false, 0);

        private final boolean ignoreSliding;
        /** The shortest press that taps; 0: every tap counts. */
        final int holdMs;
        /** The phone vibrates shortly for every press that counts. */
        final boolean vibrate;

        Setting(boolean ignoreSliding, int holdMs) {
            this(ignoreSliding, holdMs, false);
        }

        Setting(boolean ignoreSliding, int holdMs, boolean vibrate) {
            this.ignoreSliding = ignoreSliding;
            this.holdMs = Math.max(0, Math.min(MAX_HOLD_MS, holdMs));
            this.vibrate = vibrate;
        }

        /** A slide never taps while a press has a shortest time: a slow slide would pass as a long press. */
        boolean ignoresSliding() {
            return ignoreSliding || holdMs > 0;
        }

        /** What the helper chose, which counts again once the shortest press is back at 0. */
        boolean slidingChoice() {
            return ignoreSliding;
        }

        Setting withSliding(boolean ignore) {
            return new Setting(ignore, holdMs, vibrate);
        }

        Setting withHold(int ms) {
            return new Setting(ignoreSliding, ms, vibrate);
        }

        Setting withVibrate(boolean on) {
            return new Setting(ignoreSliding, holdMs, on);
        }

        /** The next longer or shorter step; a value between two steps goes to the nearest one that way. */
        Setting step(boolean longer) {
            int steps = longer ? holdMs / STEP_MS + 1 : (holdMs + STEP_MS - 1) / STEP_MS - 1;
            return withHold(steps * STEP_MS);
        }

        @Override public boolean equals(Object o) {
            return o instanceof Setting && ((Setting) o).ignoreSliding == ignoreSliding
                    && ((Setting) o).holdMs == holdMs && ((Setting) o).vibrate == vibrate;
        }

        @Override public int hashCode() {
            return holdMs * 4 + (ignoreSliding ? 1 : 0) + (vibrate ? 2 : 0);
        }
    }

    /** What applies to the thing touched. */
    enum Rule {
        /** The helper's setting in full. */
        FULL,
        /** It has a long press of its own: the shortest press is at most {@link #LONG_PRESS_CAP_MS}. */
        LONG_PRESS,
        /** Sliding is ignored, but every length counts: keys typed in a row. */
        SLIDE_ONLY,
        /** Always Android's own tap. */
        ALWAYS
    }

    /** Half of Android's long-press time (400 ms), so a tap still fits before it. */
    static final int LONG_PRESS_CAP_MS = 200;

    /**
     * How far a finger may wander and still tap. Three times Android's usual
     * touch slop (8dp), so a trembling finger counts, while one sliding across
     * a big tile, which Android would count, is past it.
     */
    static final int WANDER_DP = 24;

    private final float startX, startY, wanderPx;
    private boolean slid;

    Touch(float x, float y, float wanderPx) {
        startX = x;
        startY = y;
        this.wanderPx = wanderPx;
    }

    void move(float x, float y) {
        float dx = x - startX, dy = y - startY;
        if (dx * dx + dy * dy > wanderPx * wanderPx) slid = true; // for good, also if it comes back
    }

    boolean slid() {
        return slid;
    }

    /**
     * The finger lifts after this long: true if it must not tap. The time is
     * the touch's own (its event times), never a clock's: at 100 to 150 ms a
     * busy phone would get a clock wrong.
     */
    boolean drops(Setting s, Rule rule, long restedMs) {
        if (rule == Rule.ALWAYS) return false;
        if (slid && s.ignoresSliding()) return true;
        if (rule == Rule.SLIDE_ONLY) return false;
        return restedMs < (rule == Rule.LONG_PRESS ? Math.min(s.holdMs, LONG_PRESS_CAP_MS) : s.holdMs);
    }

    /** An automation app's milliseconds, "125" or "125 ms", from 0 to 1000; else null. */
    static Integer holdExtra(String raw) {
        if (raw == null) return null;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.endsWith("ms")) s = s.substring(0, s.length() - 2).trim();
        try {
            int ms = Integer.parseInt(s);
            return ms >= 0 && ms <= MAX_HOLD_MS ? ms : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** An automation app's on / off, for sliding and vibrating (also yes, true, 1, an, ja and the opposites), else null. */
    static Boolean onOffExtra(String raw) {
        if (raw == null) return null;
        switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "on": case "yes": case "true": case "1": case "an": case "ja": return Boolean.TRUE;
            case "off": case "no": case "false": case "0": case "aus": case "nein": return Boolean.FALSE;
            default: return null;
        }
    }
}
