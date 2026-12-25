package app.phueber.seniorphone;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Bundle;
import android.provider.CallLog;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * "Missed calls" on the home screen: who called, newest first, one row per
 * caller with the time. A tap opens the person's page, or the number pad with
 * the number of someone who is no contact; both have the Call button, so
 * nothing here calls by itself. A withheld number is a row without a tap.
 *
 * The calls count as seen once the senior touches the screen or leaves it, not
 * when it opens: another app can open this screen, and a call can be missed
 * while it is left open on the table. What was new stays marked
 * until the screen is opened again.
 */
public final class MissedCallsActivity extends Activity {
    private static final int AVATAR_DP = 56;
    private static final int REQUEST_CALL_LOG = 7404;
    /** The call log writes several times per call; reload once it has settled. */
    private static final long RELOAD_DELAY_MS = 300;

    private Store store;
    private Palette.Theme shownTheme;
    private CallBanner callBanner;
    private LinearLayout rows;
    /** Ids of the calls that were new when this visit first showed them. */
    private final Set<Long> marked = new HashSet<>();
    /** New calls are on the screen that Telecom has not been told about. */
    private boolean unseen;
    private int generation;
    private final Runnable reload = this::load;
    private final ContentObserver observer = new ContentObserver(Contacts.MAIN) {
        @Override public void onChange(boolean selfChange) {
            Contacts.MAIN.removeCallbacks(reload);
            Contacts.MAIN.postDelayed(reload, RELOAD_DELAY_MS);
        }
    };
    /** The colours changed while we are open (automation): show them at once. */
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener storeListener =
            (prefs, key) -> {
                if (store.theme() != shownTheme) recreate();
            };

    private final TouchGuard touch = new TouchGuard(() -> TouchSetting.now(this));

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        return touch.dispatch(getWindow(), e, super::dispatchTouchEvent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        shownTheme = Ui.applyTheme(this);
        store = new Store(this);
        LinearLayout content = Ui.screen(this, getString(R.string.missed_title));
        callBanner = new CallBanner(this, null);
        content.addView(callBanner.view, Ui.fullWidth(this, 0));
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        content.addView(rows, Ui.fullWidth(this, 0));
    }

