package com.demo.kiosk;

import android.content.res.Configuration;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Bundle;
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

/**
 * Customer-facing order status screen: "Preparing" and "Ready, please collect".
 * Staff can long-press a ready number to mark it collected.
 */
public class ReadyBoardActivity extends BaseActivity implements OrderStore.Listener {

    private static final long SHOW_READY_MS = 10 * 60 * 1000L;
    private static final long HIGHLIGHT_MS = 60 * 1000L;

    private OrderStore store;
    private List<Order> orders = new ArrayList<>();
    private LinearLayout prepGrid, readyGrid;
    private TextView clockTv, bannerTv, prepTitle, readyTitle;
    private final Set<String> seenReady = new HashSet<>();
    private boolean firstLoad = true;
    private boolean wide;
    private ToneGenerator tone;

    private final Runnable hideBanner = () -> {
        if (bannerTv != null) {
            bannerTv.clearAnimation();
            bannerTv.setVisibility(View.GONE);
        }
    };

    private final Runnable tick = new Runnable() {
        private int n;

        @Override
        public void run() {
            clockTv.setText(clock());
            if (++n % 15 == 0) render(); // drop expired ready numbers
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 100);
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
        render();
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
        render();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        buildPage();
        render();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        confirmExit();
    }

    private void buildPage() {
        wide = screenWidthDp() >= 600;
        FrameLayout frame = new FrameLayout(this);
        LinearLayout page = vertical();
        page.setBackgroundColor(DARK_BG);

        LinearLayout bar = horizontal();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(RED);
        bar.setPadding(dp(24), 0, dp(24), 0);
        TextView brand = tv("🍔 Bun & Run", 28, WHITE, true);
        brand.setOnLongClickListener(v -> {
            confirmExit();
            return true;
        });
        bar.addView(brand, wrap());
        TextView label = tv("ORDER STATUS", 18, YELLOW, true);
        label.setLetterSpacing(0.2f);
        label.setPadding(dp(20), 0, 0, 0);
        bar.addView(label, new LinearLayout.LayoutParams(0, WRAP, 1));
        clockTv = tv(clock(), 26, WHITE, true);
        bar.addView(clockTv, wrap());
        page.addView(bar, new LinearLayout.LayoutParams(MATCH, dp(72)));

        LinearLayout body = wide ? horizontal() : vertical();

        LinearLayout prep = vertical();
        prep.setPadding(dp(24), dp(20), dp(16), dp(20));
        prepTitle = tv("Preparing", 30, DARK_MUTED, true);
        prep.addView(prepTitle);
        ScrollView ps = new ScrollView(this);
        prepGrid = vertical();
        ps.addView(prepGrid);
        prep.addView(ps, top(MATCH, 14));
        ((LinearLayout.LayoutParams) ps.getLayoutParams()).height = 0;
        ((LinearLayout.LayoutParams) ps.getLayoutParams()).weight = 1;

        LinearLayout ready = vertical();
        ready.setBackgroundColor(0xFF16261A);
        ready.setPadding(dp(24), dp(20), dp(24), dp(20));
        readyTitle = tv("Ready, please collect", 30, 0xFF81C784, true);
        ready.addView(readyTitle);
        ScrollView rs = new ScrollView(this);
        readyGrid = vertical();
        rs.addView(readyGrid);
        ready.addView(rs, top(MATCH, 14));
        ((LinearLayout.LayoutParams) rs.getLayoutParams()).height = 0;
        ((LinearLayout.LayoutParams) rs.getLayoutParams()).weight = 1;

        if (wide) {
            body.addView(prep, new LinearLayout.LayoutParams(0, MATCH, 1f));
            body.addView(ready, new LinearLayout.LayoutParams(0, MATCH, 1.4f));
        } else {
            body.addView(ready, new LinearLayout.LayoutParams(MATCH, 0, 1.4f));
            body.addView(prep, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        }
        page.addView(body, new LinearLayout.LayoutParams(MATCH, 0, 1));

        TextView foot = centered("Your number turns green when your order is ready. Please collect it at the counter.",
                16, DARK_MUTED, false);
        foot.setPadding(dp(12), dp(12), dp(12), dp(12));
        page.addView(foot, new LinearLayout.LayoutParams(MATCH, WRAP));

        frame.addView(page, new FrameLayout.LayoutParams(MATCH, MATCH));

        bannerTv = centered("", 40, WHITE, true);
        bannerTv.setBackground(rounded(GREEN, 28));
        bannerTv.setPadding(dp(40), dp(28), dp(40), dp(28));
        bannerTv.setElevation(dp(12));
        bannerTv.setVisibility(View.GONE);
        frame.addView(bannerTv, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER));

        setContentView(frame);
    }

