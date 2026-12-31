package app.phueber.seniorphone;

import android.content.Context;
import android.graphics.Rect;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.accessibility.AccessibilityManager;
import android.widget.AbsListView;

import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Keeps accidental touches of one window (an activity or a dialog) from
 * tapping, by the rules of {@link Touch}. The same class in every Senior app.
 *
 * The touch goes to the views as always, so scrolling, flings, swipes, long
 * presses and text fields work as they do without it. Android taps by posting
 * the click when the finger lifts; if the touch must not tap, that click is
 * taken back before it runs (cancelPendingInputEvents). This also reaches the
 * buttons inside hosted widgets, since their views are part of the window.
 * Lists tap their rows in their own way, so there the lift is turned into a
 * cancel instead, unless the finger scrolled.
 *
 * If the helper wants it, the phone vibrates shortly when a finger lifts and
 * its press counts. Android itself says so: it leaves the view pressed for a
 * moment only if it is about to click. Scrolling, sliding off, dropped touches
 * and empty places stay still.
 *
 * Clicks that are no touches (switches, keyboards) never pass here, and while
 * a screen reader explores by touch the guard is off: its double tap may
 * arrive as a very short touch.
 */
final class TouchGuard {
    private static final class Finger {
        final Touch touch;
        final float startX, startY;
        final long downAt;
        Touch.Rule rule = Touch.Rule.FULL;
        boolean inList;

        Finger(float x, float y, long at, float wanderPx) {
            touch = new Touch(x, y, wanderPx);
            startX = x;
            startY = y;
            downAt = at;
        }
    }

    /** Long enough to feel on a phone with a weak motor. */
    private static final long VIBRATE_MS = 40;

    private final Supplier<Touch.Setting> chosen;
    private final SparseArray<Finger> fingers = new SparseArray<>();
    private Touch.Setting setting = Touch.Setting.NORMAL;
    private boolean dropping, vibrated;

    TouchGuard(Supplier<Touch.Setting> chosen) {
        this.chosen = chosen;
    }

    /** Another rule than FULL for this view and everything in it. */
    static void rule(View v, Touch.Rule rule) {
        v.setTag(R.id.touch_rule, rule);
    }

    static float wanderPx(Context c) {
        return Touch.WANDER_DP * c.getResources().getDisplayMetrics().density;
    }

    /** Whether a screen reader explores by touch: then every touch counts. */
    static boolean exploring(Context c) {
        AccessibilityManager am = (AccessibilityManager) c.getSystemService(Context.ACCESSIBILITY_SERVICE);
        return am != null && am.isTouchExplorationEnabled();
    }

    /** Whether the event being dispatched right now must not act. */
    boolean dropping() {
        return dropping;
    }

    /** Whether the last touch vibrated: a view with a tick of its own then leaves it out. */
    boolean vibrated() {
        return vibrated;
    }

    /** From the window's dispatchTouchEvent; {@code through} is the original one. */
    boolean dispatch(Window w, MotionEvent e, Predicate<MotionEvent> through) {
        int action = e.getActionMasked(), index = e.getActionIndex();
        View decor = w == null ? null : w.peekDecorView();
        if (decor == null) return through.test(e);
        Finger lifted = null;
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                fingers.clear();
                vibrated = false;
                setting = exploring(decor.getContext()) ? Touch.Setting.NORMAL : chosen.get();
                // fall through
            case MotionEvent.ACTION_POINTER_DOWN:
                if (setting.equals(Touch.Setting.NORMAL)) break;
                Finger f = new Finger(e.getX(index), e.getY(index), e.getEventTime(),
                        wanderPx(decor.getContext()));
                look(decor, (int) e.getX(index), (int) e.getY(index), f);
                fingers.put(e.getPointerId(index), f);
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) {
                    Finger m = fingers.get(e.getPointerId(i));
                    if (m != null) m.touch.move(e.getX(i), e.getY(i));
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
                lifted = fingers.get(e.getPointerId(index));
                fingers.remove(e.getPointerId(index));
                if (lifted != null) lifted.touch.move(e.getX(index), e.getY(index));
                break;
            default:
                break;
        }
        if (lifted == null || !lifted.touch.drops(setting, lifted.rule, e.getEventTime() - lifted.downAt)) {
            boolean handled = through.test(e);
            if (lifted != null && setting.vibrate && clicks(decor, (int) lifted.startX, (int) lifted.startY,
                    e.getEventTime() - lifted.downAt >= ViewConfiguration.getLongPressTimeout())) {
                vibrate(decor);
                vibrated = true;
            }
            return handled;
        }
        dropping = true;
        try {
            if (action == MotionEvent.ACTION_UP && lifted.inList
                    && Math.abs(e.getY(index) - lifted.startY) <= wanderPx(decor.getContext())) {
                MotionEvent cancel = MotionEvent.obtain(e);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                boolean handled = through.test(cancel);
                cancel.recycle();
                return handled;
            }
            boolean handled = through.test(e);
            decor.cancelPendingInputEvents();
            return handled;
        } finally {
            dropping = false;
        }
    }

    /**
     * One short buzz. Not performHapticFeedback: that is silent while touch
     * vibration is off in the phone's settings, as it is on many phones, and
     * the helper asked for this one. As an accessibility vibration it does not
     * depend on that switch; the phone's main vibration switch still counts.
     */
    static void vibrate(View v) {
        Vibrator vibrator = (Vibrator) v.getContext().getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator == null || !vibrator.hasVibrator()) return;
        VibrationEffect buzz = VibrationEffect.createOneShot(VIBRATE_MS, VibrationEffect.DEFAULT_AMPLITUDE);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrator.vibrate(buzz, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ACCESSIBILITY));
            } else {
                vibrator.vibrate(buzz, new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).build());
            }
        } catch (RuntimeException e) {
            // a missing buzz is not worth a crash
        }
    }

    /**
     * Whether the finger that came down here and just lifted is clicking
     * something. Asked where it came down, since it may lift a little beside.
     * After a long press nothing clicks, and Android has vibrated already.
     */
    private static boolean clicks(View v, int x, int y, boolean longPress) {
        if (v.isClickable() && v.isPressed() && !(longPress && v.isLongClickable())) return true;
        if (!(v instanceof ViewGroup)) return false;
        ViewGroup g = (ViewGroup) v;
        Rect r = new Rect();
        for (int i = g.getChildCount() - 1; i >= 0; i--) {
            View child = g.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE && child.getGlobalVisibleRect(r) && r.contains(x, y)
                    && clicks(child, x, y, longPress)) return true;
        }
        return false;
    }

    /** Walks down to the view under the finger and notes what applies on the way. */
    private static void look(View v, int x, int y, Finger f) {
        Object rule = v.getTag(R.id.touch_rule);
        if (rule instanceof Touch.Rule) f.rule = (Touch.Rule) rule;
        else if (v.isLongClickable() && f.rule == Touch.Rule.FULL) f.rule = Touch.Rule.LONG_PRESS;
        if (v instanceof AbsListView) f.inList = true;
        if (!(v instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) v;
        Rect r = new Rect();
        for (int i = g.getChildCount() - 1; i >= 0; i--) {
            View child = g.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE && child.getGlobalVisibleRect(r) && r.contains(x, y)) {
                look(child, x, y, f);
                return;
            }
        }
    }
}
