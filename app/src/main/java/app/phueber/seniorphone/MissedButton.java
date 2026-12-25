package app.phueber.seniorphone;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.graphics.drawable.GradientDrawable;
import android.provider.CallLog;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The button to the missed calls on the contact list and the number pad, with
 * how many are new in a red circle. It follows the call log between start()
 * and stop(), like {@link CallBanner} follows the calls.
 */
final class MissedButton {
    final FrameLayout view;
    private final Activity activity;
    private final LinearLayout tile;
    private final TextView badge;
    private final ContentObserver observer = new ContentObserver(Contacts.MAIN) {
        @Override public void onChange(boolean selfChange) { refresh(); }
    };

    MissedButton(Activity a) {
        activity = a;
        view = new FrameLayout(a);
        tile = ContactsActivity.tile(a, R.drawable.ic_missed_call, R.string.missed_tile);
        tile.setContentDescription(a.getString(R.string.missed_title));
        tile.setOnClickListener(v -> a.startActivity(new Intent(a, MissedCallsActivity.class)));
        view.addView(tile, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        badge = pill(a, "");
        badge.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        lp.topMargin = Ui.dp(a, 5);
        lp.setMarginEnd(Ui.dp(a, 5));
        view.addView(badge, lp);
    }

    /** White on solid red: readable in every theme, unlike red words on a dark card. */
    static TextView pill(Context c, CharSequence text) {
        TextView t = Ui.bold(c, text, 18);
        t.setTextColor(Palette.ON_COLOR);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setMinWidth(Ui.dp(c, 28));
        t.setMinHeight(Ui.dp(c, 28));
        t.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 8), 0);
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); // the button or row says it
        GradientDrawable red = new GradientDrawable();
        red.setColor(Ui.color(c, R.color.red));
        red.setCornerRadius(Ui.dp(c, 14));
        t.setBackground(red);
        return t;
    }

    void start() {
        try {
            activity.getContentResolver().registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer);
        } catch (RuntimeException ignored) {
            // no call-log permission: no number, the button still opens the list
        }
        refresh();
    }

    void stop() {
        activity.getContentResolver().unregisterContentObserver(observer);
    }

    private void refresh() {
        Contacts.BACKGROUND.execute(() -> {
            int fresh = MissedCalls.countNew(activity.getApplicationContext());
            Contacts.MAIN.post(() -> {
                String text = MissedList.badge(fresh);
                badge.setText(text);
                badge.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
                tile.setContentDescription(text.isEmpty() ? activity.getString(R.string.missed_title)
                        : activity.getString(R.string.missed_title_new_cd, fresh));
            });
        });
    }
}
