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
import android.view.animation.Animation;
import android.view.animation.ScaleAnimation;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Shared look, immersive full-screen handling and small view helpers for every role screen. */
public abstract class BaseActivity extends Activity {

    // light palette (customer-facing / cashier)
    public static final int RED = 0xFFD32F2F;
    public static final int RED_DARK = 0xFFB71C1C;
    public static final int YELLOW = 0xFFFFB300;
    public static final int CREAM = 0xFFFFF8E7;
    public static final int SAND = 0xFFF3E6CC;
    public static final int INK = 0xFF2B2118;
    public static final int MUTED = 0xFF7A6A5A;
    public static final int LINE = 0xFFEADFCB;
    public static final int GREEN = 0xFF2E7D32;
    public static final int AMBER = 0xFFEF8F00;
    public static final int BLUE = 0xFF1565C0;
    public static final int WHITE = Color.WHITE;
    // dark palette (kitchen / ready board)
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

    public OrderStore store() {
        return App.get().store();
    }

    // ---------------------------------------------------------------- navigation
    public void exitToLauncher() {
        Intent i = new Intent(this, LauncherActivity.class);
        i.putExtra(LauncherActivity.EXTRA_STAY, true);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
        finish();
    }

    public void confirmExit() {
        ask("Leave this screen?", "Staff only: go back to the role menu.", "Role Menu", this::exitToLauncher);
    }

    // ---------------------------------------------------------------- dialogs
    /** Shows a dialog without bringing back the system bars. Only one tracked dialog at a time. */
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

    /** Full-screen overlay dialog (used by the payment simulator). Not tracked by dismissDialog(). */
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

    /** A rounded white dialog card; caller fills it and calls showImmersive. */
    public Dialog cardDialog(View content) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(content);
        if (d.getWindow() != null) d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        return d;
    }

    // ---------------------------------------------------------------- sizes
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

    // ---------------------------------------------------------------- layouts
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

    /** Label pill. Not clickable unless a click listener is set later. */
    public TextView chip(String s, int bg, int fg, float sp) {
        TextView t = tv(s, sp, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(bg, 50));
        t.setPadding(dp(12), dp(4), dp(12), dp(4));
        return t;
    }

    public TextView solidButton(String s, int bg, int fg, float sp) {
        TextView t = tv(s, sp, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(pressable(bg, 14));
        t.setPadding(dp(18), dp(14), dp(18), dp(14));
        t.setClickable(true);
        return t;
    }

    public TextView outlineButton(String s, int color, float sp) {
        TextView t = tv(s, sp, color, true);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setStroke(dp(2), color);
        g.setColor(Color.TRANSPARENT);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000), g, rounded(WHITE, 14)));
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), dp(10), dp(16), dp(10));
        t.setClickable(true);
        return t;
    }

    public TextView roundButton(String s, int color, int fill) {
        TextView t = tv(s, 22, color, true);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setStroke(dp(2), color);
        g.setColor(fill);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33D32F2F), g, oval(WHITE)));
        t.setClickable(true);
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

    public void pulse(View v) {
        ScaleAnimation a = new ScaleAnimation(1f, 1.08f, 1f, 1.08f,
                Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, 0.5f);
        a.setDuration(800);
        a.setRepeatMode(Animation.REVERSE);
        a.setRepeatCount(Animation.INFINITE);
        v.startAnimation(a);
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

    public static String ago(long t) {
        long s = Math.max(0, (System.currentTimeMillis() - t) / 1000);
        if (s < 60) return "just now";
        return (s / 60) + " min ago";
    }

    public static String mmss(long sinceMs) {
        long s = Math.max(0, (System.currentTimeMillis() - sinceMs) / 1000);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    public static String typeEmoji(String orderType) {
        return "Eat In".equals(orderType) ? "🍽️" : "🛍️";
    }
}
