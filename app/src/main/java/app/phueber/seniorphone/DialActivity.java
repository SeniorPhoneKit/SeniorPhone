package app.phueber.seniorphone;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The number pad: the typed number big on top with a square Delete (⌫) beside
 * it, twelve keys with only their big digit near the bottom (where the thumb is),
 * a big green Call, and Back. Call and Back never scroll: on a phone with a
 * large Display size the keys get lower instead (PadFit). Also what other apps
 * open with "dial this number" (ACTION_DIAL / VIEW tel:), pre-filled.
 *
 * No gestures: every key is a plain tap. Two helper-ish long presses only,
 * both also reachable another way: hold 0 for "+" (shown on the key), hold
 * Delete to clear the whole number (tapping it repeatedly does the same).
 * Call goes straight out without a "Call …?" question: the number was just
 * typed on purpose, and Call stays greyed out until it has a digit.
 */
public final class DialActivity extends Activity {
    private static final String STATE_NUMBER = "number";
    /** Automation's CALL for a number nobody in the address book has: ask "Call 0171…?" (boolean). */
    static final String EXTRA_ASK_CALL = "ask_call";
    private static final int KEY_MIN_HEIGHT = 80;
    private static final int DIGIT_SP = 52;
    /** Keys keep this height instead of stretching over the whole screen, */
    private static final int KEY_HEIGHT = 76;
    /** and shrink down to this one before the pad scrolls. */
    private static final int KEY_LOWEST = 44;
    private static final int KEY_GAP = 8;
    /** The typed number's share above the keys, with the matching contact in it, at least. */
    private static final int NUMBER_MIN = 96;
    /** Below this screen height (dp) Delete, Missed calls and Call are 64dp high, not 80. */
    private static final int COMPACT_BELOW = 720;
    private static final int LETTERS_SP = 16;
    private static final int TONE_MS = 150;
    private static final String KEYS = "123456789*0#";

    private Palette.Theme theme;
    private Store store;
    private String number = "";
    private TextView display;
    /** The number and, below it, the match; takes what the keys leave. */
    private LinearLayout numberBox;
    private final java.util.List<View> keyRows = new java.util.ArrayList<>();
    /** Below the number: whose it is, or a contact whose number starts with it (DialMatch). */
    private Button match;
    /** The address book's numbers, loaded in the background on every onResume; empty until then or without permission. */
    private java.util.List<DialMatch.Entry> book = new java.util.ArrayList<>();
    /** The phone's country for "0171 …" = "+49 171 …" (Contacts.home), read with the book. */
    private Automation.Home home;
    private Button delete;
    private Button call;
    private ToneGenerator tones;
    private android.app.Dialog roleDialog;
    private android.app.Dialog callDialog;
    private CallBanner callBanner;
    private MissedButton missed;
    /** Call ignores taps until then: the second tap of a double tap in the missed calls would call. */
    private long guardUntil;

    private final TouchGuard touch = new TouchGuard(() -> TouchSetting.now(this));

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        return touch.dispatch(getWindow(), e, super::dispatchTouchEvent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Ui.applyTheme(this);
        store = new Store(this);
        number = savedInstanceState != null
                ? DialNumber.clean(savedInstanceState.getString(STATE_NUMBER, ""))
                : orEmpty(fromIntent(getIntent()));
        setContentView(build());
        update();
        // The Phone icon is a front door of its own, so the role question belongs here too.
        // Not over a number another app handed us (ACTION_DIAL / tel:): that would interrupt it.
        Intent in = getIntent();
        if (savedInstanceState == null && in != null && in.getData() == null
                && (in.getAction() == null || Intent.ACTION_MAIN.equals(in.getAction()))) {
            roleDialog = Role.askIfNeeded(this);
        }
        if (savedInstanceState == null) {
            MissedCalls.seenFrom(this, in);
            askRequestedCall(in);
        }
    }

    /**
     * Automation asked to call the number it handed over: the question, never
     * the call itself. Only for that number, never for one typed earlier.
     */
    private void askRequestedCall(Intent in) {
        if (in == null || !in.getBooleanExtra(EXTRA_ASK_CALL, false)) return;
        in.removeExtra(EXTRA_ASK_CALL);
        String asked = fromIntent(in);
        if (asked == null || !asked.equals(number) || !DialNumber.canCall(number)) return;
        if (callDialog != null && callDialog.isShowing()) callDialog.dismiss();
        if (Calls.busy(this)) return;
        String n = number;
        callDialog = Ui.confirm(this, getString(R.string.contacts_call_question, n),
                getString(R.string.call), R.color.green, () -> Calls.place(this, n));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        Role.dismiss(this, roleDialog);
        if (callDialog != null && callDialog.isShowing()) callDialog.dismiss();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String n = fromIntent(intent);
        if (n != null) { // a refused code leaves the pad empty, not with what was typed before
            number = n;
            update();
        }
        MissedCalls.seenFrom(this, intent);
        askRequestedCall(intent);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString(STATE_NUMBER, number);
    }

