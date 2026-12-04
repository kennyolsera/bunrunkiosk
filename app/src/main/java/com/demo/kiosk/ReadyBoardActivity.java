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

/** Customer-facing order status: "Ready to collect" and "Preparing". Numbers ready in the last 60 s get a static outline. */
public class ReadyBoardActivity extends BaseActivity {

    private static final long SHOW_READY_MS = 10 * 60 * 1000L;
    private static final long NEW_MS = 60 * 1000L;

    private LinearLayout prepGrid, readyGrid;
    private TextView titleTv, clockTv, bannerTv, prepTitle, readyTitle, footTv;
    private final Set<Integer> seenReady = new HashSet<>();
    private boolean firstLoad = true;
    private boolean wide;
    private ToneGenerator tone;

    private final Runnable hideBanner = () -> {
        if (bannerTv != null) bannerTv.setVisibility(View.GONE);
    };

    private final Runnable tick = new Runnable() {
        private int n;

        @Override
        public void run() {
            clockTv.setText(clock());
            if (++n % 10 == 0) render(); // drops expired ready numbers and outlines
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
    protected void onSync() {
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
        deviceMenu();
    }

    private void buildPage() {
        wide = screenWidthDp() >= 600;
        FrameLayout frame = new FrameLayout(this);
        LinearLayout page = vertical();
        page.setBackgroundColor(DARK_BG);

        LinearLayout bar = horizontal();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(RED);
        bar.setPadding(dp(28), 0, dp(28), 0);
        titleTv = tv("Order status", 30, WHITE, true);
        titleTv.setOnLongClickListener(v -> {
            deviceMenu();
            return true;
        });
        bar.addView(titleTv, new LinearLayout.LayoutParams(0, WRAP, 1));
        clockTv = tv(clock(), 30, WHITE, true);
        bar.addView(clockTv, wrap());
        page.addView(bar, new LinearLayout.LayoutParams(MATCH, dp(76)));

        LinearLayout body = wide ? horizontal() : vertical();
        LinearLayout ready = section(0xFF17251A);
        readyTitle = tv("Ready to collect", 34, 0xFF81C784, true);
        ready.addView(readyTitle);
        readyGrid = scrollGrid(ready);
        LinearLayout prep = section(DARK_BG);
        prepTitle = tv("Preparing", 34, DARK_MUTED, true);
        prep.addView(prepTitle);
        prepGrid = scrollGrid(prep);
        if (wide) {
            body.addView(ready, new LinearLayout.LayoutParams(0, MATCH, 1.4f));
            body.addView(prep, new LinearLayout.LayoutParams(0, MATCH, 1f));
        } else {
            body.addView(ready, new LinearLayout.LayoutParams(MATCH, 0, 1.4f));
            body.addView(prep, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        }
        page.addView(body, new LinearLayout.LayoutParams(MATCH, 0, 1));

        footTv = centered("", 18, DARK_MUTED, false);
        footTv.setPadding(dp(12), dp(14), dp(12), dp(14));
        page.addView(footTv, new LinearLayout.LayoutParams(MATCH, WRAP));
        frame.addView(page, new FrameLayout.LayoutParams(MATCH, MATCH));

        bannerTv = centered("", 44, WHITE, true);
        bannerTv.setBackground(rounded(GREEN, 16));
        bannerTv.setPadding(dp(48), dp(32), dp(48), dp(32));
        bannerTv.setVisibility(View.GONE);
        frame.addView(bannerTv, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER));
        setContentView(frame);
    }

    private LinearLayout section(int bg) {
        LinearLayout s = vertical();
        s.setBackgroundColor(bg);
        s.setPadding(dp(28), dp(22), dp(28), dp(22));
        return s;
    }

    private LinearLayout scrollGrid(LinearLayout parent) {
        ScrollView sc = new ScrollView(this);
        LinearLayout g = vertical();
        sc.addView(g);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, 0, 1);
        p.topMargin = dp(16);
        parent.addView(sc, p);
        return g;
    }

    private void render() {
        if (readyGrid == null) return;
        long now = sync().now();
        List<Order> prep = new ArrayList<>();
        List<Order> ready = new ArrayList<>();
        Order newest = null;
        for (Order o : sync().orders()) {
            if (Order.PREPARING.equals(o.status)) prep.add(o);
            if (Order.READY.equals(o.status)) {
                if (seenReady.add(o.id) && !firstLoad && (newest == null || o.readyAt > newest.readyAt)) newest = o;
                if (now - o.readyAt < SHOW_READY_MS) ready.add(o);
            }
        }
        if (sync().online()) firstLoad = false;
        Collections.sort(prep, (a, b) -> Long.compare(a.kitchenSince(), b.kitchenSince()));
        Collections.sort(ready, (a, b) -> Long.compare(b.readyAt, a.readyAt));

        titleTv.setText(storeName() + ": order status");
        footTv.setText(sync().online()
                ? "Your number moves to “Ready to collect” when your food is waiting at the counter."
                : "Reconnecting to the store server. Numbers may be out of date.");
        footTv.setTextColor(sync().online() ? DARK_MUTED : YELLOW);
        fill(readyGrid, ready, true, now);
        fill(prepGrid, prep, false, now);
        if (newest != null) announce(newest.number);
    }

    private void fill(LinearLayout grid, List<Order> list, boolean isReady, long now) {
        grid.removeAllViews();
        if (list.isEmpty()) {
            grid.addView(tv(isReady ? "Nothing waiting" : "No orders in the kitchen", 24, DARK_MUTED, false));
            return;
        }
        float sectionDp = wide ? screenWidthDp() * (isReady ? 1.4f : 1f) / 2.4f : screenWidthDp();
        int tileDp = isReady ? 170 : 124;
        int cols = Math.max(2, (int) ((sectionDp - 56) / tileDp));
        LinearLayout row = null;
        for (int i = 0; i < list.size(); i++) {
            if (i % cols == 0) {
                row = horizontal();
                grid.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
            }
            Order o = list.get(i);
            TextView n = centered(o.number, isReady ? 64 : 40, isReady ? WHITE : DARK_TEXT, true);
            if (isReady && now - o.readyAt < NEW_MS) {
                android.graphics.drawable.GradientDrawable g = rounded(GREEN, 10);
                g.setStroke(dp(5), WHITE);
                n.setBackground(g);
            } else {
                n.setBackground(rounded(isReady ? GREEN : DARK_CARD, 10));
            }
            n.setPadding(0, dp(isReady ? 14 : 10), 0, dp(isReady ? 14 : 10));
            LinearLayout.LayoutParams p = margins(0, WRAP, 8);
            p.weight = 1;
            row.addView(n, p);
        }
        int rem = list.size() % cols;
        if (row != null && rem != 0) {
            for (int k = rem; k < cols; k++) {
                LinearLayout.LayoutParams p = margins(0, 1, 8);
                p.weight = 1;
                row.addView(new View(this), p);
            }
        }
    }

    private void announce(String number) {
        if (tone != null) tone.startTone(ToneGenerator.TONE_PROP_ACK, 600);
        bannerTv.setText("Order " + number + " is ready");
        bannerTv.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideBanner);
        handler.postDelayed(hideBanner, 5000);
    }
}
