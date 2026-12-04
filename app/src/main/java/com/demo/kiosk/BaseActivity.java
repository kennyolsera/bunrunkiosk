package com.demo.kiosk;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Shared look (see DESIGN.md), full-screen handling, sync wiring and small view helpers. */
public abstract class BaseActivity extends Activity implements Sync.Listener {

    // light: ink on paper, one accent
    public static final int INK = 0xFF1F1A17;
    public static final int MUTED = 0xFF5E554D;
    public static final int PAPER = 0xFFFAF7F2;
    public static final int LINE = 0xFFE4DCCF;
    public static final int SAND = 0xFFF1EADF;
    public static final int WHITE = Color.WHITE;
    public static final int RED = 0xFFC62828;      // accent: primary action and brand only
    public static final int RED_DARK = 0xFFA51F1F;
    public static final int YELLOW = 0xFFFFB300;   // kiosk brand second colour
    // status colours carry meaning only
    public static final int AMBER = 0xFFB26A00;
    public static final int BLUE = 0xFF1E5AA8;
    public static final int GREEN = 0xFF2E7D32;
    // dark: kitchen and order board
    public static final int DARK_BG = 0xFF14171C;
    public static final int DARK_CARD = 0xFF1F242C;
    public static final int DARK_LINE = 0xFF2E3440;
    public static final int DARK_TEXT = 0xFFE8EAED;
    public static final int DARK_MUTED = 0xFF9AA0A6;

