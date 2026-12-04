package com.demo.kiosk;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

/** First screen on a new device: connect it to the store server with a pairing code from the backoffice. */
public class SetupActivity extends BaseActivity {

    private EditText serverEt, codeEt;
    private TextView statusTv, connectBtn;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Api.paired()) {
            openRole();
            return;
        }
        build();
    }

    @Override
    protected boolean needsPairing() {
        return false;
    }

    private void build() {
        LinearLayout col = vertical();
        col.setPadding(dp(28), dp(28), dp(28), dp(28));
        col.setBackground(bordered(WHITE, LINE, 12));

        col.addView(tv("Connect this device to the store", 26, INK, true));
        col.addView(tv("In the backoffice on the store laptop, open Devices and choose “Pair a device”. "
                + "Enter the server address and the 6-digit code it shows.", 16, MUTED, false), top(MATCH, 8));

        serverEt = new EditText(this);
        serverEt.setHint("Server address, e.g. 192.168.1.20:8080");
        serverEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        serverEt.setSingleLine(true);
        serverEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        serverEt.setText(Api.server());
        col.addView(label("Server address"), top(MATCH, 22));
        col.addView(serverEt, new LinearLayout.LayoutParams(MATCH, WRAP));

        codeEt = new EditText(this);
        codeEt.setHint("6-digit pairing code");
        codeEt.setInputType(InputType.TYPE_CLASS_NUMBER);
        codeEt.setSingleLine(true);
        codeEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        codeEt.setFontFeatureSettings("tnum");
        col.addView(label("Pairing code"), top(MATCH, 14));
        col.addView(codeEt, new LinearLayout.LayoutParams(MATCH, WRAP));

        statusTv = tv("", 15, MUTED, false);
        col.addView(statusTv, top(MATCH, 10));

        connectBtn = solidButton("Connect", RED, WHITE, 18);
        connectBtn.setOnClickListener(v -> connect());
        col.addView(connectBtn, top(MATCH, 18));

        col.addView(tv("The device's role (kiosk, till, kitchen screen or order board) is chosen in the backoffice when the code is made.",
                13, MUTED, false), top(MATCH, 16));

        LinearLayout outer = vertical();
        outer.setGravity(Gravity.CENTER);
        outer.setPadding(dp(16), dp(32), dp(16), dp(32));
        outer.addView(col, new LinearLayout.LayoutParams(Math.min(screenWidth() - dp(32), dp(560)), WRAP));
        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(true);
        sc.setBackgroundColor(PAPER);
        sc.addView(outer, new FrameLayout.LayoutParams(MATCH, WRAP));
        setContentView(sc);
    }

    private TextView label(String s) {
        return tv(s, 14, INK, true);
    }

    private void connect() {
        if (busy) return;
        final String server = Api.normalize(serverEt.getText().toString());
        final String code = codeEt.getText().toString().trim();
        if (server.isEmpty()) {
            status("Enter the server address shown in the backoffice.", true);
            return;
        }
        if (!code.matches("\\d{6}")) {
            status("The pairing code has 6 digits.", true);
            return;
        }
        busy = true;
        connectBtn.setAlpha(0.5f);
        status("Connecting to " + server + "…", false);
        call(() -> {
            JSONObject b = new JSONObject();
            b.put("code", code);
            return Api.request(server, "POST", "/api/devices/pair", b);
        }, (r, error, errCode) -> {
            busy = false;
            connectBtn.setAlpha(1f);
            if (error != null) {
                status("OFFLINE".equals(errCode)
                        ? "Can't reach " + server + ". Check that this tablet is on the store Wi-Fi and the server is running."
                        : error, true);
                return;
            }
            JSONObject d = r.optJSONObject("device");
            Api.savePairing(server, r.optString("token"), d == null ? "" : d.optString("role"), d == null ? "" : d.optString("name"));
            sync().reset();
            sync().start();
            openRole();
        });
    }

    private void status(String s, boolean error) {
        statusTv.setText(s);
        statusTv.setTextColor(error ? RED : MUTED);
    }

    private void openRole() {
        Class<?> c;
        switch (Api.role()) {
            case "cashier":
                c = CashierActivity.class;
                break;
            case "kitchen":
                c = KitchenActivity.class;
                break;
            case "board":
                c = ReadyBoardActivity.class;
                break;
            default:
                c = KioskActivity.class;
                break;
        }
        Intent i = new Intent(this, c);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        finish();
    }
}