    @Override
    protected void onResume() {
        super.onResume();
        LauncherTouch.follow(this);
        LauncherTheme.follow(this);
        guardUntil = android.os.SystemClock.uptimeMillis() + Ui.TOUCH_GUARD_MS;
        if (store.theme() != theme) {
            recreate(); // the helper changed the colours meanwhile
            return;
        }
        // Again on every return: a contact added meanwhile, or the permission just
        // granted, is known at once. Read in the background, so this is cheap.
        loadBook();
        // Key tones like every phone, unless the phone's own setting turned them off.
        if (Settings.System.getInt(getContentResolver(), Settings.System.DTMF_TONE_WHEN_DIALING, 1) != 0) {
            try {
                tones = new ToneGenerator(AudioManager.STREAM_DTMF, 80);
            } catch (RuntimeException e) {
                tones = null; // no tone is fine; a crash is not
            }
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        callBanner.start();
        missed.start();
        store.listen(storeListener);
    }

    @Override
    protected void onStop() {
        super.onStop();
        callBanner.stop();
        missed.stop();
        store.unlisten(storeListener);
    }

    /** The colours changed while we are open (automation): show them at once. */
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener storeListener =
            (prefs, key) -> {
                if (store.theme() != theme) recreate();
            };

    @Override
    protected void onPause() {
        super.onPause();
        if (tones != null) {
            tones.release();
            tones = null;
        }
    }

    /**
     * Calls.place asks for CALL_PHONE when it is missing. When the answer is
     * yes, the call the senior asked for goes out without a second tap.
     */
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        for (int i = 0; i < permissions.length && i < results.length; i++) {
            if (Manifest.permission.CALL_PHONE.equals(permissions[i])
                    && results[i] == PackageManager.PERMISSION_GRANTED
                    && DialNumber.canCall(number)) {
                Calls.place(this, number);
                return;
            }
        }
    }

    private Boolean displayEmpty;

