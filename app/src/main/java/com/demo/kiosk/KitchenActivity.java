package com.demo.kiosk;

import android.app.AlertDialog;
import android.content.res.Configuration;
import android.graphics.Paint;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Kitchen display: paid orders as tickets, oldest first, coloured by age. Tap items to tick them off, bump when done. */
public class KitchenActivity extends BaseActivity {

    private static final class Ticket {
        final long since;
        final LinearLayout head;
        final TextView elapsed;

        Ticket(long since, LinearLayout head, TextView elapsed) {
            this.since = since;
            this.head = head;
            this.elapsed = elapsed;
        }
    }

    private FrameLayout root;
    private LinearLayout grid;
    private TextView countTv, statusTv, clockTv;
    private boolean signedInView;
    private final Set<Integer> seen = new HashSet<>();
    private final Set<String> doneLines = new HashSet<>();
    private final List<Ticket> tickets = new ArrayList<>();
    private boolean firstLoad = true;
    private ToneGenerator tone;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            Catalog c = catalog();
            for (Ticket t : tickets) {
                t.elapsed.setText(mmss(t.since));
                t.head.setBackground(topRounded(ageColor((sync().now() - t.since) / 1000, c), 10));
            }
            if (clockTv != null) clockTv.setText(clock());
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            tone = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90);
        } catch (RuntimeException e) {
            tone = null;
        }
        root = new FrameLayout(this);
        root.setBackgroundColor(DARK_BG);
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(tick);
    }

    @Override
    protected void onDestroy() {
        if (tone != null) tone.release();
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        signedInView = false;
        onSync();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (staffSignedIn()) ask("Sign out?", "The kitchen screen will ask for a PIN.", "Sign out", () -> signOut(this::showLogin));
        else deviceMenu();
    }

    @Override
    protected void onSync() {
        if (!staffSignedIn()) {
            if (signedInView || root.getChildCount() == 0) showLogin();
            return;
        }
        if (!signedInView) buildPage();
        renderTickets();
    }

    private void showLogin() {
        signedInView = false;
        tickets.clear();
        root.removeAllViews();
        root.addView(staffLoginView("Kitchen screen", true, this::onSync), new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    private void buildPage() {
        signedInView = true;
        LinearLayout page = vertical();
        page.setBackgroundColor(DARK_BG);

        LinearLayout bar = horizontal();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(DARK_CARD);
        bar.setPadding(dp(16), 0, dp(10), 0);
        TextView title = tv("Kitchen", 22, DARK_TEXT, true);
        title.setOnLongClickListener(v -> {
            deviceMenu();
            return true;
        });
        bar.addView(title, wrap());
        countTv = tv("", 16, DARK_TEXT, false);
        countTv.setPadding(dp(16), 0, 0, 0);
        bar.addView(countTv, wrap());
        statusTv = tv("", 14, DARK_MUTED, false);
        statusTv.setSingleLine(true);
        statusTv.setEllipsize(TextUtils.TruncateAt.END);
        statusTv.setPadding(dp(16), 0, dp(8), 0);
        bar.addView(statusTv, new LinearLayout.LayoutParams(0, WRAP, 1));
        clockTv = tv(clock(), 20, DARK_TEXT, true);
        bar.addView(clockTv, wrap());
        TextView recall = outlineButton("Recall", DARK_TEXT, 15);
        recall.setOnClickListener(v -> recall());
        LinearLayout.LayoutParams rp = wrap();
        rp.leftMargin = dp(12);
        bar.addView(recall, rp);
        TextView out = outlineButton("Sign out", DARK_MUTED, 15);
        out.setOnClickListener(v -> signOut(this::showLogin));
        LinearLayout.LayoutParams op = wrap();
        op.leftMargin = dp(8);
        bar.addView(out, op);
        page.addView(bar, new LinearLayout.LayoutParams(MATCH, dp(64)));

        ScrollView sc = new ScrollView(this);
        grid = vertical();
        grid.setPadding(dp(8), dp(8), dp(8), dp(8));
        sc.addView(grid, new FrameLayout.LayoutParams(MATCH, WRAP));
        page.addView(sc, new LinearLayout.LayoutParams(MATCH, 0, 1));

        TextView hint = centered("Tap an item to tick it off. Bump sends the order to the ready screen; Recall brings it back.",
                14, DARK_MUTED, false);
        hint.setPadding(dp(8), dp(8), dp(8), dp(8));
        page.addView(hint, new LinearLayout.LayoutParams(MATCH, WRAP));
        root.removeAllViews();
        root.addView(page, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    private void renderTickets() {
        List<Order> open = new ArrayList<>();
        for (Order o : sync().orders()) if (Order.PREPARING.equals(o.status)) open.add(o);
        Collections.sort(open, (a, b) -> Long.compare(a.kitchenSince(), b.kitchenSince()));

        boolean fresh = false;
        for (Order o : open) {
            if (seen.add(o.id) && !firstLoad) fresh = true;
        }
        if (!open.isEmpty() || sync().online()) firstLoad = false;
        if (fresh && tone != null) tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 400);

        countTv.setText(open.size() == 1 ? "1 order to make" : open.size() + " orders to make");
        statusTv.setText(sync().online() ? Api.staffName() : "Offline: reconnecting to the store server");
        statusTv.setTextColor(sync().online() ? DARK_MUTED : YELLOW);
        grid.removeAllViews();
        tickets.clear();

        if (open.isEmpty()) {
            LinearLayout e = vertical();
            e.setGravity(Gravity.CENTER_HORIZONTAL);
            e.setPadding(dp(16), dp(96), dp(16), dp(16));
            e.addView(centered("All caught up", 30, DARK_TEXT, true), new LinearLayout.LayoutParams(MATCH, WRAP));
            e.addView(centered("New paid orders from the kiosk and the counter appear here with a beep.", 17, DARK_MUTED, false), top(MATCH, 8));
            grid.addView(e, new LinearLayout.LayoutParams(MATCH, WRAP));
            return;
        }

        int cols = Math.max(1, (int) (screenWidthDp() / 260));
        LinearLayout row = null;
        for (int i = 0; i < open.size(); i++) {
            if (i % cols == 0) {
                row = horizontal();
                grid.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
            }
            LinearLayout.LayoutParams p = margins(0, MATCH, 6);
            p.weight = 1;
            row.addView(ticket(open.get(i)), p);
        }
        int rem = open.size() % cols;
        if (row != null && rem != 0) {
            for (int k = rem; k < cols; k++) {
                LinearLayout.LayoutParams p = margins(0, 1, 6);
                p.weight = 1;
                row.addView(new View(this), p);
            }
        }
    }

    private View ticket(final Order o) {
        LinearLayout t = vertical();
        t.setBackground(rounded(DARK_CARD, 10));

        LinearLayout head = horizontal();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(12), dp(10), dp(12), dp(10));
        long since = o.kitchenSince();
        head.setBackground(topRounded(ageColor((sync().now() - since) / 1000, catalog()), 10));
        head.addView(tv(o.number, 30, WHITE, true), wrap());
        LinearLayout meta = vertical();
        meta.setPadding(dp(12), 0, dp(6), 0);
        meta.addView(tv(o.orderType.equals("Eat In") ? "Eat in" : "Take away", 15, WHITE, true));
        meta.addView(tv("KIOSK".equals(o.source) ? "Kiosk" : "Counter", 13, 0xDDFFFFFF, false));
        head.addView(meta, new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView elapsed = tv(mmss(since), 22, WHITE, true);
        head.addView(elapsed, wrap());
        t.addView(head, new LinearLayout.LayoutParams(MATCH, WRAP));
        tickets.add(new Ticket(since, head, elapsed));

        LinearLayout body = vertical();
        body.setPadding(dp(12), dp(6), dp(12), dp(6));
        for (int i = 0; i < o.lines.size(); i++) {
            final Order.Line l = o.lines.get(i);
            final String key = o.id + ":" + l.id;
            final LinearLayout item = vertical();
            item.setPadding(dp(4), dp(10), dp(4), dp(10));
            final TextView name = tv(l.qty + " × " + l.name, 19, DARK_TEXT, true);
            item.addView(name);
            final TextView opt = l.option.isEmpty() ? null : tv(l.option, 15, DARK_MUTED, false);
            if (opt != null) item.addView(opt);
            styleLine(name, opt, item, doneLines.contains(key));
            item.setOnClickListener(v -> {
                boolean done = !doneLines.remove(key);
                if (done) doneLines.add(key);
                styleLine(name, opt, item, done);
            });
            body.addView(item, new LinearLayout.LayoutParams(MATCH, WRAP));
            if (i < o.lines.size() - 1) body.addView(divider(DARK_LINE), new LinearLayout.LayoutParams(MATCH, dp(1)));
        }
        t.addView(body, new LinearLayout.LayoutParams(MATCH, 0, 1));

        TextView bump = solidButton("Bump: ready", GREEN, WHITE, 18);
        bump.setOnClickListener(v -> {
            v.setEnabled(false);
            v.setAlpha(0.5f);
            setStatus(o, Order.READY, () -> {
                v.setEnabled(true);
                v.setAlpha(1f);
            });
        });
        t.addView(bump, margins(MATCH, WRAP, 10));
        return t;
    }

    private void setStatus(Order o, String status, final Runnable onFail) {
        final int id = o.id;
        call(() -> {
            JSONObject b = new JSONObject();
            b.put("status", status);
            return Api.post("/api/orders/" + id + "/status", b);
        }, (r, error, code) -> {
            if (error == null) return;
            if (sessionEnded(code)) {
                showLogin();
                return;
            }
            toast(error);
            if (onFail != null) onFail.run();
        });
    }

    private void styleLine(TextView name, TextView opt, View item, boolean done) {
        int flags = done ? name.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG : name.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG;
        name.setPaintFlags(flags);
        if (opt != null) opt.setPaintFlags(flags);
        item.setAlpha(done ? 0.4f : 1f);
    }

    private static int ageColor(long sec, Catalog c) {
        int warn = c == null ? 4 : c.warnMinutes;
        int late = c == null ? 8 : c.lateMinutes;
        if (sec >= late * 60L) return RED;
        if (sec >= warn * 60L) return AMBER;
        return GREEN;
    }

    private void recall() {
        final List<Order> ready = new ArrayList<>();
        for (Order o : sync().orders()) if (Order.READY.equals(o.status)) ready.add(o);
        Collections.sort(ready, (a, b) -> Long.compare(b.readyAt, a.readyAt));
        if (ready.isEmpty()) {
            toast("Nothing to recall: no orders are on the ready screen");
            return;
        }
        int n = Math.min(8, ready.size());
        String[] labels = new String[n];
        for (int i = 0; i < n; i++) {
            Order o = ready.get(i);
            labels[i] = "Order " + o.number + "  ·  " + itemCount(o.itemCount()) + "  ·  ready " + minutesSince(o.readyAt) + " min ago";
        }
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("Bring an order back to the kitchen")
                .setItems(labels, (di, which) -> setStatus(ready.get(which), Order.PREPARING, null))
                .setNegativeButton("Cancel", null)
                .create();
        showImmersive(d, -1);
    }
}
