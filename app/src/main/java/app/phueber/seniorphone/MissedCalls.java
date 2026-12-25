package app.phueber.seniorphone;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CallLog;
import android.telecom.TelecomManager;
import android.text.format.DateUtils;
import android.util.Log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Missed calls. As the phone app, Telecom leaves the missed-call notification
 * to us (ACTION_SHOW_MISSED_CALLS_NOTIFICATION) instead of posting its own.
 * One big notification: the caller's name (or number) as the title, so it
 * reads well on a home screen's notification card, and "Missed call · 14:05"
 * below. A tap opens the person's page (or the number pad with the number);
 * Call back asks "Call Maria Schmidt?" first, like every call from the app.
 *
 * The list of them is {@link MissedCallsActivity}.
 *
 * Opening it, Call back, or swiping it away marks the calls as seen in
 * the call log and in Telecom ({@link #clear}). Count 0 from Telecom removes ours.
 *
 * Only our own notification, or a touch on the list, may do that: this receiver is exported (for
 * Telecom) but ignores ACTION_SEEN, which goes to the non-exported
 * {@link Seen}; and the screens honour EXTRA_SEEN only when started through
 * the non-exported aliases MissedCallDial / MissedCallList (or the
 * non-exported ContactActivity), never from another app's intent.
 */
public final class MissedCalls extends BroadcastReceiver {
    private static final String TAG = "MissedCalls";
    private static final String CHANNEL = "missed_calls";
    private static final int ID = 3; // CallNotifier uses 1 and 2
    /** Our own: the notification was swiped away (to {@link Seen} only). */
    static final String ACTION_SEEN = "app.phueber.seniorphone.MISSED_SEEN";
    /** On the screens a missed-call tap opens: the calls have been seen (boolean). */
    static final String EXTRA_SEEN = "missed_seen";
    /** Non-exported aliases of DialActivity and ContactsActivity: only our notification starts them. */
    private static final String ALIAS_DIAL = "app.phueber.seniorphone.MissedCallDial";
    private static final String ALIAS_LIST = "app.phueber.seniorphone.MissedCallList";

    /** The notification was swiped away. Not exported: no other app can clear our missed calls. */
    public static final class Seen extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && ACTION_SEEN.equals(intent.getAction())) {
                PendingResult result = goAsync(); // the process may go once we return
                Context app = context.getApplicationContext();
                Contacts.BACKGROUND.execute(() -> {
                    try {
                        clear(app);
                    } finally {
                        result.finish();
                    }
                });
            }
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        Context app = context.getApplicationContext();
        if (!TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION.equals(action)) return;
        int count = intent.getIntExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 0);
        if (count <= 0) {
            cancel(app);
            return;
        }
        String extraNumber = intent.getStringExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER);
        PendingResult result = goAsync();
        Contacts.BACKGROUND.execute(() -> {
            try {
                post(app, count, extraNumber);
            } catch (Throwable t) {
                Log.e(TAG, "missed call notification", t);
            } finally {
                result.finish();
            }
        });
    }

    /** How far back the list goes, and at most how many calls: enough to call back, not an archive. */
    private static final long LIST_DAYS = 30;
    private static final int LIST_MAX = 100;

    static boolean canRead(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED;
    }

    /** Background thread: the missed calls of the last 30 days, newest first, with who they are from. */
    static List<MissedList.Call> list(Context c) {
        List<MissedList.Call> out = new ArrayList<>();
        if (!canRead(c)) return out;
        String[] cols = { CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.NEW,
                CallLog.Calls.NUMBER_PRESENTATION };
        Map<String, ContactInfo> known = new HashMap<>(); // one look-up per number, not per call
        long since = System.currentTimeMillis() - LIST_DAYS * DateUtils.DAY_IN_MILLIS;
        try (Cursor cur = c.getContentResolver().query(CallLog.Calls.CONTENT_URI, cols,
                CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE + " AND " + CallLog.Calls.DATE + ">" + since,
                null, CallLog.Calls.DATE + " DESC")) {
            while (cur != null && out.size() < LIST_MAX && cur.moveToNext()) {
                String number = cur.getString(1);
                if (number != null && (number.trim().isEmpty()
                        || cur.getInt(4) != CallLog.Calls.PRESENTATION_ALLOWED)) number = null;
                if (number != null && !known.containsKey(number)) known.put(number, Contacts.byNumber(c, number));
                out.add(new MissedList.Call(cur.getLong(0), number, cur.getLong(2), cur.getInt(3) != 0,
                        known.get(number)));
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "call log", e);
        }
        return out;
    }

    /**
     * Background thread: how many missed calls have not been seen. 0 while
     * this is not the phone app: then another app shows them, and we could
     * never mark them as seen, so the number would stay for good.
     */
    static int countNew(Context c) {
        if (!canRead(c) || !Role.isDefault(c)) return 0;
        long since = System.currentTimeMillis() - LIST_DAYS * DateUtils.DAY_IN_MILLIS; // only what the list shows
        try (Cursor cur = c.getContentResolver().query(CallLog.Calls.CONTENT_URI, new String[] { CallLog.Calls._ID },
                CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE + " AND " + CallLog.Calls.NEW + "=1 AND "
                        + CallLog.Calls.DATE + ">" + since, null, null)) {
            return cur != null ? cur.getCount() : 0;
        } catch (RuntimeException e) {
            Log.w(TAG, "call log", e);
            return 0;
        }
    }

    /** The senior has seen the list (MissedCallsActivity): the notification goes, Telecom is told. */
    static void seen(Context c) {
        cancel(c);
        Context app = c.getApplicationContext();
        Contacts.BACKGROUND.execute(() -> clear(app));
    }

    /** Background thread: who called last and when, then the notification. */
    private static void post(Context c, int count, String extraNumber) {
        String number = extraNumber;
        long when = System.currentTimeMillis();
        ContentResolver cr = c.getContentResolver();
        if (canRead(c)) {
            String[] cols = { CallLog.Calls.NUMBER, CallLog.Calls.DATE };
            try (Cursor cur = cr.query(CallLog.Calls.CONTENT_URI, cols,
                    CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE + " AND " + CallLog.Calls.NEW + "=1",
                    null, CallLog.Calls.DATE + " DESC")) {
                if (cur != null && cur.moveToFirst()) {
                    String n = cur.getString(0);
                    if (n != null && !n.trim().isEmpty()) number = n;
                    when = cur.getLong(1);
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "call log", e);
            }
        }
        if (number != null && number.trim().isEmpty()) number = null;

        ContactInfo info = Contacts.byNumber(c, number);
        String name = info != null && !info.name.isEmpty() ? info.name : null;
        long contactId = info != null ? info.id : -1;

        String who = name != null ? name
                : number != null ? CallService.format(number) : c.getString(R.string.call_unknown_number);
        String time = DateUtils.isToday(when)
                ? DateUtils.formatDateTime(c, when, DateUtils.FORMAT_SHOW_TIME)
                : DateUtils.formatDateTime(c, when, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME
                        | DateUtils.FORMAT_ABBREV_MONTH);
        String text = count == 1 ? c.getString(R.string.missed_one, time)
                : c.getString(R.string.missed_many, count, time);

        ensureChannel(c);
        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_contacts_call)
                .setContentTitle(who)
                .setContentText(text)
                .setWhen(when)
                .setShowWhen(true)
                .setAutoCancel(true)
                .setNumber(count)
                .setContentIntent(open(c, contactId, number, false, 1))
                .setDeleteIntent(PendingIntent.getBroadcast(c, 2,
                        new Intent(c, Seen.class).setAction(ACTION_SEEN), immutable()));
        if (android.os.Build.VERSION.SDK_INT >= 31) b.setCategory(Notification.CATEGORY_MISSED_CALL);
        if (number != null) {
            b.addAction(new Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(c, R.drawable.ic_contacts_call),
                    c.getString(R.string.missed_call_back), open(c, contactId, number, true, 3)).build());
        }
        c.getSystemService(NotificationManager.class).notify(ID, b.build());
    }

    /**
     * The person's page over the contact list, or the number pad with the
     * number; ask: with the "Call …?" question. Unknown caller: the list.
     */
    private static PendingIntent open(Context c, long contactId, String number, boolean ask, int code) {
        if (contactId >= 0) {
            Intent page = new Intent(c, ContactActivity.class)
                    .putExtra(ContactActivity.EXTRA_ID, contactId)
                    .putExtra(EXTRA_SEEN, true);
            if (ask) page.putExtra(ContactActivity.EXTRA_ASK_CALL, number);
            return PendingIntent.getActivities(c, code, ContactActivity.overList(c, page), immutable());
        }
        Intent i;
        if (number != null) {
            i = new Intent().setClassName(c, ALIAS_DIAL).setAction(Intent.ACTION_DIAL)
                    .setData(Uri.fromParts("tel", number, null))
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            if (ask) i.putExtra(DialActivity.EXTRA_ASK_CALL, true);
        } else {
            i = new Intent().setClassName(c, ALIAS_LIST);
        }
        i.putExtra(EXTRA_SEEN, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, code, i, immutable());
    }

    /**
     * A screen opened from the notification: the missed calls have been seen.
     * Only through a component no other app can start (an alias above, or the
     * non-exported ContactActivity); DialActivity and ContactsActivity
     * themselves are exported, so EXTRA_SEEN on them is ignored.
     */
    static void seenFrom(Activity a, Intent intent) {
        if (intent == null || !intent.getBooleanExtra(EXTRA_SEEN, false)) return;
        intent.removeExtra(EXTRA_SEEN);
        android.content.ComponentName cn = intent.getComponent();
        String cls = cn != null && a.getPackageName().equals(cn.getPackageName()) ? cn.getClassName() : "";
        if (!ALIAS_DIAL.equals(cls) && !ALIAS_LIST.equals(cls)
                && !ContactActivity.class.getName().equals(cls)) return;
        seen(a);
    }

    /**
     * Marks the calls as seen in the call log, then lets Telecom forget its
     * count (it answers with count 0). The first part is ours: Telecom only
     * does it for a phone app that does not show missed calls itself. Left
     * out, the calls stay new for good and come back after a restart.
     * Telecom allows its part to the default phone app without
     * MODIFY_PHONE_STATE. Background thread.
     */
    @android.annotation.SuppressLint("MissingPermission")
    private static void clear(Context c) {
        try {
            ContentValues v = new ContentValues();
            v.put(CallLog.Calls.NEW, 0);
            v.put(CallLog.Calls.IS_READ, 1);
            c.getContentResolver().update(CallLog.Calls.CONTENT_URI, v,
                    CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE + " AND " + CallLog.Calls.NEW + "=1", null);
        } catch (RuntimeException e) {
            Log.w(TAG, "mark as seen", e);
        }
        try {
            TelecomManager tm = c.getSystemService(TelecomManager.class);
            if (tm != null) tm.cancelMissedCallsNotification();
        } catch (RuntimeException e) {
            Log.w(TAG, "cancel in Telecom", e); // not the phone app any more
        }
    }

    private static void cancel(Context c) {
        try {
            c.getSystemService(NotificationManager.class).cancel(ID);
        } catch (RuntimeException e) {
            Log.w(TAG, "cancel", e);
        }
    }

    private static void ensureChannel(Context c) {
        try {
            NotificationChannel ch = new NotificationChannel(CHANNEL,
                    c.getString(R.string.missed_channel), NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription(c.getString(R.string.missed_channel_description));
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            c.getSystemService(NotificationManager.class).createNotificationChannel(ch);
        } catch (RuntimeException e) {
            Log.e(TAG, "channel", e);
        }
    }

    private static int immutable() {
        return PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
    }
}