    private void sizeDisplay(boolean empty) {
        if (display == null || Boolean.valueOf(empty).equals(displayEmpty)) return;
        displayEmpty = empty;
        if (empty) {
            display.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE);
            display.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
            display.setMaxLines(2); // the hint may wrap rather than be cut
            display.setEllipsize(TextUtils.TruncateAt.END);
        } else {
            // The whole number always shows: never cut, it shrinks and takes a
            // second line instead. Sized in dp, not sp, because auto-size already
            // makes it as big as the box allows; in sp a large font setting would
            // raise the smallest size until a long number no longer fits.
            display.setEllipsize(null);
            display.setMaxLines(2);
            display.setAutoSizeTextTypeUniformWithConfiguration(14, 56, 1, TypedValue.COMPLEX_UNIT_DIP);
        }
    }

    /**
     * The number in a "tel:" link from another app, cleaned; null without one,
     * "" if it is empty or a code with * or # (DialNumber.fromOutside): a link
     * on a web page must not put "**21*…#" (forward all calls) one tap away.
     */
    private static String fromIntent(Intent i) {
        Uri data = i == null ? null : i.getData();
        if (data == null || !"tel".equalsIgnoreCase(data.getScheme())) return null;
        return DialNumber.fromOutside(data.getSchemeSpecificPart());
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }

    private View build() {
        int p = Ui.dp(this, 16);
        int big = getResources().getConfiguration().screenHeightDp < COMPACT_BELOW
                ? Ui.BUTTON_HEIGHT : KEY_MIN_HEIGHT;
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setFitsSystemWindows(true);

        // While a call is on, the way back to it, and a number typed before the
        // call is not left for a second Call by mistake: it is cleared when a
        // call starts or ends.
        callBanner = new CallBanner(this, () -> {
            number = "";
            update();
        });
        LinearLayout.LayoutParams cblp = Ui.fullWidth(this, 12);
        cblp.setMarginStart(p);
        cblp.setMarginEnd(p);
        page.addView(callBanner.view, cblp);

        // Missed calls and Delete sit on top. The number goes in the middle, in
        // the spare room between Delete and the pad, where it is easy to read.
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        top.setPadding(p, Ui.dp(this, 12), p, Ui.dp(this, 8));

        display = Ui.bold(this, "", 48);
        display.setGravity(Gravity.CENTER);
        display.setHint(R.string.dial_hint);
        // Empty, the field shows the hint "Type a number". Auto-size only shrinks
        // typed text, never a hint, so at a large font size the hint would be cut
        // to "...mber". While empty: a smaller fixed size on up to two lines; once a
        // digit is typed: auto-size again, on up to two lines, never cut.
        display.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable s) {
                sizeDisplay(s.length() == 0);
            }
        });
        sizeDisplay(true);
        display.setHintTextColor(Ui.color(this, R.color.text_muted));
        display.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        display.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);

        // A square with only the backspace sign, so the number gets the width.
        // TalkBack still hears "Delete".
        delete = Ui.button(this, "", R.color.blue);
        delete.setMinHeight(Ui.dp(this, big));
        delete.setMinimumHeight(Ui.dp(this, big));
        delete.setMinWidth(Ui.dp(this, big));
        delete.setMinimumWidth(Ui.dp(this, big));
        delete.setPadding(0, 0, 0, 0);
        delete.setContentDescription(getString(R.string.dial_delete));
        icon(delete, R.drawable.ic_dial_backspace);
        // No text: centre the icon by padding it in from the start.
        Drawable bs = delete.getCompoundDrawablesRelative()[0];
        int iconW = bs != null ? bs.getBounds().width() : 0;
        delete.setCompoundDrawablePadding(0);
        delete.setPaddingRelative((Ui.dp(this, big) - iconW) / 2, 0, 0, 0);
        TouchGuard.rule(delete, Touch.Rule.SLIDE_ONLY);
        delete.setOnClickListener(v -> {
            number = DialNumber.deleteLast(number);
            update();
        });
        delete.setOnLongClickListener(v -> {
            number = "";
            update();
            return true;
        });
        longPressLabel(delete, getString(R.string.dial_delete_all));
        missed = new MissedButton(this);
        missed.view.getChildAt(0).setMinimumHeight(Ui.dp(this, big)); // taller at a huge font size
        top.addView(missed.view, new LinearLayout.LayoutParams(
                Ui.dp(this, 124), ViewGroup.LayoutParams.WRAP_CONTENT));
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1)); // Delete stays at the end
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                Ui.dp(this, big), Ui.dp(this, big));
        top.addView(delete, dlp);
        page.addView(top);

        // The number and the keys. The keys sit at the bottom, just above Call
        // where the thumb is, and spare height goes to the number. When there
        // is too little, the keys get lower (fit). A ScrollView still, for a
        // screen so small that even the lowest keys do not fit.
        ScrollView scroll = new ScrollView(this) {
            @Override protected void onMeasure(int width, int height) {
                fit(View.MeasureSpec.getSize(height));
                super.onMeasure(width, height);
            }
        };
        scroll.setFillViewport(true);
        LinearLayout pad = new LinearLayout(this);
        pad.setOrientation(LinearLayout.VERTICAL);
        pad.setPadding(p - Ui.dp(this, 4), 0, p - Ui.dp(this, 4), 0);
        numberBox = new LinearLayout(this);
        numberBox.setOrientation(LinearLayout.VERTICAL);
        numberBox.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), Ui.dp(this, 4));
        numberBox.addView(display, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        // The match takes its room from the number, never from the keys: they
        // must not move while someone types.
        match = Ui.outlined(this, "");
        match.setVisibility(View.GONE);
        match.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        match.setMinHeight(0);
        match.setMinimumHeight(0);
        match.setPadding(Ui.dp(this, 12), Ui.dp(this, 2), Ui.dp(this, 12), Ui.dp(this, 2));
        match.setMaxLines(2);
        match.setEllipsize(TextUtils.TruncateAt.END);
        match.setAutoSizeTextTypeUniformWithConfiguration(Ui.dp(this, 14),
                sp(Ui.TEXT_BUTTON), 1, TypedValue.COMPLEX_UNIT_PX);
        numberBox.addView(match, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, Ui.BUTTON_HEIGHT)));
        pad.addView(numberBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, NUMBER_MIN)));
        for (int row = 0; row < 4; row++) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 3; col++) {
                LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
                klp.setMargins(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
                r.addView(key(KEYS.charAt(row * 3 + col)), klp);
            }
            keyRows.add(r);
            pad.addView(r, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    Ui.dp(this, KEY_HEIGHT + KEY_GAP)));
        }

        call = Ui.button(this, getString(R.string.call), R.color.green);
        call.setMinHeight(Ui.dp(this, big));
        call.setMinimumHeight(Ui.dp(this, big));
        call.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        icon(call, R.drawable.ic_dial_call);
        call.setOnClickListener(v -> {
            if (android.os.SystemClock.uptimeMillis() < guardUntil) return;
            if (DialNumber.canCall(number)) Calls.place(this, number);
        });
        scroll.addView(pad);
        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        // Below the scrolling part, so it is always there in full.
        LinearLayout.LayoutParams clp = Ui.fullWidth(this, 4);
        clp.setMarginStart(p);
        clp.setMarginEnd(p);
        clp.bottomMargin = Ui.dp(this, 8);
        page.addView(call, clp);

        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.setMargins(p, Ui.dp(this, 4), p, Ui.dp(this, 12));
        page.addView(Ui.backButton(this), blp);
        return page;
    }

    /** Sizes the keys and the number for this height; runs before each measuring of the pad. */
    private void fit(int viewport) {
        int gap = Ui.dp(this, KEY_GAP);
        int least = Ui.dp(this, NUMBER_MIN);
        int key = PadFit.key(viewport, least, gap, Ui.dp(this, KEY_LOWEST), Ui.dp(this, KEY_HEIGHT));
        int number = PadFit.number(viewport, key, gap, least);
        for (View row : keyRows) setHeight(row, key + gap);
        setHeight(numberBox, number);
        setHeight(match, Math.min(Ui.dp(this, 88), number / 2));
    }

    private static void setHeight(View v, int px) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp.height == px) return;
        lp.height = px;
        v.setLayoutParams(lp);
    }

    private int sp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v,
                getResources().getDisplayMetrics()));
    }

    /**
     * One key: only the digit, big and centred. No letters: seniors dial numbers,
     * not words, and the letters were clutter. The 0 alone shows a small "+" in
     * its top corner (hold 0 for +; TalkBack says so), out of the digit's way.
     */
    private View key(char c) {
        android.widget.FrameLayout k = keyView(this, c, DIGIT_SP);

        if (c == '0') {
            TextView hint = Ui.bold(this, "+", LETTERS_SP + 6);
            hint.setTextColor(Ui.color(this, R.color.text_muted));
            hint.setMaxLines(1);
            hint.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            android.widget.FrameLayout.LayoutParams hlp = new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.END);
            hlp.topMargin = Ui.dp(this, 4);
            hlp.setMarginEnd(Ui.dp(this, 12));
            k.addView(hint, hlp);
        }

        if (c == '0') k.setContentDescription(getString(R.string.dial_zero_description));

        TouchGuard.rule(k, Touch.Rule.SLIDE_ONLY); // typing is quick; only a slide is an accident
        k.setOnClickListener(v -> press(v, c));
        if (c == '0') {
            // Hold 0 for "+": at the start the international prefix, later just a 0.
            k.setOnLongClickListener(v -> {
                press(v, number.isEmpty() ? '+' : '0');
                return true;
            });
            longPressLabel(k, getString(R.string.dial_plus));
        }
        return k;
    }

    /**
     * The look of a pad key: the digit big and centred on a card. TalkBack
     * says the digit, "star", "hash".
     */
    private static android.widget.FrameLayout keyView(android.content.Context ctx, char c, int digitSp) {
        android.widget.FrameLayout k = new android.widget.FrameLayout(ctx);
        k.setBackground(Ui.ripple(ctx, R.color.press_dark, Ui.color(ctx, R.color.card),
                Ui.color(ctx, R.color.card_border), 20));
        k.setClickable(true);
        k.setFocusable(true);
        k.setSoundEffectsEnabled(false); // the key tone is the sound

        TextView digit = Ui.bold(ctx, String.valueOf(c), digitSp);
        digit.setGravity(Gravity.CENTER);
        digit.setIncludeFontPadding(false);
        digit.setMaxLines(1);
        // Its full size, or what a lowered key has room for.
        digit.setAutoSizeTextTypeUniformWithConfiguration(Ui.dp(ctx, 24), Math.max(Ui.dp(ctx, 25),
                Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, digitSp,
                        ctx.getResources().getDisplayMetrics()))), 1, TypedValue.COMPLEX_UNIT_PX);
        digit.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        k.addView(digit, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        if (c == '*') k.setContentDescription(ctx.getString(R.string.dial_star));
        else if (c == '#') k.setContentDescription(ctx.getString(R.string.dial_hash));
        else k.setContentDescription(String.valueOf(c));
        return k;
    }

    private void press(View v, char c) {
        String next = DialNumber.append(number, c);
        if (next.equals(number)) return; // full, or a + that is not allowed here
        // Keys always tick; with vibrate on touch the guard already did.
        if (!touch.vibrated()) v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        tone(c);
        number = next;
        update();
    }

    private void tone(char c) {
        if (tones == null) return;
        int t;
        if (c >= '0' && c <= '9') t = ToneGenerator.TONE_DTMF_0 + (c - '0');
        else if (c == '*') t = ToneGenerator.TONE_DTMF_S;
        else if (c == '#') t = ToneGenerator.TONE_DTMF_P;
        else t = ToneGenerator.TONE_DTMF_0; // + is typed on the 0 key
        try {
            tones.startTone(t, TONE_MS);
        } catch (RuntimeException ignored) {
            // A missing tone is not worth a crash.
        }
    }

    /** Reads every contact number off the main thread, then refreshes the hint. */
    private void loadBook() {
        if (!Contacts.canRead(this)) return;
        android.content.ContentResolver cr = getContentResolver();
        Automation.Home h = Contacts.home(this);
        Contacts.BACKGROUND.execute(() -> {
            java.util.List<DialMatch.Entry> list = new java.util.ArrayList<>();
            String[] cols = { android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER };
            try (android.database.Cursor c = cr.query(
                    android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI, cols, null, null, null)) {
                while (c != null && c.moveToNext()) {
                    String name = c.getString(0), n = c.getString(1);
                    if (name != null && n != null) list.add(new DialMatch.Entry(name, n));
                }
            } catch (RuntimeException ignored) {
                // no hint then; the pad works as before
            }
            Contacts.MAIN.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                book = list;
                home = h;
                showMatch();
            });
        });
    }

    /**
     * Whose number this is ("✓ Maria Schmidt"), or, once a few digits match only
     * one contact, "Maria Schmidt? 0171 2345678" - a tap fills in the rest.
     */
    private void showMatch() {
        if (match == null) return;
        DialMatch.Result r = DialMatch.match(book, number, home);
        if (r == null) {
            match.setVisibility(View.GONE);
            match.setOnClickListener(null);
            return;
        }
        match.setVisibility(View.VISIBLE);
        if (r.kind == DialMatch.Kind.EXACT) {
            // Only information, so it must not look like a button: plain green words.
            match.setText(getString(R.string.dial_match_exact, r.entry.name));
            match.setOnClickListener(null);
            match.setClickable(false);
            match.setBackground(null);
            match.setTextColor(Ui.color(this, R.color.green_text));
        } else {
            Button fresh = Ui.outlined(this, ""); // back to the button look after an exact match
            match.setBackground(fresh.getBackground());
            match.setTextColor(fresh.getTextColors());
            String full = DialNumber.clean(r.entry.number);
            match.setText(getString(R.string.dial_match_prefix, r.entry.name, r.entry.number));
            match.setOnClickListener(v -> {
                number = full;
                update();
            });
        }
    }

    /** Shows the number; Call and Delete are greyed out while there is nothing to use. */
    private void update() {
        display.setText(number);
        showMatch();
        display.setContentDescription(number.isEmpty() ? getString(R.string.dial_hint)
                : DialNumber.spoken(number, getString(R.string.dial_plus),
                        getString(R.string.dial_star), getString(R.string.dial_hash)));
        Ui.setEnabled(call, DialNumber.canCall(number), R.color.green);
        Ui.setEnabled(delete, !number.isEmpty(), R.color.blue);
        call.setCompoundDrawableTintList(ColorStateList.valueOf(call.getCurrentTextColor()));
        delete.setCompoundDrawableTintList(ColorStateList.valueOf(delete.getCurrentTextColor()));
    }

    /** A leading icon at the size of the button's text, tinted like the text (in update). */
    private static void icon(Button b, int res) {
        Drawable d = b.getContext().getDrawable(res);
        if (d == null) return;
        d = d.mutate();
        int size = Math.round(b.getTextSize() * 1.2f);
        d.setBounds(0, 0, size, size);
        b.setCompoundDrawablesRelative(d, null, null, null);
        b.setCompoundDrawablePadding(Ui.dp(b.getContext(), 10));
    }

    /** TalkBack says what holding the view does, instead of just "long press". */
    private static void longPressLabel(View v, CharSequence label) {
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                        AccessibilityNodeInfo.ACTION_LONG_CLICK, label));
            }
        });
    }
}
