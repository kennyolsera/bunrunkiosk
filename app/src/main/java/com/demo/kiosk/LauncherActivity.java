package com.demo.kiosk;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

/** Role menu + store network setup. */
public class LauncherActivity extends BaseActivity {

    public static final String EXTRA_STAY = "stay";
    static final String ROLE_KIOSK = "kiosk";
    static final String ROLE_CASHIER = "cashier";
    static final String ROLE_KITCHEN = "kitchen";
    static final String ROLE_BOARD = "board";

    private CheckBox autoBox;
    private RadioGroup modeGroup;
    private int idStandalone, idHub, idClient;
    private LinearLayout hubBox, clientBox;
    private TextView hubInfo, statusTv, testTv, clearBtn;
    private EditText hostEt;

    private final Runnable statusTick = new Runnable() {
        @Override
        public void run() {
            if (statusTv != null) {
                statusTv.setText(App.get().networkLabel());
                statusTv.setTextColor(App.get().networkOk() ? GREEN : RED);
            }
            handler.postDelayed(this, 2000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        build();
        if (savedInstanceState == null && !getIntent().getBooleanExtra(EXTRA_STAY, false)) {
            String auto = App.get().prefs().getString("autoRole", "");
            if (!auto.isEmpty()) openRole(auto, false);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(statusTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(statusTick);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        build();
    }

    private void build() {
        LinearLayout col = vertical();
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        col.addView(centered("🍔", 64, INK, false), wrap());
        col.addView(centered("Bun & Run", 36, RED, true), wrap());
        col.addView(centered("RESTAURANT SUITE · DEMO", 14, MUTED, true), wrap());
        col.addView(centered("One app, four roles. Choose what this device should be.", 16, INK, false), top(MATCH, 10));

        boolean twoCols = screenWidthDp() >= 520;
        String[][] roles = {
                {"🖐️", "Self-Order Kiosk", "Customers order and pay by card or QRIS, or choose to pay at the counter", ROLE_KIOSK},
                {"🧾", "Cashier (POS)", "Counter orders, cash and cashless payments, kiosk payments, hand-over", ROLE_CASHIER},
                {"🍳", "Kitchen Display", "Cooks see paid orders, tick items off and bump them when ready", ROLE_KITCHEN},
                {"📺", "Order Ready Board", "Customers watch for their number to turn green", ROLE_BOARD},
        };
        LinearLayout row = null;
        for (int i = 0; i < roles.length; i++) {
            if (!twoCols || i % 2 == 0) {
                row = horizontal();
                col.addView(row, top(MATCH, i == 0 ? 20 : 0));
            }
            LinearLayout.LayoutParams p = margins(0, MATCH, 6);
            p.weight = 1;
            row.addView(roleTile(roles[i][0], roles[i][1], roles[i][2], roles[i][3]), p);
        }

        final SharedPreferences prefs = App.get().prefs();
        autoBox = new CheckBox(this);
        autoBox.setText("Open the chosen role automatically when the app starts (for dedicated devices)");
        autoBox.setTextColor(INK);
        autoBox.setButtonTintList(ColorStateList.valueOf(RED));
        autoBox.setChecked(!prefs.getString("autoRole", "").isEmpty());
        autoBox.setOnCheckedChangeListener((b, checked) -> {
            if (!checked) prefs.edit().remove("autoRole").apply();
        });
        col.addView(autoBox, top(MATCH, 8));

        // ---- network
        col.addView(tv("Store network", 22, INK, true), top(MATCH, 28));
        col.addView(tv("Orders must be shared between the kiosk, cashier, kitchen and board.", 14, MUTED, false), top(MATCH, 2));

        LinearLayout net = vertical();
        net.setBackground(rounded(WHITE, 18));
        net.setPadding(dp(16), dp(10), dp(16), dp(16));

        modeGroup = new RadioGroup(this);
        idStandalone = View.generateViewId();
        idHub = View.generateViewId();
        idClient = View.generateViewId();
        modeGroup.addView(radio(idStandalone, "This device only",
                "All roles share orders on this one device. Switch roles from this menu. Good for a quick demo."));
        modeGroup.addView(radio(idHub, "This device is the store hub",
                "Keeps the orders. Other devices on the same Wi-Fi connect to it. Best on the kitchen or board device."));
        modeGroup.addView(radio(idClient, "Connect to a hub",
                "Use the orders kept on another device in the store."));
        net.addView(modeGroup, new LinearLayout.LayoutParams(MATCH, WRAP));

        hubBox = vertical();
        hubBox.setBackground(rounded(SAND, 12));
        hubBox.setPadding(dp(14), dp(12), dp(14), dp(12));
        hubInfo = tv("", 15, INK, false);
        hubInfo.setTextIsSelectable(true);
        hubBox.addView(hubInfo);
        net.addView(hubBox, top(MATCH, 8));

        clientBox = vertical();
        hostEt = new EditText(this);
        hostEt.setHint("Hub IP address, e.g. 192.168.1.20");
        hostEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        hostEt.setSingleLine(true);
        hostEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        hostEt.setText(App.get().hubHost());
        clientBox.addView(hostEt, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout cbtn = horizontal();
        TextView save = solidButton("Save & Connect", RED, WHITE, 16);
        save.setOnClickListener(v -> {
            String h = hostEt.getText().toString().trim();
            if (h.isEmpty()) {
                toast("Enter the hub's IP address");
                return;
            }
            App.get().setNetwork(App.MODE_CLIENT, h);
            testTv.setText("Saved. Connecting to " + RemoteStore.normalize(h) + "…");
        });
        cbtn.addView(save, new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView test = outlineButton("Test", INK, 16);
        test.setOnClickListener(v -> testHub(hostEt.getText().toString()));
        LinearLayout.LayoutParams tp = wrap();
        tp.leftMargin = dp(10);
        cbtn.addView(test, tp);
        clientBox.addView(cbtn, top(MATCH, 8));
        testTv = tv("", 14, MUTED, false);
        clientBox.addView(testTv, top(MATCH, 6));
        net.addView(clientBox, top(MATCH, 8));

        statusTv = tv(App.get().networkLabel(), 15, GREEN, true);
        net.addView(statusTv, top(MATCH, 12));

        clearBtn = outlineButton("Clear all orders on this device", RED, 14);
        clearBtn.setOnClickListener(v -> ask("Clear all orders?", "Every order kept on this device is deleted and numbering restarts at 101.",
                "Clear", () -> {
                    App.get().localStore().clearAll();
                    toast("All orders cleared");
                }));
        net.addView(clearBtn, top(WRAP, 12));
        col.addView(net, top(MATCH, 10));

        String mode = App.get().mode();
        modeGroup.check(App.MODE_HUB.equals(mode) ? idHub : App.MODE_CLIENT.equals(mode) ? idClient : idStandalone);
        modeGroup.setOnCheckedChangeListener((g, id) -> {
            if (id == idStandalone) App.get().setNetwork(App.MODE_STANDALONE, App.get().hubHost());
            else if (id == idHub) App.get().setNetwork(App.MODE_HUB, App.get().hubHost());
            updateNetworkViews();
        });
        updateNetworkViews();

        // ---- how-to
        col.addView(tv("Typical store setup", 18, INK, true), top(MATCH, 24));
        col.addView(tv("1. Kitchen tablet: choose “This device is the store hub”, then open Kitchen Display.\n"
                + "2. Kiosk, cashier and board devices: choose “Connect to a hub” and enter the hub IP shown above.\n"
                + "3. A smart TV can also show the board in its browser: open http://HUB-IP:8686/\n"
                + "4. Leave a role: long-press the logo (kiosk, board) or tap Exit (cashier, kitchen).",
                14, MUTED, false), top(MATCH, 4));
        col.addView(centered("Demo app: no real orders or payments.", 12, MUTED, false), top(MATCH, 20));

        ScrollView sc = new ScrollView(this);
        sc.setBackgroundColor(CREAM);
        LinearLayout outer = vertical();
        outer.setGravity(Gravity.CENTER_HORIZONTAL);
        outer.setPadding(dp(16), dp(28), dp(16), dp(28));
        outer.addView(col, new LinearLayout.LayoutParams(Math.min(screenWidth() - dp(32), dp(760)), WRAP));
        sc.addView(outer, new FrameLayout.LayoutParams(MATCH, WRAP));
        setContentView(sc);
    }

    private View roleTile(String emoji, String title, String sub, final String role) {
        LinearLayout t = vertical();
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setBackground(pressable(WHITE, 20));
        t.setElevation(dp(3));
        t.setPadding(dp(16), dp(18), dp(16), dp(18));
        t.addView(centered(emoji, 44, INK, false), wrap());
        t.addView(centered(title, 19, INK, true), top(MATCH, 4));
        t.addView(centered(sub, 13, MUTED, false), top(MATCH, 4));
        t.setOnClickListener(v -> openRole(role, true));
        return t;
    }

    private RadioButton radio(int id, String title, String sub) {
        RadioButton rb = new RadioButton(this);
        rb.setId(id);
        rb.setText(title + "\n" + sub);
        rb.setTextColor(INK);
        rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        rb.setButtonTintList(ColorStateList.valueOf(RED));
        rb.setPadding(dp(8), dp(10), dp(8), dp(10));
        return rb;
    }

    private void updateNetworkViews() {
        int id = modeGroup.getCheckedRadioButtonId();
        hubBox.setVisibility(id == idHub ? View.VISIBLE : View.GONE);
        clientBox.setVisibility(id == idClient ? View.VISIBLE : View.GONE);
        clearBtn.setVisibility(id == idClient ? View.GONE : View.VISIBLE);
        String ip = App.localIp();
        hubInfo.setText("Hub address for other devices:  " + ip
                + "\nTV / browser order board:  http://" + ip + ":" + HubServer.PORT + "/"
                + "\nKeep this app open on this device while the store is running.");
        statusTv.setText(App.get().networkLabel());
    }

    private void testHub(final String host) {
        final String norm = RemoteStore.normalize(host);
        if (norm.isEmpty()) {
            toast("Enter the hub's IP address");
            return;
        }
        testTv.setText("Testing " + norm + "…");
        new Thread(() -> {
            String res;
            try {
                RemoteStore.http("http://" + norm, "GET", "/api/ping", null);
                res = "✓ Hub found at " + norm + ". Tap Save & Connect.";
            } catch (Exception e) {
                res = "✕ Can't reach " + norm + " (" + e.getMessage() + "). Same Wi-Fi? Is the hub app open?";
            }
            final String r = res;
            runOnUiThread(() -> testTv.setText(r));
        }).start();
    }

    private void openRole(String role, boolean fromUser) {
        if (fromUser) {
            SharedPreferences.Editor e = App.get().prefs().edit();
            if (autoBox != null && autoBox.isChecked()) e.putString("autoRole", role);
            else e.remove("autoRole");
            e.apply();
        }
        Class<?> c;
        switch (role) {
            case ROLE_CASHIER:
                c = CashierActivity.class;
                break;
            case ROLE_KITCHEN:
                c = KitchenActivity.class;
                break;
            case ROLE_BOARD:
                c = ReadyBoardActivity.class;
                break;
            default:
                c = KioskActivity.class;
                break;
        }
        startActivity(new Intent(this, c));
    }
}
