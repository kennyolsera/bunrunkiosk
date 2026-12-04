package com.demo.kiosk;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;
import java.util.Random;

/**
 * Cashless payment simulator: card terminal (tap, or insert + PIN), QRIS and e-wallet push.
 * Every step can be driven to approve, decline, time out or cancel. No real money moves.
 */
public class PaymentSim {

    public static final String CARD = "Card";
    public static final String QRIS = "QRIS";
    public static final String EWALLET = "E-Wallet";

    public interface Result {
        /** approved=false with message=null means the operator cancelled. */
        void done(boolean approved, String method, String ref, String message);
    }

    private static final Random RND = new Random();

    private final BaseActivity a;
    private final String method;
    private final int amount;
    private final Result result;
    private final Handler h = new Handler(Looper.getMainLooper());
    private Dialog dialog;
    private LinearLayout body;
    private boolean finished;

    private PaymentSim(BaseActivity a, String method, int amount, Result result) {
        this.a = a;
        this.method = method;
        this.amount = amount;
        this.result = result;
    }

    public static void start(BaseActivity a, String method, int amount, Result result) {
        new PaymentSim(a, method, amount, result).show();
    }

    public static String newRef(String prefix) {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder b = new StringBuilder(prefix).append('-');
        for (int i = 0; i < 8; i++) b.append(chars.charAt(RND.nextInt(chars.length())));
        return b.toString();
    }

    private String title() {
        if (CARD.equals(method)) return "Card Payment";
        if (QRIS.equals(method)) return "QRIS Payment";
        return "E-Wallet Payment";
    }

    private String refPrefix() {
        if (CARD.equals(method)) return "CRD";
        if (QRIS.equals(method)) return "QRS";
        return "EWL";
    }

    private void show() {
        dialog = new Dialog(a, android.R.style.Theme_Material_Light_NoActionBar);
        dialog.setCancelable(false);

        LinearLayout panel = a.vertical();
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setBackground(a.rounded(BaseActivity.WHITE, 24));
        panel.setPadding(a.dp(24), a.dp(20), a.dp(24), a.dp(24));
        panel.addView(a.chip("Payment simulator: no real money moves", BaseActivity.SAND, BaseActivity.INK, 12), a.wrap());
        panel.addView(a.centered(title(), 22, BaseActivity.INK, true), a.top(BaseActivity.WRAP, 12));
        panel.addView(a.centered(BaseActivity.rp(amount), 36, BaseActivity.RED, true), a.wrap());
        body = a.vertical();
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.addView(body, a.top(BaseActivity.MATCH, 12));

        LinearLayout center = a.vertical();
        center.setGravity(Gravity.CENTER);
        center.setPadding(a.dp(16), a.dp(24), a.dp(16), a.dp(24));
        center.addView(panel, new LinearLayout.LayoutParams(Math.min(a.screenWidth() - a.dp(32), a.dp(460)), BaseActivity.WRAP));

        ScrollView sc = new ScrollView(a);
        sc.setFillViewport(true);
        sc.addView(center, new FrameLayout.LayoutParams(BaseActivity.MATCH, BaseActivity.WRAP));

        FrameLayout frame = new FrameLayout(a);
        frame.setBackgroundColor(0xB3000000);
        frame.addView(sc, new FrameLayout.LayoutParams(BaseActivity.MATCH, BaseActivity.MATCH));

        dialog.setContentView(frame);
        dialog.setOnDismissListener(d -> h.removeCallbacksAndMessages(null));
        a.showOverlay(dialog);
        begin();
    }

    private void begin() {
        if (CARD.equals(method)) cardWait();
        else if (QRIS.equals(method)) qris();
        else ewalletPhone();
    }

    // ---------------------------------------------------------------- card
    private void cardWait() {
        clear();
        status("Present card on the reader", BaseActivity.INK);
        TextView cd = note("");
        note("Simulate what the customer does:");
        button(a.solidButton("Tap card (contactless)", BaseActivity.BLUE, BaseActivity.WHITE, 16), 10)
                .setOnClickListener(v -> processing("Contactless payment…", null));
        button(a.solidButton("Insert card and enter PIN", BaseActivity.INK, BaseActivity.WHITE, 16), 10)
                .setOnClickListener(v -> pin());
        footer("Card declined by issuer");
        countdown(cd, 30, "Waiting for card… %ds", () -> declined("Card reader timed out"));
    }

