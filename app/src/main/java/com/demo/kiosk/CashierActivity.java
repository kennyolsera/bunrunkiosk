package com.demo.kiosk;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.res.Configuration;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/**
 * Counter POS: take orders (cash or cashless), collect payment for kiosk "pay at counter" orders,
 * hand over ready orders, and see the day's orders.
 */
public class CashierActivity extends BaseActivity implements OrderStore.Listener {

    private static final String[] TABS = {"New Order", "To Pay", "Ready", "All Orders"};

    interface Paid {
        /** tendered > 0 only for cash. */
        void done(String method, String ref, int tendered);
    }

    private OrderStore store;
    private List<Order> orders = new ArrayList<>();
    private int tab = 0;
    private int selectedCategory = 0;
    private String orderType = "Eat In";
    private final List<Order.Line> cart = new ArrayList<>();

    private LinearLayout tabRow;
    private FrameLayout content;
    private TextView netTv, clockTv;

    // New Order tab views
    private LinearLayout catRow, menuGrid, panelLines;
    private ScrollView menuScroll;
    private TextView subTv, totalTv, chargeBtn, eatInBtn, takeAwayBtn;
    private float menuWidthDp;

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateHeader();
            handler.postDelayed(this, 1000);
        }
    };

    // ---------------------------------------------------------------- lifecycle
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildPage();
    }

    @Override
    protected void onResume() {
        super.onResume();
        store = store();
        store.addListener(this);
        orders = store.snapshot();
        renderTabs();
        renderContent();
        handler.post(clockTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (store != null) store.removeListener(this);
        handler.removeCallbacks(clockTick);
    }

    @Override
    public void onOrdersChanged() {
        orders = store.snapshot();
        renderTabs();
        if (tab != 0) renderContent();
        updateHeader();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        buildPage();
        renderTabs();
        renderContent();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        confirmExit();
    }

    private void buildPage() {
        LinearLayout page = vertical();
        page.setBackgroundColor(CREAM);

        LinearLayout bar = horizontal();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(RED);
        bar.setPadding(dp(16), 0, dp(10), 0);
        TextView title = tv("🧾 Cashier", 20, WHITE, true);
        title.setSingleLine(true);
        bar.addView(title, wrap());
        netTv = tv("", 13, WHITE, false);
        netTv.setSingleLine(true);
        netTv.setEllipsize(TextUtils.TruncateAt.END);
        netTv.setPadding(dp(14), 0, dp(8), 0);
        bar.addView(netTv, new LinearLayout.LayoutParams(0, WRAP, 1));
        clockTv = tv("", 18, WHITE, true);
        bar.addView(clockTv, wrap());
        TextView exit = outlineButton("Exit", WHITE, 14);
        exit.setPadding(dp(12), dp(6), dp(12), dp(6));
        exit.setOnClickListener(v -> confirmExit());
        LinearLayout.LayoutParams ep = wrap();
        ep.leftMargin = dp(12);
        bar.addView(exit, ep);
        page.addView(bar, new LinearLayout.LayoutParams(MATCH, dp(56)));

        tabRow = horizontal();
        tabRow.setBackgroundColor(WHITE);
        tabRow.setElevation(dp(4));
        page.addView(tabRow, new LinearLayout.LayoutParams(MATCH, dp(52)));

        content = new FrameLayout(this);
        page.addView(content, new LinearLayout.LayoutParams(MATCH, 0, 1));
        setContentView(page);
    }

    private void updateHeader() {
        if (netTv == null) return;
        netTv.setText(App.get().networkLabel());
        netTv.setTextColor(App.get().networkOk() ? WHITE : YELLOW);
        clockTv.setText(clock());
    }

    private void renderTabs() {
        tabRow.removeAllViews();
        int toPay = count(Order.AWAITING_PAYMENT);
        int ready = count(Order.READY);
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            String label = TABS[i];
            if (i == 1) label += " (" + toPay + ")";
            if (i == 2) label += " (" + ready + ")";
            boolean on = i == tab;
            int color = on ? RED : (i == 1 && toPay > 0) || (i == 2 && ready > 0) ? AMBER : INK;
            TextView t = centered(label, 15, color, true);
            t.setBackgroundColor(on ? 0xFFFDECEA : WHITE);
            t.setOnClickListener(v -> {
                tab = idx;
                renderTabs();
                renderContent();
            });
            tabRow.addView(t, new LinearLayout.LayoutParams(0, MATCH, 1));
        }
    }

    private void renderContent() {
        content.removeAllViews();
        View v;
        switch (tab) {
            case 1:
                v = buildToPay();
                break;
            case 2:
                v = buildReady();
                break;
            case 3:
                v = buildAll();
                break;
            default:
                v = buildNewOrder();
                break;
        }
        content.addView(v, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    // ================================================================ NEW ORDER
    private View buildNewOrder() {
        boolean wide = screenWidthDp() >= 720;
        menuWidthDp = wide ? screenWidthDp() * 3f / 5f : screenWidthDp();
        LinearLayout box = wide ? horizontal() : vertical();

        LinearLayout menuSide = vertical();
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        catRow = horizontal();
        catRow.setPadding(dp(8), dp(8), dp(8), dp(4));
        hs.addView(catRow);
        menuSide.addView(hs, new LinearLayout.LayoutParams(MATCH, WRAP));
        menuScroll = new ScrollView(this);
        menuGrid = vertical();
        menuGrid.setPadding(dp(8), dp(4), dp(8), dp(8));
        menuScroll.addView(menuGrid);
        menuSide.addView(menuScroll, new LinearLayout.LayoutParams(MATCH, 0, 1));

        View panel = buildPanel();
        if (wide) {
            box.addView(menuSide, new LinearLayout.LayoutParams(0, MATCH, 3));
            box.addView(panel, new LinearLayout.LayoutParams(0, MATCH, 2));
        } else {
            box.addView(menuSide, new LinearLayout.LayoutParams(MATCH, 0, 5));
            box.addView(panel, new LinearLayout.LayoutParams(MATCH, 0, 4));
        }
        renderCats();
        renderMenuGrid();
        renderPanel();
        return box;
    }

    private void renderCats() {
        catRow.removeAllViews();
        for (int i = 0; i < MenuData.CATS.length; i++) {
            final int idx = i;
            boolean on = i == selectedCategory;
            TextView c = chip(MenuData.CAT_EMOJI[i] + " " + MenuData.CATS[i], on ? RED : WHITE, on ? WHITE : INK, 15);
            c.setPadding(dp(16), dp(10), dp(16), dp(10));
            c.setOnClickListener(v -> {
                selectedCategory = idx;
                renderCats();
                renderMenuGrid();
            });
            LinearLayout.LayoutParams p = wrap();
            p.rightMargin = dp(8);
            catRow.addView(c, p);
        }
    }

    private void renderMenuGrid() {
        menuGrid.removeAllViews();
        List<MenuData.Item> items = MenuData.itemsIn(selectedCategory);
        int cols = Math.max(2, (int) ((menuWidthDp - 16) / 125));
        LinearLayout row = null;
        for (int i = 0; i < items.size(); i++) {
            if (i % cols == 0) {
                row = horizontal();
                menuGrid.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
            }
            final MenuData.Item it = items.get(i);
            LinearLayout b = vertical();
            b.setGravity(Gravity.CENTER);
            b.setPadding(dp(6), dp(10), dp(6), dp(10));
            b.setBackground(pressable(WHITE, 14));
            b.setElevation(dp(1));
            b.addView(centered(it.emoji, 30, INK, false), wrap());
            TextView n = centered(it.name, 14, INK, true);
            n.setMinLines(2);
            n.setMaxLines(2);
            n.setEllipsize(TextUtils.TruncateAt.END);
            b.addView(n, new LinearLayout.LayoutParams(MATCH, WRAP));
            b.addView(centered(rp(it.price), 13, RED, true), wrap());
            b.setOnClickListener(v -> pickItem(it));
            LinearLayout.LayoutParams p = margins(0, MATCH, 4);
            p.weight = 1;
            row.addView(b, p);
        }
        int rem = items.size() % cols;
        if (row != null && rem != 0) {
            for (int k = rem; k < cols; k++) {
                LinearLayout.LayoutParams p = margins(0, 1, 4);
                p.weight = 1;
                row.addView(new View(this), p);
            }
        }
        menuScroll.scrollTo(0, 0);
    }

    private void pickItem(final MenuData.Item it) {
        final MenuData.Opt[] opts = MenuData.optionsFor(it.cat);
        if (opts.length == 0) {
            addLine(it, null);
            return;
        }
        String[] labels = new String[opts.length];
        for (int i = 0; i < opts.length; i++) {
            labels[i] = opts[i].label + (opts[i].extra > 0 ? "   (+" + rp(opts[i].extra) + ")" : "");
        }
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(it.emoji + "  " + it.name)
                .setItems(labels, (di, which) -> addLine(it, opts[which]))
                .setNegativeButton("Cancel", null)
                .create();
        showImmersive(d, -1);
    }

    private void addLine(MenuData.Item it, MenuData.Opt opt) {
        String optLabel = opt == null ? null : opt.label;
        for (Order.Line l : cart) {
            if (l.itemId.equals(it.id) && TextUtils.equals(l.option, optLabel)) {
                l.qty++;
                renderPanel();
                return;
            }
        }
        cart.add(new Order.Line(it, opt, 1));
        renderPanel();
    }

    private View buildPanel() {
        LinearLayout p = vertical();
        p.setBackgroundColor(WHITE);
        p.setElevation(dp(8));
        p.setPadding(dp(14), dp(12), dp(14), dp(12));

        LinearLayout seg = horizontal();
        eatInBtn = centered("🍽️ Eat In", 15, INK, true);
        takeAwayBtn = centered("🛍️ Take Away", 15, INK, true);
        eatInBtn.setPadding(0, dp(10), 0, dp(10));
        takeAwayBtn.setPadding(0, dp(10), 0, dp(10));
        eatInBtn.setOnClickListener(v -> {
            orderType = "Eat In";
            renderPanel();
        });
        takeAwayBtn.setOnClickListener(v -> {
            orderType = "Take Away";
            renderPanel();
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, WRAP, 1);
        sp.rightMargin = dp(8);
        seg.addView(eatInBtn, sp);
        seg.addView(takeAwayBtn, new LinearLayout.LayoutParams(0, WRAP, 1));
        p.addView(seg, new LinearLayout.LayoutParams(MATCH, WRAP));

        ScrollView ls = new ScrollView(this);
        panelLines = vertical();
        ls.addView(panelLines);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, 0, 1);
        lp.topMargin = dp(8);
        p.addView(ls, lp);

        p.addView(divider(LINE), dividerLp());
        subTv = tv("", 13, MUTED, false);
        totalTv = tv("", 22, INK, true);
        p.addView(subTv);
        p.addView(totalTv);

        LinearLayout btns = horizontal();
        TextView clear = outlineButton("Clear", RED, 15);
        clear.setOnClickListener(v -> {
            if (!cart.isEmpty()) ask("Clear this order?", "All items will be removed.", "Clear", () -> {
                cart.clear();
                renderPanel();
            });
        });
        LinearLayout.LayoutParams cp = wrap();
        cp.rightMargin = dp(10);
        btns.addView(clear, cp);
        chargeBtn = solidButton("Charge", GREEN, WHITE, 18);
        chargeBtn.setOnClickListener(v -> charge());
        btns.addView(chargeBtn, new LinearLayout.LayoutParams(0, WRAP, 1));
        p.addView(btns, top(MATCH, 10));
        return p;
    }

    private void renderPanel() {
        if (panelLines == null) return;
        boolean eatIn = "Eat In".equals(orderType);
        eatInBtn.setBackground(rounded(eatIn ? INK : SAND, 12));
        eatInBtn.setTextColor(eatIn ? WHITE : INK);
        takeAwayBtn.setBackground(rounded(!eatIn ? INK : SAND, 12));
        takeAwayBtn.setTextColor(!eatIn ? WHITE : INK);

        panelLines.removeAllViews();
        if (cart.isEmpty()) {
            TextView e = centered("Tap menu items to add them to the order.", 15, MUTED, false);
            e.setPadding(dp(8), dp(24), dp(8), dp(24));
            panelLines.addView(e, new LinearLayout.LayoutParams(MATCH, WRAP));
        }
        for (final Order.Line l : cart) {
            LinearLayout row = horizontal();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(6), 0, dp(6));
            LinearLayout info = vertical();
            info.addView(tv(l.emoji + " " + l.name, 15, INK, true));
            if (l.option != null) info.addView(tv(l.option, 12, MUTED, false));
            row.addView(info, new LinearLayout.LayoutParams(0, WRAP, 1));
            TextView minus = roundButton("−", RED, WHITE);
            TextView plus = roundButton("+", RED, WHITE);
            minus.setOnClickListener(v -> {
                l.qty--;
                if (l.qty <= 0) cart.remove(l);
                renderPanel();
            });
            plus.setOnClickListener(v -> {
                l.qty++;
                renderPanel();
            });
            row.addView(minus, new LinearLayout.LayoutParams(dp(34), dp(34)));
            row.addView(centered(String.valueOf(l.qty), 16, INK, true), new LinearLayout.LayoutParams(dp(34), WRAP));
            row.addView(plus, new LinearLayout.LayoutParams(dp(34), dp(34)));
            TextView t = tv(rp(l.total()), 15, INK, true);
            t.setGravity(Gravity.END);
            row.addView(t, new LinearLayout.LayoutParams(dp(96), WRAP));
            panelLines.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
        }

        int sub = cartSubtotal();
        int tax = Order.taxOf(sub);
        subTv.setText("Subtotal " + rp(sub) + "   ·   Tax 10% " + rp(tax));
        totalTv.setText("Total " + rp(sub + tax));
        chargeBtn.setText(cart.isEmpty() ? "Charge" : "Charge " + rp(sub + tax));
        chargeBtn.setAlpha(cart.isEmpty() ? 0.4f : 1f);
    }

    private int cartSubtotal() {
        int s = 0;
        for (Order.Line l : cart) s += l.total();
        return s;
    }

    private void charge() {
        if (cart.isEmpty()) {
            toast("Add items first");
            return;
        }
        final int sub = cartSubtotal();
        final int total = sub + Order.taxOf(sub);
        choosePayment(total, (method, ref, tendered) -> {
            Order o = new Order();
            o.source = Order.SRC_COUNTER;
            o.orderType = orderType;
            o.paid = true;
            o.paymentMethod = method;
            o.paymentRef = ref;
            for (Order.Line l : cart) o.lines.add(l.copy());
            store().create(o, (r, err) -> {
                if (r == null) {
                    info("Order not sent", err + "\n\nPayment was taken as " + method + " (" + ref
                            + "). The items are still in the order: tap Charge to try again once the hub is back.");
                    return;
                }
                cart.clear();
                orderType = "Eat In";
                renderPanel();
                info("Order " + r.number + " → kitchen", receiptText(r, tendered));
            });
        });
    }

    private String receiptText(Order r, int tendered) {
        StringBuilder b = new StringBuilder();
        b.append(typeEmoji(r.orderType)).append(' ').append(r.orderType).append("  ·  ").append(itemCount(r.itemCount())).append('\n');
        b.append("Total: ").append(rp(r.total())).append('\n');
        b.append("Paid by: ").append(r.paymentMethod);
        if (!TextUtils.isEmpty(r.paymentRef)) b.append(" (").append(r.paymentRef).append(')');
        if (tendered > 0) {
            b.append("\n\nCash received: ").append(rp(tendered));
            b.append("\nCHANGE DUE: ").append(rp(tendered - r.total()));
        }
        b.append("\n\nGive the customer number ").append(r.number).append('.');
        return b.toString();
    }

    // ---------------------------------------------------------------- payment
    private void choosePayment(final int amount, final Paid paid) {
        LinearLayout c = vertical();
        c.setBackground(rounded(WHITE, 20));
        c.setPadding(dp(20), dp(20), dp(20), dp(16));
        c.addView(tv("Take payment", 22, INK, true));
        c.addView(tv(rp(amount), 34, RED, true));
        final Dialog d = cardDialog(c);

        String[][] opts = {{"💵", "Cash"}, {"💳", PaymentSim.CARD}, {"📱", PaymentSim.QRIS}, {"👛", PaymentSim.EWALLET}};
        LinearLayout row = null;
        for (int i = 0; i < opts.length; i++) {
            if (i % 2 == 0) {
                row = horizontal();
                c.addView(row, top(MATCH, 10));
            }
            final String method = opts[i][1];
            LinearLayout b = vertical();
            b.setGravity(Gravity.CENTER);
            b.setPadding(dp(8), dp(16), dp(8), dp(16));
            b.setBackground(pressable(SAND, 16));
            b.addView(centered(opts[i][0], 32, INK, false), wrap());
            b.addView(centered(method, 16, INK, true), wrap());
            b.setOnClickListener(v -> {
                d.dismiss();
                if (method.equals("Cash")) {
                    cashDialog(amount, paid);
                } else {
                    PaymentSim.start(this, method, amount, (ok, m, ref, msg) -> {
                        if (ok) paid.done(m, ref, 0);
                        else if (msg != null) toast("Payment not completed: " + msg);
                    });
                }
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP, 1);
            if (i % 2 == 0) p.rightMargin = dp(10);
            row.addView(b, p);
        }
        TextView cancel = outlineButton("Cancel", MUTED, 15);
        cancel.setOnClickListener(v -> d.dismiss());
        c.addView(cancel, top(MATCH, 14));
        showImmersive(d, Math.min(screenWidth() - dp(32), dp(440)));
    }

    private void cashDialog(final int due, final Paid paid) {
        final int[] tendered = {0};
        LinearLayout c = vertical();
        c.setBackground(rounded(WHITE, 20));
        c.setPadding(dp(20), dp(20), dp(20), dp(16));
        c.addView(tv("💵 Cash payment", 22, INK, true));
        c.addView(tv("Amount due " + rp(due), 18, MUTED, false));
        final TextView tenderTv = tv("", 24, INK, true);
        final TextView changeTv = tv("", 18, GREEN, true);
        c.addView(tenderTv, top(WRAP, 10));
        c.addView(changeTv);
        final TextView confirm = solidButton("Confirm Cash Payment", GREEN, WHITE, 17);
        final Dialog d = cardDialog(c);

        final Runnable refresh = () -> {
            tenderTv.setText("Received: " + (tendered[0] > 0 ? rp(tendered[0]) : "–"));
            boolean ok = tendered[0] >= due;
            if (tendered[0] == 0) changeTv.setText("");
            else changeTv.setText(ok ? "Change: " + rp(tendered[0] - due) : "Short by " + rp(due - tendered[0]));
            changeTv.setTextColor(ok ? GREEN : RED);
            confirm.setEnabled(ok);
            confirm.setAlpha(ok ? 1f : 0.4f);
        };

        final EditText other = new EditText(this);
        List<Integer> quick = quickCash(due);
        LinearLayout row = null;
        for (int i = 0; i < quick.size(); i++) {
            if (i % 3 == 0) {
                row = horizontal();
                c.addView(row, top(MATCH, 8));
            }
            final int v = quick.get(i);
            TextView b = outlineButton(v == due ? "Exact" : rp(v), INK, 15);
            b.setPadding(dp(6), dp(12), dp(6), dp(12));
            b.setOnClickListener(x -> {
                tendered[0] = v;
                other.setText("");
                tendered[0] = v;
                refresh.run();
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP, 1);
            p.setMargins(dp(3), 0, dp(3), 0);
            row.addView(b, p);
        }
        if (row != null) {
            for (int k = quick.size() % 3; k > 0 && k < 3; k++) {
                row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            }
        }

        other.setHint("Other amount received");
        other.setInputType(InputType.TYPE_CLASS_NUMBER);
        other.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (s.length() == 0) return;
                try {
                    tendered[0] = Integer.parseInt(s.toString());
                } catch (NumberFormatException e) {
                    tendered[0] = 0;
                }
                refresh.run();
            }
        });
        c.addView(other, top(MATCH, 10));

        confirm.setOnClickListener(v -> {
            if (tendered[0] >= due) {
                d.dismiss();
                paid.done("Cash", PaymentSim.newRef("CSH"), tendered[0]);
            }
        });
        c.addView(confirm, top(MATCH, 14));
        TextView cancel = outlineButton("Cancel", MUTED, 15);
        cancel.setOnClickListener(v -> d.dismiss());
        c.addView(cancel, top(MATCH, 10));
        refresh.run();
        showImmersive(d, Math.min(screenWidth() - dp(32), dp(440)));
    }

    private static List<Integer> quickCash(int due) {
        TreeSet<Integer> s = new TreeSet<>();
        s.add(due);
        for (int step : new int[]{5000, 10000, 50000, 100000}) s.add(((due + step - 1) / step) * step);
        for (int note : new int[]{50000, 100000, 200000, 500000}) if (note >= due) s.add(note);
        List<Integer> r = new ArrayList<>(s);
        return r.size() > 6 ? r.subList(0, 6) : r;
    }

    // ================================================================ TO PAY
    private View buildToPay() {
        LinearLayout col = listColumn();
        List<Order> list = filter(Order.AWAITING_PAYMENT);
        if (list.isEmpty()) {
            col.addView(emptyState("✅", "No orders waiting for payment",
                    "Kiosk orders where the customer chose “Pay at Counter” show up here."));
        }
        for (final Order o : list) {
            LinearLayout card = orderCard(o);
            LinearLayout btns = horizontal();
            TextView pay = solidButton("Take Payment · " + rp(o.total()), GREEN, WHITE, 16);
            pay.setOnClickListener(v -> takePayment(o));
            btns.addView(pay, new LinearLayout.LayoutParams(0, WRAP, 1));
            TextView cancel = outlineButton("Cancel", RED, 15);
            cancel.setOnClickListener(v -> ask("Cancel order " + o.number + "?", "The order will not be made.", "Cancel Order",
                    () -> store().update(o.id, Order.CANCELLED, null, null, this::reportError)));
            LinearLayout.LayoutParams cp = wrap();
            cp.leftMargin = dp(10);
            btns.addView(cancel, cp);
            card.addView(btns, top(MATCH, 12));
            col.addView(card, bottom(MATCH, 12));
        }
        return wrapList(col);
    }

    private void takePayment(final Order o) {
        choosePayment(o.total(), (method, ref, tendered) -> store().update(o.id, Order.PREPARING, method, ref, (r, err) -> {
            if (r == null) {
                info("Payment not recorded", err + "\n\nPayment was taken as " + method + " (" + ref + "). Try again once the hub is back.");
                return;
            }
            info("Order " + r.number + " paid → kitchen", receiptText(r, tendered));
        }));
    }

    // ================================================================ READY
    private View buildReady() {
        LinearLayout col = listColumn();
        List<Order> ready = filter(Order.READY);
        Collections.sort(ready, (a, b) -> Long.compare(a.readyAt, b.readyAt));
        if (ready.isEmpty()) {
            col.addView(emptyState("🍽️", "Nothing ready yet", "Orders appear here when the kitchen bumps them."));
        }
        for (final Order o : ready) {
            LinearLayout card = orderCard(o);
            TextView hand = solidButton("✓  Hand Over Order " + o.number, GREEN, WHITE, 17);
            hand.setOnClickListener(v -> store().update(o.id, Order.COLLECTED, null, null, this::reportError));
            card.addView(hand, top(MATCH, 12));
            col.addView(card, bottom(MATCH, 12));
        }

        List<Order> cooking = filter(Order.PREPARING);
        col.addView(tv("In the kitchen (" + cooking.size() + ")", 18, MUTED, true), top(WRAP, 12));
        for (Order o : cooking) {
            col.addView(tv(o.number + "  ·  " + itemCount(o.itemCount()) + "  ·  " + Order.sourceLabel(o.source)
                    + "  ·  " + mmss(o.kitchenSince()), 15, INK, false), top(MATCH, 6));
        }
        return wrapList(col);
    }

    // ================================================================ ALL ORDERS
    private View buildAll() {
        LinearLayout col = listColumn();
        int count = 0, revenue = 0, timed = 0;
        long prepSum = 0;
        for (Order o : orders) {
            if (Order.CANCELLED.equals(o.status)) continue;
            count++;
            if (o.paid) revenue += o.total();
            if (o.readyAt > 0 && o.paidAt > 0) {
                prepSum += o.readyAt - o.paidAt;
                timed++;
            }
        }
        LinearLayout stats = horizontal();
        stats.addView(stat("Orders", String.valueOf(count)), statLp(true));
        stats.addView(stat("Paid revenue", rp(revenue)), statLp(true));
        stats.addView(stat("Avg kitchen time", timed == 0 ? "–" : mmssDuration(prepSum / timed)), statLp(false));
        col.addView(stats, bottom(MATCH, 14));

        if (orders.isEmpty()) col.addView(emptyState("🧾", "No orders yet", "Orders from the kiosk and this counter appear here."));
        List<Order> newest = new ArrayList<>(orders);
        Collections.reverse(newest);
        for (Order o : newest) {
            LinearLayout row = horizontal();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(rounded(WHITE, 12));
            row.setPadding(dp(14), dp(10), dp(14), dp(10));
            row.addView(tv(o.number, 22, INK, true), new LinearLayout.LayoutParams(dp(64), WRAP));
            LinearLayout info = vertical();
            info.addView(tv(Order.sourceLabel(o.source) + " · " + o.orderType + " · " + timeOf(o.createdAt)
                    + " · " + itemCount(o.itemCount()), 14, INK, false));
            info.addView(tv(o.paid ? "Paid " + o.paymentMethod + "  " + o.paymentRef : "Unpaid", 12, MUTED, false));
            row.addView(info, new LinearLayout.LayoutParams(0, WRAP, 1));
            row.addView(tv(rp(o.total()), 15, INK, true), wrap());
            TextView st = chip(Order.statusLabel(o.status), statusColor(o.status), WHITE, 12);
            LinearLayout.LayoutParams sp = wrap();
            sp.leftMargin = dp(10);
            row.addView(st, sp);
            col.addView(row, bottom(MATCH, 8));
        }
        return wrapList(col);
    }

    private View stat(String label, String value) {
        LinearLayout s = vertical();
        s.setBackground(rounded(WHITE, 14));
        s.setPadding(dp(14), dp(12), dp(14), dp(12));
        s.addView(tv(label, 13, MUTED, false));
        s.addView(tv(value, 22, INK, true));
        return s;
    }

    private LinearLayout.LayoutParams statLp(boolean gap) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP, 1);
        if (gap) p.rightMargin = dp(10);
        return p;
    }

    private static String mmssDuration(long ms) {
        long s = ms / 1000;
        return String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60);
    }

    // ---------------------------------------------------------------- list helpers
    private LinearLayout orderCard(Order o) {
        LinearLayout card = vertical();
        card.setBackground(rounded(WHITE, 16));
        card.setElevation(dp(1));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout head = horizontal();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(tv(o.number, 30, INK, true), wrap());
        LinearLayout.LayoutParams cp = wrap();
        cp.leftMargin = dp(12);
        head.addView(chip(Order.statusLabel(o.status), statusColor(o.status), WHITE, 12), cp);
        TextView meta = tv(Order.sourceLabel(o.source) + " · " + typeEmoji(o.orderType) + " " + o.orderType
                + " · " + ago(o.createdAt), 14, MUTED, false);
        meta.setGravity(Gravity.END);
        head.addView(meta, new LinearLayout.LayoutParams(0, WRAP, 1));
        card.addView(head);
        card.addView(divider(LINE), dividerLp());
        for (Order.Line l : o.lines) {
            card.addView(tv(l.qty + " × " + l.name + (l.option != null ? "  (" + l.option + ")" : ""), 15, INK, false));
        }
        card.addView(tv("Total " + rp(o.total()) + (o.paid ? "  ·  " + o.paymentMethod : ""), 16, INK, true), top(WRAP, 6));
        return card;
    }

    private LinearLayout listColumn() {
        LinearLayout col = vertical();
        col.setPadding(dp(16), dp(16), dp(16), dp(16));
        return col;
    }

    private View wrapList(LinearLayout col) {
        ScrollView sc = new ScrollView(this);
        LinearLayout outer = vertical();
        outer.setGravity(Gravity.CENTER_HORIZONTAL);
        outer.addView(col, new LinearLayout.LayoutParams(Math.min(screenWidth(), dp(820)), WRAP));
        sc.addView(outer, new FrameLayout.LayoutParams(MATCH, WRAP));
        return sc;
    }

    private View emptyState(String emoji, String title, String sub) {
        LinearLayout e = vertical();
        e.setGravity(Gravity.CENTER_HORIZONTAL);
        e.setPadding(dp(16), dp(48), dp(16), dp(24));
        e.addView(centered(emoji, 56, INK, false), wrap());
        e.addView(centered(title, 20, INK, true), top(MATCH, 8));
        e.addView(centered(sub, 15, MUTED, false), top(MATCH, 4));
        return e;
    }

    private List<Order> filter(String status) {
        List<Order> r = new ArrayList<>();
        for (Order o : orders) if (status.equals(o.status)) r.add(o);
        return r;
    }

    private int count(String status) {
        int n = 0;
        for (Order o : orders) if (status.equals(o.status)) n++;
        return n;
    }

    private void reportError(Order r, String err) {
        if (r == null) toast(err);
    }
}