    /** The icon tapped again: a new visit. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!unseen) marked.clear();
    }

    @Override
    protected void onStart() {
        super.onStart();
        callBanner.start();
        store.listen(storeListener);
        observe();
    }

    private void observe() {
        try {
            getContentResolver().unregisterContentObserver(observer);
            getContentResolver().registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer);
        } catch (RuntimeException ignored) {
            // no permission yet; onResume loads
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        LauncherTouch.follow(this);
        LauncherTheme.follow(this);
        if (store.theme() != shownTheme) {
            recreate();
            return;
        }
        load(); // also "Today" after midnight, and a contact added meanwhile
    }

    @Override
    protected void onStop() {
        super.onStop();
        callBanner.stop();
        store.unlisten(storeListener);
        Contacts.MAIN.removeCallbacks(reload);
        getContentResolver().unregisterContentObserver(observer);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        generation++;
    }

    /** Any touch or key, and Home: Android calls this for all of them. */
    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        if (!unseen) return;
        unseen = false;
        MissedCalls.seen(this);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_CALL_LOG) observe(); // onResume follows and loads
    }

    private void load() {
        if (!MissedCalls.canRead(this)) {
            showNoAccess();
            return;
        }
        int gen = ++generation;
        Context app = getApplicationContext();
        Contacts.BACKGROUND.execute(() -> {
            List<MissedList.Call> calls = MissedCalls.list(app);
            Contacts.MAIN.post(() -> {
                if (gen != generation || isDestroyed()) return;
                show(calls);
            });
        });
    }

    /** Only the phone app may read the call log, so that is what to offer first. */
    private void showNoAccess() {
        rows.removeAllViews();
        boolean phoneApp = Role.isDefault(this);
        rows.addView(Ui.text(this, getString(phoneApp ? R.string.missed_no_permission
                : R.string.missed_no_role), Ui.TEXT_BODY), Ui.fullWidth(this, 24));
        Button fix = Ui.button(this, getString(phoneApp ? R.string.missed_allow
                : R.string.setup_role_yes), R.color.green);
        fix.setOnClickListener(v -> {
            if (phoneApp) {
                requestPermissions(new String[] { Manifest.permission.READ_CALL_LOG }, REQUEST_CALL_LOG);
            } else if (!Role.request(this)) {
                Role.openDefaultAppsSettings(this);
            }
        });
        rows.addView(fix, Ui.fullWidth(this, 24));
    }

    private void show(List<MissedList.Call> calls) {
        unseen = false;
        for (MissedList.Call c : calls) {
            if (!c.fresh) continue;
            unseen = true;
            marked.add(c.id);
        }
        rows.removeAllViews();
        // Seen by now, but still marked in this visit.
        List<MissedList.Call> shown = new java.util.ArrayList<>();
        for (MissedList.Call c : calls) {
            shown.add(new MissedList.Call(c.id, c.number, c.when, marked.contains(c.id), c.contact));
        }
        for (MissedList.Entry e : MissedList.group(shown, ZoneId.systemDefault())) {
            rows.addView(row(e), Ui.fullWidth(this, 10));
        }
        if (calls.isEmpty()) {
            TextView none = Ui.text(this, getString(R.string.missed_none), 24);
            none.setTextColor(Ui.color(this, R.color.text_muted));
            none.setGravity(Gravity.CENTER_HORIZONTAL);
            rows.addView(none, Ui.fullWidth(this, 32));
        }
    }

    private View row(MissedList.Entry e) {
        MissedList.Call c = e.latest;
        String who = c.contact != null ? ContactsActivity.displayName(this, c.contact)
                : c.number != null ? CallService.format(c.number) : getString(R.string.call_unknown_number);
        String when = when(c.when);
        if (e.count > 1) when = getString(R.string.missed_row_count, when, e.count);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(this, 12);
        card.setPadding(p, p, p, p);
        card.setMinimumHeight(Ui.dp(this, 88));
        Intent target = target(c);
        if (target != null) {
            card.setBackground(Ui.ripple(this, R.color.press_dark, Ui.color(this, R.color.card),
                    Ui.color(this, R.color.card_border), 20));
            card.setOnClickListener(v -> startActivity(target));
            ContactsActivity.asButton(card, null);
        } else {
            card.setFocusable(true); // nothing to tap, but TalkBack reads it
        }
        card.setContentDescription(who + ". "
                + (e.fresh ? getString(R.string.missed_row_new, when) : when));

        ContactsActivity.Avatar avatar = new ContactsActivity.Avatar(this, AVATAR_DP);
        // A caller without a name gets the person symbol, not a digit as "initial".
        avatar.bind(c.contact != null ? c.contact : new ContactInfo(0, null, "", false, null, null), false);
        int size = Ui.dp(this, AVATAR_DP);
        card.addView(avatar.view, new LinearLayout.LayoutParams(size, size));

        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        TextView name = Ui.bold(this, who, Ui.TEXT_BUTTON);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(name);
        TextView time = e.fresh ? Ui.bold(this, when, Ui.TEXT_BODY) : Ui.text(this, when, Ui.TEXT_BODY);
        time.setTextColor(Ui.color(this, e.fresh ? R.color.text_black : R.color.text_muted));
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        if (e.fresh) {
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.setMarginEnd(Ui.dp(this, 8));
            line.addView(MissedButton.pill(this, getString(R.string.missed_new)), plp);
        }
        line.addView(time, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        words.addView(line, Ui.fullWidth(this, 4));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        wlp.setMarginStart(Ui.dp(this, 14));
        card.addView(words, wlp);
        return card;
    }

    /** The person's page, the number pad with the number, or null when there is nobody to call back. */
    private Intent target(MissedList.Call c) {
        if (c.contact != null) {
            return new Intent(this, ContactActivity.class).putExtra(ContactActivity.EXTRA_ID, c.contact.id);
        }
        if (c.number == null || !DialNumber.canCall(DialNumber.fromOutside(c.number))) return null;
        return new Intent(this, DialActivity.class).setAction(Intent.ACTION_DIAL)
                .setData(Uri.fromParts("tel", c.number, null));
    }

    /** "Today, 14:05", "Yesterday, 14:05", else with weekday and date. */
    private String when(long t) {
        long ago = MissedList.daysAgo(t, System.currentTimeMillis(), ZoneId.systemDefault());
        String time = DateUtils.formatDateTime(this, t, DateUtils.FORMAT_SHOW_TIME);
        if (ago == 0) return getString(R.string.missed_today, time);
        if (ago == 1) return getString(R.string.missed_yesterday, time);
        return DateUtils.formatDateTime(this, t, DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_SHOW_DATE
                | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_MONTH | DateUtils.FORMAT_NO_YEAR);
    }
}
