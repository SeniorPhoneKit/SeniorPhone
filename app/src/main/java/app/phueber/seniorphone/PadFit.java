package app.phueber.seniorphone;

/**
 * How high the number pad's keys are, so that all twelve fit without
 * scrolling: Display size "large" on an ordinary phone leaves too little for
 * full-size keys. Pure, any unit (the pad passes px), unit tested.
 */
final class PadFit {
    static final int ROWS = 4;

    private PadFit() {}

    /**
     * viewport: the height for the number and the keys; number: what the typed
     * number needs at least; gap: around each key, top and bottom together.
     * Never above max, and never below min: then the pad scrolls.
     */
    static int key(int viewport, int number, int gap, int min, int max) {
        int fits = (viewport - number) / ROWS - gap;
        return Math.max(min, Math.min(max, fits));
    }

    /** What is left above the keys for the number. */
    static int number(int viewport, int key, int gap, int min) {
        return Math.max(min, viewport - ROWS * (key + gap));
    }
}
