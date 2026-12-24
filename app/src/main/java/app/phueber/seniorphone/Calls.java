package app.phueber.seniorphone;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.telecom.TelecomManager;
import android.util.Log;
import android.widget.Toast;

/**
 * Placing a call. One entry point for every screen (contact page, number pad),
 * so a call always goes the same way: through Telecom, which then hands it to
 * CallService and our own call screen.
 */
public final class Calls {
    private static final String TAG = "Calls";
    /** Request code of the CALL_PHONE request; see onRequestPermissionsResult. */
    public static final int REQUEST_CALL_PHONE = 7311; // Role uses 7301
    /** A number waits this long for the permission answer, then it is forgotten. */
    private static final long PENDING_MS = 60_000;

    private static String pendingNumber;
    private static long pendingAt;
    /** The same number again this soon is a double tap (there is no question in between), not a second call. */
    private static final long DOUBLE_TAP_MS = 2000;
    private static String placedNumber;
    private static long placedAt;

    private Calls() {}

    /**
     * Calls the number. Without CALL_PHONE it asks for it first; if the
     * calling activity forwards onRequestPermissionsResult here, the call then
     * goes ahead by itself. Never throws.
     */
    public static void place(Activity a, String number) {
        try {
            if (number == null || number.trim().isEmpty()) return;
            if (busy(a)) return;
            String n = number.trim();
            if (a.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
                pendingNumber = n;
                pendingAt = SystemClock.elapsedRealtime();
                a.requestPermissions(new String[] { Manifest.permission.CALL_PHONE }, REQUEST_CALL_PHONE);
                return;
            }
            TelecomManager tm = a.getSystemService(TelecomManager.class);
            if (tm == null) {
                failed(a);
                return;
            }
            long now = SystemClock.elapsedRealtime();
            if (n.equals(placedNumber) && now - placedAt < DOUBLE_TAP_MS) return;
            placedNumber = n;
            placedAt = now;
            tm.placeCall(Uri.fromParts("tel", n, null), new Bundle());
        } catch (SecurityException e) {
            // Permission revoked between the check and the call, or calling refused
            // by policy: say so, or the senior taps Call again and again.
            Log.w(TAG, "placeCall refused", e);
            failed(a);
        } catch (Throwable t) {
            Log.e(TAG, "placeCall", t);
            failed(a);
        }
    }

    /**
     * Optional: call from the activity's onRequestPermissionsResult. If it was
     * our request and the senior allowed calling, the waiting number is called.
     */
    public static void onRequestPermissionsResult(Activity a, int requestCode, int[] grantResults) {
        if (requestCode != REQUEST_CALL_PHONE) return;
        String n = pendingNumber;
        // A refusal must be visible, or the senior taps Call again and again.
        boolean denied = grantResults == null || grantResults.length == 0
                || grantResults[0] != PackageManager.PERMISSION_GRANTED;
        if (denied && n != null) {
            pendingNumber = null;
            try {
                Toast.makeText(a, R.string.call_not_allowed, Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {
                // nothing more we can do
            }
            return;
        }
        boolean fresh = SystemClock.elapsedRealtime() - pendingAt < PENDING_MS;
        pendingNumber = null;
        if (n != null && fresh && grantResults != null && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            place(a, n);
        }
    }

    /**
     * While a call is on, a second one is not started by mistake (a number left
     * on the pad, a widget tapped during the call): says so, with "Back to the
     * call", and returns true. False when no call is on.
     */
    static boolean busy(Activity a) {
        if (!CallService.hasLiveCall()) return false;
        try {
            Ui.confirm(a, a.getString(R.string.call_already_on), a.getString(R.string.contacts_back_to_call),
                    R.color.green, () -> CallActivity.open(a));
        } catch (Throwable t) {
            Log.w(TAG, "busy question", t);
        }
        return true;
    }

    private static void failed(Activity a) {
        try {
            Toast.makeText(a, R.string.call_failed_to_start, Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
            // nothing more we can do
        }
    }
}
