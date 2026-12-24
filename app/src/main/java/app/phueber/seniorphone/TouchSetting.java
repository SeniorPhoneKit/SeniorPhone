package app.phueber.seniorphone;

import android.content.Context;

/** The helper's touch setting for TouchGuard: SeniorLauncher's, else every tap counts. */
final class TouchSetting {
    private TouchSetting() {}

    static Touch.Setting now(Context c) {
        Touch.Setting s = LauncherTouch.last();
        return s == null ? Touch.Setting.NORMAL : s;
    }
}