    public static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    public static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    protected final Handler handler = new Handler(Looper.getMainLooper());
    private Dialog openDialog;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!needsPairing()) return;
        if (!Api.paired()) {
            goSetup();
            return;
        }
        sync().addListener(this);
        sync().start();
        onSyncChanged();
    }

    /** Role screens need a paired device; the setup screen itself does not. */
    protected boolean needsPairing() {
        return true;
    }

    @Override
    protected void onPause() {
        super.onPause();
        sync().removeListener(this);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars(getWindow());
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        dismissDialog();
        super.onDestroy();
    }

    @Override
    public final void onSyncChanged() {
        if (sync().unpaired()) {
            toast("This device was unpaired in the backoffice.");
            goSetup();
            return;
        }
        onSync();
    }

    /** Called on the main thread whenever orders, the catalog or the connection state change. */
    protected void onSync() {
    }

    @SuppressWarnings("deprecation")
    public static void hideSystemBars(Window w) {
        w.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    public Sync sync() {
        return App.get().sync();
    }

    public Catalog catalog() {
        return sync().catalog();
    }

    public String storeName() {
        Catalog c = catalog();
        return c == null || c.storeName.isEmpty() ? "Bun & Run" : c.storeName;
    }

    public void call(Sync.Task task, Sync.Callback cb) {
        sync().call(task, cb);
    }

    // ---------------------------------------------------------------- pairing and device menu
    public void goSetup() {
        Api.clearPairing();
        sync().reset();
        Intent i = new Intent(this, SetupActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        finish();
    }

    /** Staff-only menu behind a manager PIN. Opened by long-pressing the store name on any screen. */
    public void deviceMenu() {
        managerPin("Device settings", "A manager PIN is needed to change this device.", pin -> {
            String info = Api.deviceName() + " · " + Api.role() + "\nServer " + Api.server();
            AlertDialog d = new AlertDialog.Builder(this)
                    .setTitle("Device settings")
                    .setMessage(info)
                    .setNegativeButton("Close", null)
                    .setPositiveButton("Unpair this device", (di, w) ->
                            ask("Unpair this device?", "It stops working until it is paired again with a new code from the backoffice.",
                                    "Unpair", this::goSetup))
                    .create();
            showImmersive(d, -1);
        });
    }

    public interface PinOk {
        void ok(String pin);
    }

    /** Asks for a manager PIN, checks it with the server, then calls back with the PIN. */
    public void managerPin(String title, String message, final PinOk onApproved) {
        LinearLayout c = vertical();
        c.setBackground(rounded(WHITE, 12));
        c.setPadding(dp(24), dp(20), dp(24), dp(16));
        c.addView(tv(title, 20, INK, true));
        c.addView(tv(message, 15, MUTED, false), top(MATCH, 4));
        final TextView dots = centered(PinPad.dots(0), 30, INK, true);
        c.addView(dots, top(MATCH, 14));
        final TextView err = centered("", 14, RED, false);
        c.addView(err, top(MATCH, 4));
        final Dialog d = cardDialog(c);
        PinPad pad = new PinPad(this, dots, (pin, reset) -> {
            err.setText("Checking…");
            call(() -> {
                JSONObject b = new JSONObject();
                b.put("pin", pin);
                return Api.post("/api/device/verify-manager", b);
            }, (r, error, code) -> {
                if (error != null) {
                    err.setText(error);
                    reset.run();
                    return;
                }
                d.dismiss();
                onApproved.ok(pin);
            });
        });
        c.addView(pad.view, top(MATCH, 8));
        TextView cancel = outlineButton("Cancel", MUTED, 15);
        cancel.setOnClickListener(v -> d.dismiss());
        c.addView(cancel, top(MATCH, 12));
        showImmersive(d, Math.min(screenWidth() - dp(32), dp(380)));
    }

    // ---------------------------------------------------------------- staff sign-in (till and kitchen)
    public boolean staffSignedIn() {
        return !Api.staffToken().isEmpty();
    }

    /** Full-screen PIN sign-in for staff devices. Calls onSignedIn after a successful login. */
    public View staffLoginView(String heading, boolean dark, final Runnable onSignedIn) {
        int bg = dark ? DARK_BG : PAPER;
        int fg = dark ? DARK_TEXT : INK;
        int sub = dark ? DARK_MUTED : MUTED;
        LinearLayout col = vertical();
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView store = centered(storeName(), 18, sub, true);
        store.setOnLongClickListener(v -> {
            deviceMenu();
            return true;
        });
        col.addView(store, new LinearLayout.LayoutParams(MATCH, WRAP));
        col.addView(centered(heading, 28, fg, true), top(MATCH, 6));
        col.addView(centered("Enter your 4-digit PIN", 17, sub, false), top(MATCH, 4));
        final TextView dots = centered(PinPad.dots(0), 34, fg, true);
        col.addView(dots, top(MATCH, 18));
        final TextView err = centered("", 15, dark ? 0xFFFF8A80 : RED, false);
        col.addView(err, top(MATCH, 4));
        PinPad pad = new PinPad(this, dots, (pin, reset) -> {
            err.setText("");
            call(() -> {
                JSONObject b = new JSONObject();
                b.put("pin", pin);
                return Api.post("/api/staff/login", b);
            }, (r, error, code) -> {
                reset.run();
                if (error != null) {
                    err.setText(error);
                    return;
                }
                JSONObject s = r.optJSONObject("staff");
                Api.saveStaff(r.optString("token"), s == null ? "" : s.optString("name"), s == null ? "" : s.optString("role"));
                onSignedIn.run();
            });
        });
        col.addView(pad.view, top(MATCH, 12));
        col.addView(centered(Api.deviceName(), 13, sub, false), top(MATCH, 16));

        LinearLayout outer = vertical();
        outer.setGravity(Gravity.CENTER);
        outer.setBackgroundColor(bg);
        outer.setPadding(dp(16), dp(24), dp(16), dp(24));
        outer.addView(col, new LinearLayout.LayoutParams(Math.min(screenWidth() - dp(32), dp(380)), WRAP));
        android.widget.ScrollView sc = new android.widget.ScrollView(this);
        sc.setFillViewport(true);
        sc.setBackgroundColor(bg);
        sc.addView(outer, new android.widget.FrameLayout.LayoutParams(MATCH, WRAP));
        return sc;
    }

    /** Ends the staff session on the server and on this device. */
    public void signOut(final Runnable after) {
        call(() -> Api.post("/api/staff/logout", null), (r, error, code) -> {
            Api.clearStaff();
            after.run();
        });
    }

    /** True if the server said the staff session ended; clears it so the screen shows the PIN pad. */
    public boolean sessionEnded(String code) {
        if ("SIGNED_OUT".equals(code)) {
            Api.clearStaff();
            toast("Signed out. Enter your PIN to continue.");
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- dialogs
    public void showImmersive(Dialog d, int width) {
        dismissDialog();
        openDialog = d;
        Window w = d.getWindow();
        if (w != null) {
            w.setFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
        d.show();
        if (w != null) {
            hideSystemBars(w);
            w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            if (width > 0) w.setLayout(width, WRAP);
        }
    }

    /** Full-screen overlay dialog (payment simulator). Not tracked by dismissDialog(). */
    public void showOverlay(Dialog d) {
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
        d.show();
        if (w != null) {
            hideSystemBars(w);
            w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            w.setLayout(MATCH, MATCH);
        }
    }

    public void dismissDialog() {
        if (openDialog != null && openDialog.isShowing()) {
            try {
                openDialog.dismiss();
            } catch (RuntimeException ignored) {
            }
        }
        openDialog = null;
    }

    public void ask(String title, String message, String yes, final Runnable onYes) {
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("Cancel", null)
                .setPositiveButton(yes, (di, w) -> onYes.run())
                .create();
        showImmersive(d, -1);
    }

    public void info(String title, String message) {
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .create();
        showImmersive(d, -1);
    }

    public Dialog cardDialog(View content) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(content);
        if (d.getWindow() != null) d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        return d;
    }

    // ---------------------------------------------------------------- sizes and layouts
    public int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    public int screenWidth() {
        return getResources().getDisplayMetrics().widthPixels;
    }

    public float screenWidthDp() {
        DisplayMetrics m = getResources().getDisplayMetrics();
        return m.widthPixels / m.density;
    }

    public LinearLayout vertical() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public LinearLayout horizontal() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    public LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(WRAP, WRAP);
    }

    public LinearLayout.LayoutParams weight(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    public LinearLayout.LayoutParams top(int width, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, WRAP);
        p.topMargin = dp(topDp);
        return p;
    }

    public LinearLayout.LayoutParams bottom(int width, int bottomDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, WRAP);
        p.bottomMargin = dp(bottomDp);
        return p;
    }

    public LinearLayout.LayoutParams margins(int w, int h, int allDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(allDp), dp(allDp), dp(allDp), dp(allDp));
        return p;
    }

    // ---------------------------------------------------------------- widgets
    public TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setFontFeatureSettings("tnum");
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    public TextView centered(String s, float sp, int color, boolean bold) {
        TextView t = tv(s, sp, color, bold);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    public GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    /** Flat surface with a 1 dp line, the default panel look. */
    public GradientDrawable bordered(int fill, int stroke, float radiusDp) {
        GradientDrawable g = rounded(fill, radiusDp);
        g.setStroke(dp(1), stroke);
        return g;
    }

    public GradientDrawable topRounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        float r = dp(radiusDp);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return g;
    }

    public GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    public RippleDrawable pressable(int color, float radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(0x22000000), rounded(color, radiusDp), rounded(WHITE, radiusDp));
    }

    public RippleDrawable pressableBordered(int fill, int stroke, float radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(0x22000000), bordered(fill, stroke, radiusDp), rounded(WHITE, radiusDp));
    }

    /** Status label. Not clickable unless a click listener is set later. */
    public TextView chip(String s, int bg, int fg, float sp) {
        TextView t = tv(s, sp, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(bg, 50));
        t.setPadding(dp(10), dp(3), dp(10), dp(3));
        return t;
    }

    public TextView solidButton(String s, int bg, int fg, float sp) {
        TextView t = tv(s, sp, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(pressable(bg, 8));
        t.setPadding(dp(18), dp(14), dp(18), dp(14));
        t.setClickable(true);
        t.setMinHeight(dp(48));
        return t;
    }

    public TextView outlineButton(String s, int color, float sp) {
        TextView t = tv(s, sp, color, true);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(8));
        g.setStroke(dp(1), color);
        g.setColor(Color.TRANSPARENT);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000), g, rounded(WHITE, 8)));
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), dp(10), dp(16), dp(10));
        t.setClickable(true);
        t.setMinHeight(dp(44));
        return t;
    }

    public TextView roundButton(String s, int color, int fill) {
        TextView t = tv(s, 22, color, true);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setStroke(dp(1), color);
        g.setColor(fill);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000), g, oval(WHITE)));
        t.setClickable(true);
        t.setContentDescription(s.equals("+") ? "Add one" : "Remove one");
        return t;
    }

    public View divider(int color) {
        View v = new View(this);
        v.setBackgroundColor(color);
        return v;
    }

    public LinearLayout.LayoutParams dividerLp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, dp(1));
        p.setMargins(0, dp(10), 0, dp(10));
        return p;
    }

    public static int statusColor(String status) {
        switch (status) {
            case Order.AWAITING_PAYMENT:
                return AMBER;
            case Order.PREPARING:
                return BLUE;
            case Order.READY:
                return GREEN;
            case Order.CANCELLED:
                return RED;
            default:
                return MUTED;
        }
    }

    public void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- formatting
    public static String rp(int v) {
        return "Rp " + String.format(Locale.US, "%,d", v).replace(',', '.');
    }

    public static String itemCount(int n) {
        return n + (n == 1 ? " item" : " items");
    }

    public static String clock() {
        return new SimpleDateFormat("HH:mm", Locale.US).format(new Date());
    }

    public static String timeOf(long t) {
        return t <= 0 ? "–" : new SimpleDateFormat("HH:mm", Locale.US).format(new Date(t));
    }

    /** Minutes since a server timestamp. */
    public static long minutesSince(long serverMs) {
        return Math.max(0, (App.get().sync().now() - serverMs) / 60000);
    }

    /** m:ss since a server timestamp. */
    public static String mmss(long serverMs) {
        long s = Math.max(0, (App.get().sync().now() - serverMs) / 1000);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    public static String newRequestId() {
        return java.util.UUID.randomUUID().toString();
    }
}