    private void pin() {
        clear();
        status("Customer enters PIN", BaseActivity.INK);
        final StringBuilder pin = new StringBuilder();
        final TextView dots = a.centered(dots(0), 30, BaseActivity.INK, true);
        body.addView(dots, a.top(BaseActivity.MATCH, 8));
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "Delete", "0", "OK"};
        for (int r = 0; r < 4; r++) {
            LinearLayout row = a.horizontal();
            for (int c = 0; c < 3; c++) {
                final String k = keys[r * 3 + c];
                boolean ok = k.equals("OK");
                TextView b = a.solidButton(k, ok ? BaseActivity.GREEN : BaseActivity.SAND,
                        ok ? BaseActivity.WHITE : BaseActivity.INK, 22);
                b.setPadding(0, 0, 0, 0);
                b.setOnClickListener(v -> {
                    if (k.equals("OK")) {
                        if (pin.length() == 4) processing("Verifying PIN…", null);
                        else a.toast("Enter 4 digits");
                        return;
                    }
                    if (k.equals("Delete")) {
                        if (pin.length() > 0) pin.deleteCharAt(pin.length() - 1);
                    } else if (pin.length() < 4) {
                        pin.append(k);
                    }
                    dots.setText(dots(pin.length()));
                });
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, a.dp(58), 1);
                p.setMargins(a.dp(4), a.dp(4), a.dp(4), a.dp(4));
                row.addView(b, p);
            }
            body.addView(row, new LinearLayout.LayoutParams(BaseActivity.MATCH, BaseActivity.WRAP));
        }
        note("Any 4 digits work: this is a simulator.");
        footer("Incorrect PIN");
    }

    private static String dots(int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            if (i > 0) b.append(' ');
            b.append(i < n ? '●' : '○');
        }
        return b.toString();
    }

    // ---------------------------------------------------------------- QRIS
    private void qris() {
        clear();
        int size = Math.min(a.dp(240), (int) (a.screenWidth() * 0.55f));
        FakeQrView qr = new FakeQrView(a, amount + System.currentTimeMillis());
        qr.setBackground(a.rounded(BaseActivity.WHITE, 12));
        qr.setElevation(a.dp(3));
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(size, size);
        qp.topMargin = a.dp(4);
        body.addView(qr, qp);
        note("DEMO QR: not a real payment code");
        status("Customer scans with any QRIS app", BaseActivity.INK);
        TextView cd = note("");
        button(a.solidButton("Simulate: customer paid", BaseActivity.GREEN, BaseActivity.WHITE, 16), 12)
                .setOnClickListener(v -> processing("Confirming QRIS payment…", null));
        footer("Payment rejected by the customer's bank");
        countdown(cd, 60, "QR expires in %ds", () -> declined("QR code expired"));
    }

    // ---------------------------------------------------------------- e-wallet push
    private void ewalletPhone() {
        clear();
        status("Send a payment request to the customer's e-wallet", BaseActivity.INK);
        final EditText phone = new EditText(a);
        phone.setHint("Phone, e.g. 0812 3456 7890");
        phone.setInputType(InputType.TYPE_CLASS_PHONE);
        phone.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        body.addView(phone, a.top(BaseActivity.MATCH, 8));
        button(a.solidButton("Send Payment Request", BaseActivity.BLUE, BaseActivity.WHITE, 16), 10)
                .setOnClickListener(v -> {
                    String p = phone.getText().toString().replaceAll("[^0-9+]", "");
                    if (p.length() < 8) {
                        a.toast("Enter a valid phone number");
                        return;
                    }
                    ewalletWait(p);
                });
        TextView cancel = button(a.outlineButton("Cancel", BaseActivity.MUTED, 15), 10);
        cancel.setOnClickListener(v -> finish(false, method, null, null));
    }

    private void ewalletWait(String phone) {
        clear();
        status("Waiting for the customer to approve in their app", BaseActivity.INK);
        note("Request sent to ••••" + (phone.length() > 4 ? phone.substring(phone.length() - 4) : phone));
        TextView cd = note("");
        button(a.solidButton("Simulate: customer approves", BaseActivity.GREEN, BaseActivity.WHITE, 16), 12)
                .setOnClickListener(v -> processing("Completing e-wallet payment…", null));
        footer("Customer rejected the request");
        countdown(cd, 45, "Request expires in %ds", () -> declined("Payment request expired"));
    }

    // ---------------------------------------------------------------- outcomes
    private void processing(String text, final String declineReason) {
        clear();
        ProgressBar pb = new ProgressBar(a);
        pb.setIndeterminateTintList(ColorStateList.valueOf(BaseActivity.RED));
        body.addView(pb, new LinearLayout.LayoutParams(a.dp(56), a.dp(56)));
        status(text, BaseActivity.INK);
        note("Contacting bank…");
        h.postDelayed(() -> {
            if (declineReason != null) declined(declineReason);
            else approved();
        }, 2200);
    }

    private void approved() {
        clear();
        final String ref = newRef(refPrefix());
        TextView c = a.centered("✓", 52, BaseActivity.WHITE, true);
        c.setBackground(a.oval(BaseActivity.GREEN));
        body.addView(c, new LinearLayout.LayoutParams(a.dp(96), a.dp(96)));
        status("APPROVED", BaseActivity.GREEN);
        note("Reference " + ref);
        note(String.format(Locale.US, "Auth code %06d", RND.nextInt(1_000_000)));
        h.postDelayed(() -> finish(true, method, ref, "Approved"), 1800);
    }

    private void declined(final String reason) {
        clear();
        report(reason.contains("timed out") || reason.contains("expired") ? "TIMEOUT" : "DECLINED", reason);
        TextView c = a.centered("✕", 48, BaseActivity.WHITE, true);
        c.setBackground(a.oval(BaseActivity.RED));
        body.addView(c, new LinearLayout.LayoutParams(a.dp(96), a.dp(96)));
        status("DECLINED", BaseActivity.RED);
        note(reason);
        button(a.solidButton("Try Again", BaseActivity.RED, BaseActivity.WHITE, 16), 14).setOnClickListener(v -> begin());
        button(a.outlineButton("Use Another Method", BaseActivity.INK, 15), 10)
                .setOnClickListener(v -> finish(false, method, null, reason));
    }

    private void finish(boolean approved, String m, String ref, String message) {
        if (finished) return;
        finished = true;
        h.removeCallbacksAndMessages(null);
        if (!approved && message == null) report("CANCELLED", "Cancelled at the terminal");
        try {
            dialog.dismiss();
        } catch (RuntimeException ignored) {
        }
        result.done(approved, m, ref, message);
    }

    // ---------------------------------------------------------------- building blocks
    private void clear() {
        h.removeCallbacksAndMessages(null);
        body.removeAllViews();
    }

    private TextView status(String s, int color) {
        TextView t = a.centered(s, 20, color, true);
        body.addView(t, a.top(BaseActivity.MATCH, 10));
        return t;
    }

    private TextView note(String s) {
        TextView t = a.centered(s, 14, BaseActivity.MUTED, false);
        body.addView(t, a.top(BaseActivity.MATCH, 4));
        return t;
    }

    private TextView button(TextView b, int topDp) {
        body.addView(b, a.top(BaseActivity.MATCH, topDp));
        return b;
    }

    /** "Simulate decline" + "Cancel" row shown on every waiting step. */
    private void footer(final String declineReason) {
        LinearLayout row = a.horizontal();
        TextView decline = a.outlineButton("Simulate decline", BaseActivity.RED, 14);
        decline.setOnClickListener(v -> processing("Processing…", declineReason));
        TextView cancel = a.outlineButton("Cancel", BaseActivity.MUTED, 14);
        cancel.setOnClickListener(v -> finish(false, method, null, null));
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(0, BaseActivity.WRAP, 1);
        p1.rightMargin = a.dp(8);
        row.addView(decline, p1);
        row.addView(cancel, new LinearLayout.LayoutParams(0, BaseActivity.WRAP, 1));
        body.addView(row, a.top(BaseActivity.MATCH, 16));
    }

    private void countdown(final TextView label, int seconds, final String fmt, final Runnable onDone) {
        final int[] left = {seconds};
        Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (left[0] <= 0) {
                    onDone.run();
                    return;
                }
                label.setText(String.format(Locale.US, fmt, left[0]));
                left[0]--;
                h.postDelayed(this, 1000);
            }
        };
        tick.run();
    }

    /** Tells the server about payments that did not go through, for the payments report. */
    private void report(String outcome, String reason) {
        final org.json.JSONObject b = new org.json.JSONObject();
        try {
            b.put("method", method);
            b.put("amount", amount);
            b.put("outcome", outcome);
            b.put("reason", reason);
        } catch (org.json.JSONException ignored) {
            return;
        }
        App.get().sync().call(() -> Api.post("/api/payment-attempts", b), (r, error, code) -> { });
    }
}
