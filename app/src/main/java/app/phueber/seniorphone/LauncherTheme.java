package app.phueber.seniorphone;

import android.content.Context;
import android.database.ContentObserver;
import android.database.Cursor;

/**
 * The colours the helper chose in SeniorLauncher, read next to its lock from
 * its LockProvider: one choice for the home screen and this app.
 *
 * Copied into Store rather than asked for on every draw: the call screen needs
 * them before the first unlock after a restart, when the launcher cannot
 * answer, and the open screens and widgets already follow Store. Without the
 * launcher the last colours stay, and Settings offers the choice again.
 */
final class LauncherTheme {
    private static final String COLUMN = "theme";

    /** Main thread only. */
    private static boolean observing;

    private LauncherTheme() {}

    /** SeniorLauncher's colours, or null: not installed, too old to share them, or not answering. */
    static Palette.Theme read(Context c) {
        try (Cursor cur = c.getContentResolver().query(LauncherLock.STATE, null, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                int at = cur.getColumnIndex(COLUMN);
                return at < 0 ? null : Palette.find(cur.getString(at));
            }
        } catch (RuntimeException e) {
            // cannot be asked right now
        }
        return null;
    }

    /** Takes over the launcher's colours if they differ; whether it decides them. Any thread. */
    static boolean sync(Context c) {
        Palette.Theme t = read(c);
        if (t == null) return false;
        Store store = new Store(c);
        if (store.theme() != t) store.setTheme(t);
        return true;
    }

    /** {@link #sync} now and on every change while this process lives. Main thread. */
    static void follow(Context c) {
        Context app = c.getApplicationContext();
        sync(app);
        if (observing) return;
        try {
            app.getContentResolver().registerContentObserver(LauncherLock.STATE, false,
                    new ContentObserver(Contacts.MAIN) {
                        @Override public void onChange(boolean self) {
                            sync(app);
                        }
                    });
            observing = true;
        } catch (RuntimeException e) {
            // no SeniorLauncher: tried again next time
        }
    }
}