    private void render() {
        long now = System.currentTimeMillis();
        List<Order> prep = new ArrayList<>();
        List<Order> ready = new ArrayList<>();
        Order newest = null;
        for (Order o : orders) {
            if (Order.PREPARING.equals(o.status)) prep.add(o);
            if (Order.READY.equals(o.status)) {
                if (seenReady.add(o.id) && !firstLoad) {
                    if (newest == null || o.readyAt > newest.readyAt) newest = o;
                }
                if (now - o.readyAt < SHOW_READY_MS) ready.add(o);
            }
        }
        firstLoad = false;
        Collections.sort(prep, (a, b) -> Long.compare(a.kitchenSince(), b.kitchenSince()));
        Collections.sort(ready, (a, b) -> Long.compare(b.readyAt, a.readyAt));

        prepTitle.setText("Preparing (" + prep.size() + ")");
        readyTitle.setText("Ready, please collect (" + ready.size() + ")");
        fill(prepGrid, prep, false);
        fill(readyGrid, ready, true);
        if (newest != null) announce(newest.number);
    }

    private void fill(LinearLayout grid, List<Order> list, boolean isReady) {
        grid.removeAllViews();
        if (list.isEmpty()) {
            grid.addView(tv(isReady ? "No orders ready yet" : "–", 20, DARK_MUTED, false));
            return;
        }
        float sectionDp = wide ? screenWidthDp() * (isReady ? 1.4f : 1f) / 2.4f : screenWidthDp();
        int tileDp = isReady ? 150 : 110;
        int cols = Math.max(2, (int) ((sectionDp - 48) / tileDp));
        long now = System.currentTimeMillis();
        LinearLayout row = null;
        for (int i = 0; i < list.size(); i++) {
            if (i % cols == 0) {
                row = horizontal();
                grid.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
            }
            final Order o = list.get(i);
            TextView n = centered(o.number, isReady ? 56 : 36, isReady ? WHITE : DARK_TEXT, true);
            n.setBackground(rounded(isReady ? GREEN : DARK_CARD, 16));
            n.setPadding(0, dp(isReady ? 14 : 10), 0, dp(isReady ? 14 : 10));
            if (isReady) {
                if (now - o.readyAt < HIGHLIGHT_MS) pulse(n);
                n.setOnLongClickListener(v -> {
                    ask("Mark order " + o.number + " as collected?", "Staff only. It will disappear from this board.",
                            "Collected", () -> store().update(o.id, Order.COLLECTED, null, null, (r, err) -> {
                                if (r == null) toast(err);
                            }));
                    return true;
                });
            }
            LinearLayout.LayoutParams p = margins(0, WRAP, 6);
            p.weight = 1;
            row.addView(n, p);
        }
        int rem = list.size() % cols;
        if (row != null && rem != 0) {
            for (int k = rem; k < cols; k++) {
                LinearLayout.LayoutParams p = margins(0, 1, 6);
                p.weight = 1;
                row.addView(new View(this), p);
            }
        }
    }

    private void announce(String number) {
        if (tone != null) tone.startTone(ToneGenerator.TONE_PROP_ACK, 600);
        bannerTv.setText("🎉  Order " + number + " is ready!");
        bannerTv.setVisibility(View.VISIBLE);
        pulse(bannerTv);
        handler.removeCallbacks(hideBanner);
        handler.postDelayed(hideBanner, 5000);
    }
}
