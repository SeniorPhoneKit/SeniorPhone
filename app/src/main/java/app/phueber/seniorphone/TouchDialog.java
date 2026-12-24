package app.phueber.seniorphone;

import android.app.Activity;
import android.app.Dialog;
import android.view.MotionEvent;

/** A dialog that follows the helper's touch setting, like the screens (see TouchGuard). The same class in every Senior app. */
class TouchDialog extends Dialog {
    private final TouchGuard touch;

    TouchDialog(Activity a) {
        super(a);
        touch = new TouchGuard(() -> TouchSetting.now(a));
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        return touch.dispatch(getWindow(), e, super::dispatchTouchEvent);
    }

    /** Touches beside the dialog, which close it: a brush there does not either. */
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        return touch.dropping() || super.onTouchEvent(e);
    }
}
