package app.phueber.seniorphone;

import android.content.Context;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

/**
 * The touch setting the helper made in SeniorLauncher, read next to its lock
 * from its LockProvider and followed while this process lives. Kept in memory,
 * because every touch asks for it. The same class in every Senior app but
 * SeniorLauncher.
 */
final class LauncherTouch {
    private static final Uri STATE = Uri.parse("content://app.phueber.seniorlauncher.lock/state");
    private static final String COLUMN_SLIDING = "touch_ignore_sliding";
    private static final String COLUMN_HOLD = "touch_hold_ms";
    /** Missing in a SeniorLauncher from before it: off. */
    private static final String COLUMN_VIBRATE = "touch_vibrate";

    private static Touch.Setting last;
    private static boolean observing;

    private LauncherTouch() {}

    /** The setting, or null: no SeniorLauncher, or one from before the setting. */
    static Touch.Setting last() {
        return last;
    }

    /**
     * Reads the setting now and keeps following it. Call whenever a screen
     * comes to the front, which also notices a launcher installed or updated
     * meanwhile. Main thread.
     */
    static void follow(Context c) {
        Context app = c.getApplicationContext();
        read(app);
        if (observing) return;
        try {
            app.getContentResolver().registerContentObserver(STATE, false,
                    new ContentObserver(new Handler(Looper.getMainLooper())) {
                        @Override public void onChange(boolean self) {
                            read(app);
                        }
                    });
            observing = true;
        } catch (RuntimeException e) {
            // no SeniorLauncher: tried again next time
        }
    }

    private static void read(Context app) {
        try (Cursor cur = app.getContentResolver().query(STATE, null, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                int sliding = cur.getColumnIndex(COLUMN_SLIDING), hold = cur.getColumnIndex(COLUMN_HOLD),
                        vibrate = cur.getColumnIndex(COLUMN_VIBRATE);
                last = sliding < 0 || hold < 0 ? null
                        : new Touch.Setting(cur.getInt(sliding) == 1, cur.getInt(hold),
                                vibrate >= 0 && cur.getInt(vibrate) == 1);
                return;
            }
        } catch (RuntimeException e) {
            // cannot be asked right now
        }
        // Being updated or restarted: keep its last answer. Gone: forget it.
        if (app.getPackageManager().resolveContentProvider(STATE.getAuthority(), 0) == null) last = null;
    }
}
