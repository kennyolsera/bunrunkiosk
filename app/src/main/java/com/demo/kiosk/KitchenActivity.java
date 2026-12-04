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

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Kitchen display (KDS): paid orders as tickets, oldest first, with age colours. Tap items to tick, BUMP when ready. */
public class KitchenActivity extends BaseActivity implements OrderStore.Listener {

    private static final long WARN_SEC = 240;   // amber after 4 min
    private static final long LATE_SEC = 480;   // red after 8 min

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

    private OrderStore store;
    private List<Order> orders = new ArrayList<>();
    private LinearLayout grid;
    private TextView countTv, netTv, clockTv;
    private final Set<String> seen = new HashSet<>();
    private final Set<String> doneLines = new HashSet<>();
    private final List<Ticket> tickets = new ArrayList<>();
    private boolean firstLoad = true;
    private ToneGenerator tone;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            for (Ticket t : tickets) {
                long sec = Math.max(0, (System.currentTimeMillis() - t.since) / 1000);
                t.elapsed.setText(mmss(t.since));
                t.head.setBackground(topRounded(ageColor(sec), 14));
            }
            clockTv.setText(clock());
            netTv.setText(App.get().networkLabel());
            netTv.setTextColor(App.get().networkOk() ? DARK_MUTED : YELLOW);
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
        buildPage();
    }

    @Override
    protected void onResume() {
        super.onResume();
        store = store();
        store.addListener(this);
        orders = store.snapshot();
        renderTickets();
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (store != null) store.removeListener(this);
        handler.removeCallbacks(tick);
    }

    @Override
    protected void onDestroy() {
        if (tone != null) tone.release();
        super.onDestroy();
    }

    @Override
    public void onOrdersChanged() {
        orders = store.snapshot();
        renderTickets();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        buildPage();
        renderTickets();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        confirmExit();
    }

    private void buildPage() {
        LinearLayout page = vertical();
        page.setBackgroundColor(DARK_BG);

        LinearLayout bar = horizontal();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(DARK_CARD);
        bar.setPadding(dp(16), 0, dp(10), 0);
        bar.addView(tv("🍳 Kitchen", 22, DARK_TEXT, true), wrap());
        countTv = chip("0 open", BLUE, WHITE, 14);
        LinearLayout.LayoutParams cp = wrap();
        cp.leftMargin = dp(12);
        bar.addView(countTv, cp);
        netTv = tv("", 13, DARK_MUTED, false);
        netTv.setSingleLine(true);
        netTv.setEllipsize(TextUtils.TruncateAt.END);
        netTv.setPadding(dp(14), 0, dp(8), 0);
        bar.addView(netTv, new LinearLayout.LayoutParams(0, WRAP, 1));
        clockTv = tv(clock(), 20, DARK_TEXT, true);
        bar.addView(clockTv, wrap());
        TextView recall = outlineButton("Recall", DARK_TEXT, 14);
        recall.setPadding(dp(12), dp(6), dp(12), dp(6));
        recall.setOnClickListener(v -> recall());
        LinearLayout.LayoutParams rp = wrap();
        rp.leftMargin = dp(12);
        bar.addView(recall, rp);
        TextView exit = outlineButton("Exit", DARK_MUTED, 14);
        exit.setPadding(dp(12), dp(6), dp(12), dp(6));
        exit.setOnClickListener(v -> confirmExit());
        LinearLayout.LayoutParams xp = wrap();
        xp.leftMargin = dp(8);
        bar.addView(exit, xp);
        page.addView(bar, new LinearLayout.LayoutParams(MATCH, dp(60)));

        ScrollView sc = new ScrollView(this);
        grid = vertical();
        grid.setPadding(dp(8), dp(8), dp(8), dp(8));
        sc.addView(grid, new FrameLayout.LayoutParams(MATCH, WRAP));
        page.addView(sc, new LinearLayout.LayoutParams(MATCH, 0, 1));

        TextView hint = centered("Tap an item to tick it off  ·  BUMP sends the order to the Ready board  ·  Recall brings it back",
                13, DARK_MUTED, false);
        hint.setPadding(dp(8), dp(8), dp(8), dp(8));
        page.addView(hint, new LinearLayout.LayoutParams(MATCH, WRAP));
        setContentView(page);
    }

    private void renderTickets() {
        List<Order> open = new ArrayList<>();
        for (Order o : orders) if (Order.PREPARING.equals(o.status)) open.add(o);
        Collections.sort(open, (a, b) -> Long.compare(a.kitchenSince(), b.kitchenSince()));

        boolean fresh = false;
        for (Order o : open) {
            if (seen.add(o.id) && !firstLoad) fresh = true;
        }
        firstLoad = false;
        if (fresh && tone != null) tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 400);

        countTv.setText(open.size() + " open");
        grid.removeAllViews();
        tickets.clear();

        if (open.isEmpty()) {
            LinearLayout e = vertical();
            e.setGravity(Gravity.CENTER_HORIZONTAL);
            e.setPadding(dp(16), dp(80), dp(16), dp(16));
            e.addView(centered("👌", 64, DARK_TEXT, false), wrap());
            e.addView(centered("All caught up", 28, DARK_TEXT, true), top(MATCH, 8));
            e.addView(centered("Paid orders from the kiosk and the counter appear here.", 16, DARK_MUTED, false), top(MATCH, 6));
            grid.addView(e, new LinearLayout.LayoutParams(MATCH, WRAP));
            return;
        }

        int cols = Math.max(1, (int) (screenWidthDp() / 250));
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
        t.setBackground(rounded(DARK_CARD, 14));

        LinearLayout head = horizontal();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(12), dp(10), dp(12), dp(10));
        long since = o.kitchenSince();
        head.setBackground(topRounded(ageColor((System.currentTimeMillis() - since) / 1000), 14));
        head.addView(tv(o.number, 28, WHITE, true), wrap());
        LinearLayout meta = vertical();
        meta.setPadding(dp(10), 0, dp(6), 0);
        meta.addView(tv(typeEmoji(o.orderType) + " " + o.orderType, 13, WHITE, true));
        meta.addView(tv(Order.sourceLabel(o.source), 12, 0xDDFFFFFF, false));
        head.addView(meta, new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView elapsed = tv(mmss(since), 20, WHITE, true);
        head.addView(elapsed, wrap());
        t.addView(head, new LinearLayout.LayoutParams(MATCH, WRAP));
        tickets.add(new Ticket(since, head, elapsed));

        LinearLayout body = vertical();
        body.setPadding(dp(12), dp(8), dp(12), dp(8));
        for (int i = 0; i < o.lines.size(); i++) {
            final Order.Line l = o.lines.get(i);
            final String key = o.id + ":" + i;
            final LinearLayout item = vertical();
            item.setPadding(dp(4), dp(8), dp(4), dp(8));
            final TextView name = tv(l.qty + " × " + l.name, 18, DARK_TEXT, true);
            item.addView(name);
            final TextView opt = l.option != null ? tv(l.option, 14, DARK_MUTED, false) : null;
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

        TextView bump = solidButton("BUMP  ✓  READY", GREEN, WHITE, 17);
        bump.setOnClickListener(v -> {
            v.setEnabled(false);
            v.setAlpha(0.5f);
            store().update(o.id, Order.READY, null, null, (r, err) -> {
                if (r == null) {
                    toast(err);
                    v.setEnabled(true);
                    v.setAlpha(1f);
                }
            });
        });
        t.addView(bump, margins(MATCH, WRAP, 10));
        return t;
    }

    private void styleLine(TextView name, TextView opt, View item, boolean done) {
        int flags = done ? name.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG : name.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG;
        name.setPaintFlags(flags);
        if (opt != null) opt.setPaintFlags(flags);
        item.setAlpha(done ? 0.4f : 1f);
    }

    private static int ageColor(long sec) {
        if (sec >= LATE_SEC) return RED;
        if (sec >= WARN_SEC) return AMBER;
        return GREEN;
    }

    private void recall() {
        final List<Order> ready = new ArrayList<>();
        for (Order o : orders) if (Order.READY.equals(o.status)) ready.add(o);
        Collections.sort(ready, (a, b) -> Long.compare(b.readyAt, a.readyAt));
        if (ready.isEmpty()) {
            toast("Nothing to recall: no orders are waiting on the Ready board");
            return;
        }
        int n = Math.min(8, ready.size());
        String[] labels = new String[n];
        for (int i = 0; i < n; i++) {
            Order o = ready.get(i);
            labels[i] = "Order " + o.number + "  ·  " + itemCount(o.itemCount()) + "  ·  ready " + ago(o.readyAt);
        }
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("Recall an order to the kitchen")
                .setItems(labels, (di, which) -> store().update(ready.get(which).id, Order.PREPARING, null, null, (r, err) -> {
                    if (r == null) toast(err);
                }))
                .setNegativeButton("Cancel", null)
                .create();
        showImmersive(d, -1);
    }
}
