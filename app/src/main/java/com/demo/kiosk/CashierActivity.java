package com.demo.kiosk;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Paint;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Counter till. Only counter work lives here: take and charge orders, collect kiosk "pay at counter" orders,
 * hand over ready orders, find, refund or cancel an order, hold orders, run the cash drawer and the shift.
 * Reports live in the backoffice.
 */
public class CashierActivity extends BaseActivity {

    enum Mode { LOGIN, OPEN_SHIFT, TILL, PAYMENT, CLOSE_SHIFT }

    private static final int[] NOTES = {100000, 50000, 20000, 10000, 5000, 2000, 1000, 500, 200, 100};

    private FrameLayout root;
    private Mode mode;
    private JSONObject shift;
    private boolean shiftLoading;
    private final Cart cart = new Cart();
    private int selectedCategory = -1;
    private Catalog shownCatalog;
    private String quoteError;
    private boolean wide;

    // till views
    private TextView statusTv;
    private LinearLayout queueBox, catRow, menuGrid, ticketLines, adjustBox, totalsBox;
    private TextView payBtn, toPayBtn, readyBtn, eatInBtn, takeAwayBtn;
    private ScrollView menuScroll;

    private final Runnable quoteRunnable = this::fetchQuote;
    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateStatus();
            handler.postDelayed(this, 30_000);
        }
    };

    // ================================================================ lifecycle
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        root = new FrameLayout(this);
        root.setBackgroundColor(PAPER);
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(clockTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(clockTick);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (mode == Mode.TILL) showTill();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (mode == Mode.PAYMENT || mode == Mode.CLOSE_SHIFT) return; // leave through the on-screen buttons
        if (mode == Mode.TILL) lock();
        else deviceMenu();
    }

    @Override
    protected void onSync() {
        if (!staffSignedIn()) {
            if (mode != Mode.LOGIN) showLogin();
            return;
        }
        if (shift == null) {
            if (mode != Mode.OPEN_SHIFT) loadShift();
            return;
        }
        if (mode == null || mode == Mode.LOGIN) {
            showTill();
            return;
        }
        if (mode != Mode.TILL) return;
        updateStatus();
        renderQueue();
        Catalog c = catalog();
        if (c != null && c != shownCatalog) {
            shownCatalog = c;
            renderCategories();
            renderMenu();
            requestQuote();
        }
    }

    private void setRoot(Mode m, View v) {
        mode = m;
        root.removeAllViews();
        root.addView(v, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    /** Common handling for errors from staff calls. Returns true if it was handled here. */
    private boolean handled(String code) {
        if (sessionEnded(code)) {
            showLogin();
            return true;
        }
        if ("NO_SHIFT".equals(code)) {
            shift = null;
            loadShift();
            return true;
        }
        return false;
    }

    // ================================================================ sign-in and shift
    private void showLogin() {
        dismissDialog();
        shift = null;
        setRoot(Mode.LOGIN, staffLoginView("Till: " + Api.deviceName(), false, () -> {
            mode = null;
            onSync();
        }));
    }

    private void lock() {
        ask("Lock the till?", "The shift stays open. The next cashier signs in with their PIN.", "Lock",
                () -> signOut(this::showLogin));
    }

    private void loadShift() {
        if (shiftLoading) return;
        shiftLoading = true;
        call(() -> Api.get("/api/shift"), (r, error, code) -> {
            shiftLoading = false;
            if (error != null) {
                if (!handled(code)) toast(error);
                return;
            }
            shift = r.optJSONObject("shift");
            if (shift == null) showOpenShift();
            else showTill();
        });
    }

    private void showOpenShift() {
        LinearLayout col = vertical();
        col.setBackground(bordered(WHITE, LINE, 12));
        col.setPadding(dp(28), dp(24), dp(28), dp(24));
        col.addView(tv("Open the till", 26, INK, true));
        col.addView(tv("Hello " + Api.staffName() + ". Count the cash in the drawer before the first sale.", 16, MUTED, false), top(MATCH, 6));
        final EditText amount = numberField("Cash in the drawer (Rp)");
        col.addView(amount, top(MATCH, 18));
        LinearLayout quick = horizontal();
        for (final int v : new int[]{200000, 300000, 500000}) {
            TextView b = outlineButton(rp(v), INK, 15);
            b.setOnClickListener(x -> amount.setText(String.valueOf(v)));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP, 1);
            p.setMargins(0, 0, dp(8), 0);
            quick.addView(b, p);
        }
        col.addView(quick, top(MATCH, 10));
        final TextView err = tv("", 15, RED, false);
        col.addView(err, top(MATCH, 8));
        TextView open = solidButton("Open till", RED, WHITE, 18);
        open.setOnClickListener(v -> {
            final int amt = parseAmount(amount.getText().toString());
            if (amount.getText().toString().trim().isEmpty()) {
                err.setText("Enter the cash you counted, or 0.");
                return;
            }
            call(() -> {
                JSONObject b = new JSONObject();
                b.put("openingFloat", amt);
                return Api.post("/api/shift/open", b);
            }, (r, error, code) -> {
                if (error != null) {
                    if (!handled(code)) err.setText(error);
                    return;
                }
                shift = r.optJSONObject("shift");
                showTill();
            });
        });
        col.addView(open, top(MATCH, 8));
        TextView out = outlineButton("Sign out", MUTED, 15);
        out.setOnClickListener(v -> signOut(this::showLogin));
        col.addView(out, top(MATCH, 10));
        setRoot(Mode.OPEN_SHIFT, centeredPage(col, 520));
    }

    // ================================================================ till
    private void showTill() {
        dismissDialog();
        wide = screenWidthDp() >= 900;
        LinearLayout page = vertical();
        page.setBackgroundColor(PAPER);
        page.addView(topBar(), new LinearLayout.LayoutParams(MATCH, dp(60)));
        page.addView(divider(LINE), new LinearLayout.LayoutParams(MATCH, dp(1)));

        LinearLayout body = wide ? horizontal() : vertical();
        if (wide) {
            ScrollView qs = new ScrollView(this);
            queueBox = vertical();
            queueBox.setPadding(dp(12), dp(12), dp(12), dp(12));
            qs.addView(queueBox);
            body.addView(qs, new LinearLayout.LayoutParams(dp(250), MATCH));
            body.addView(divider(LINE), new LinearLayout.LayoutParams(dp(1), MATCH));
        } else {
            queueBox = null;
            LinearLayout strip = horizontal();
            strip.setPadding(dp(10), dp(8), dp(10), dp(8));
            toPayBtn = outlineButton("", AMBER, 15);
            readyBtn = outlineButton("", GREEN, 15);
            toPayBtn.setOnClickListener(v -> queueDialog(true));
            readyBtn.setOnClickListener(v -> queueDialog(false));
            strip.addView(toPayBtn, weightLp(8));
            strip.addView(readyBtn, weightLp(0));
            page.addView(strip, new LinearLayout.LayoutParams(MATCH, WRAP));
        }

        LinearLayout menuSide = vertical();
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        catRow = horizontal();
        catRow.setPadding(dp(10), dp(10), dp(10), dp(4));
        hs.addView(catRow);
        menuSide.addView(hs, new LinearLayout.LayoutParams(MATCH, WRAP));
        menuScroll = new ScrollView(this);
        menuGrid = vertical();
        menuGrid.setPadding(dp(8), dp(4), dp(8), dp(8));
        menuScroll.addView(menuGrid);
        menuSide.addView(menuScroll, new LinearLayout.LayoutParams(MATCH, 0, 1));

        View ticket = buildTicket();
        if (wide) {
            body.addView(menuSide, new LinearLayout.LayoutParams(0, MATCH, 1));
            body.addView(divider(LINE), new LinearLayout.LayoutParams(dp(1), MATCH));
            body.addView(ticket, new LinearLayout.LayoutParams(dp(380), MATCH));
        } else {
            body.addView(menuSide, new LinearLayout.LayoutParams(MATCH, 0, 5));
            body.addView(divider(LINE), new LinearLayout.LayoutParams(MATCH, dp(1)));
            body.addView(ticket, new LinearLayout.LayoutParams(MATCH, 0, 6));
        }
        page.addView(body, new LinearLayout.LayoutParams(MATCH, 0, 1));
        setRoot(Mode.TILL, page);

        shownCatalog = catalog();
        updateStatus();
        renderQueue();
        renderCategories();
        renderMenu();
        renderTicket();
        requestQuote();
    }

    private LinearLayout.LayoutParams weightLp(int rightMarginDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP, 1);
        p.rightMargin = dp(rightMarginDp);
        return p;
    }

    private View topBar() {
        LinearLayout bar = horizontal();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(WHITE);
        bar.setPadding(dp(16), 0, dp(10), 0);
        LinearLayout name = vertical();
        TextView store = tv(storeName(), 18, INK, true);
        name.addView(store);
        statusTv = tv("", 13, MUTED, false);
        statusTv.setSingleLine(true);
        statusTv.setEllipsize(TextUtils.TruncateAt.END);
        name.addView(statusTv);
        name.setOnLongClickListener(v -> {
            deviceMenu();
            return true;
        });
        bar.addView(name, new LinearLayout.LayoutParams(0, WRAP, 1));
        bar.addView(barButton("Find order", v -> findOrder()));
        bar.addView(barButton("Held", v -> heldOrders()));
        bar.addView(barButton("Drawer", v -> drawer()));
        bar.addView(barButton("Lock", v -> lock()));
        return bar;
    }

    private TextView barButton(String label, View.OnClickListener l) {
        TextView b = outlineButton(label, INK, 15);
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams p = wrap();
        p.leftMargin = dp(8);
        b.setLayoutParams(p);
        return b;
    }

    private void updateStatus() {
        if (statusTv == null || mode != Mode.TILL) return;
        if (!sync().online()) {
            statusTv.setText("Offline: reconnecting to the store server");
            statusTv.setTextColor(AMBER);
            return;
        }
        statusTv.setTextColor(MUTED);
        String since = shift == null ? "" : "  ·  shift since " + timeOf(shift.optLong("openedAt"));
        statusTv.setText(Api.staffName() + "  ·  " + Api.deviceName() + since);
    }

    // ---------------------------------------------------------------- queue
    private List<Order> ordersWith(String status) {
        List<Order> r = new ArrayList<>();
        for (Order o : sync().orders()) if (status.equals(o.status)) r.add(o);
        return r;
    }

    private void renderQueue() {
        List<Order> toPay = ordersWith(Order.AWAITING_PAYMENT);
        List<Order> ready = ordersWith(Order.READY);
        Collections.sort(ready, (a, b) -> Long.compare(a.readyAt, b.readyAt));
        if (queueBox == null) {
            if (toPayBtn != null) {
                toPayBtn.setText("To pay (" + toPay.size() + ")");
                readyBtn.setText("Ready to hand over (" + ready.size() + ")");
            }
            return;
        }
        queueBox.removeAllViews();
        queueBox.addView(tv("To pay (" + toPay.size() + ")", 16, AMBER, true));
        queueBox.addView(tv("Kiosk orders paying at the counter", 13, MUTED, false));
        if (toPay.isEmpty()) queueBox.addView(tv("Nobody is waiting to pay.", 14, MUTED, false), top(MATCH, 8));
        for (final Order o : toPay) queueBox.addView(queueRow(o, rp(o.total) + "  ·  " + minutesSince(o.createdAt) + " min", v -> startPayment(o)), top(MATCH, 8));

        queueBox.addView(tv("Ready to hand over (" + ready.size() + ")", 16, GREEN, true), top(MATCH, 24));
        queueBox.addView(tv("Tap when the customer has the food", 13, MUTED, false));
        if (ready.isEmpty()) queueBox.addView(tv("Nothing ready yet.", 14, MUTED, false), top(MATCH, 8));
        for (final Order o : ready) queueBox.addView(queueRow(o, itemCount(o.itemCount()) + "  ·  ready " + minutesSince(o.readyAt) + " min", v -> handOver(o)), top(MATCH, 8));
    }

    private View queueRow(Order o, String sub, View.OnClickListener l) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(pressableBordered(WHITE, LINE, 8));
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.setMinimumHeight(dp(56));
        row.addView(tv(o.number, 24, INK, true), wrap());
        TextView s = tv(sub, 14, MUTED, false);
        s.setPadding(dp(12), 0, 0, 0);
        row.addView(s, new LinearLayout.LayoutParams(0, WRAP, 1));
        row.setOnClickListener(l);
        return row;
    }

    private void queueDialog(final boolean toPay) {
        final List<Order> list = ordersWith(toPay ? Order.AWAITING_PAYMENT : Order.READY);
        if (list.isEmpty()) {
            toast(toPay ? "Nobody is waiting to pay." : "Nothing is ready yet.");
            return;
        }
        String[] labels = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Order o = list.get(i);
            labels[i] = "Order " + o.number + "  ·  " + (toPay ? rp(o.total) : itemCount(o.itemCount()));
        }
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(toPay ? "Collect payment for" : "Hand over")
                .setItems(labels, (di, which) -> {
                    if (toPay) startPayment(list.get(which));
                    else handOver(list.get(which));
                })
                .setNegativeButton("Close", null)
                .create();
        showImmersive(d, -1);
    }

    private void handOver(final Order o) {
        final int id = o.id;
        call(() -> {
            JSONObject b = new JSONObject();
            b.put("status", Order.COLLECTED);
            return Api.post("/api/orders/" + id + "/status", b);
        }, (r, error, code) -> {
            if (error != null) {
                if (!handled(code)) toast(error);
                return;
            }
            toast("Order " + o.number + " handed over");
        });
    }

    // ---------------------------------------------------------------- menu
    private void renderCategories() {
        Catalog c = catalog();
        if (c == null || catRow == null) return;
        boolean known = false;
        for (Catalog.Category cat : c.categories) if (cat.id == selectedCategory) known = true;
        if (!known) selectedCategory = c.categories.isEmpty() ? -1 : c.categories.get(0).id;
        catRow.removeAllViews();
        for (final Catalog.Category cat : c.categories) {
            boolean on = cat.id == selectedCategory;
            TextView t = tv(cat.name, 16, on ? WHITE : INK, true);
            t.setGravity(Gravity.CENTER);
            t.setBackground(on ? pressable(INK, 8) : pressableBordered(WHITE, LINE, 8));
            t.setPadding(dp(18), dp(12), dp(18), dp(12));
            t.setOnClickListener(v -> {
                selectedCategory = cat.id;
                renderCategories();
                renderMenu();
            });
            LinearLayout.LayoutParams p = wrap();
            p.rightMargin = dp(8);
            catRow.addView(t, p);
        }
    }

    private void renderMenu() {
        Catalog c = catalog();
        if (c == null || menuGrid == null) return;
        menuGrid.removeAllViews();
        List<Catalog.Product> items = c.productsIn(selectedCategory);
        float widthDp = wide ? screenWidthDp() - 250 - 380 : screenWidthDp();
        int cols = Math.max(2, (int) ((widthDp - 16) / 150));
        LinearLayout row = null;
        for (int i = 0; i < items.size(); i++) {
            if (i % cols == 0) {
                row = horizontal();
                menuGrid.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
            }
            LinearLayout.LayoutParams p = margins(0, MATCH, 4);
            p.weight = 1;
            row.addView(menuTile(c, items.get(i)), p);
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

    private View menuTile(final Catalog c, final Catalog.Product p) {
        LinearLayout t = vertical();
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        t.setMinimumHeight(dp(88));
        t.setBackground(pressableBordered(WHITE, LINE, 8));
        TextView n = tv(p.name, 16, INK, true);
        n.setMaxLines(2);
        n.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(n, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout priceRow = horizontal();
        priceRow.setGravity(Gravity.CENTER_VERTICAL);
        if (p.hasPromoPrice()) {
            TextView was = tv(rp(p.price), 13, MUTED, false);
            was.setPaintFlags(was.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            priceRow.addView(was, wrap());
            TextView now = tv(rp(p.promoPrice), 15, GREEN, true);
            now.setPadding(dp(6), 0, 0, 0);
            priceRow.addView(now, wrap());
        } else {
            priceRow.addView(tv(rp(p.price), 15, INK, false), wrap());
        }
        t.addView(priceRow, top(MATCH, 4));
        if (!c.options(p).isEmpty()) t.addView(tv("Choose option", 12, MUTED, false), top(MATCH, 2));
        t.setOnClickListener(v -> pickProduct(c, p));
        return t;
    }

    private void pickProduct(Catalog c, final Catalog.Product p) {
        final List<Catalog.Option> opts = c.options(p);
        if (opts.isEmpty()) {
            addToCart(p, null);
            return;
        }
        String[] labels = new String[opts.size()];
        for (int i = 0; i < opts.size(); i++) {
            Catalog.Option o = opts.get(i);
            labels[i] = o.label + (o.extra > 0 ? "   +" + rp(o.extra) : "");
        }
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(p.name)
                .setItems(labels, (di, which) -> addToCart(p, opts.get(which)))
                .setNegativeButton("Cancel", null)
                .create();
        showImmersive(d, -1);
    }

    private void addToCart(Catalog.Product p, Catalog.Option o) {
        cart.add(p, o, 1);
        renderTicket();
        requestQuote();
    }

    // ---------------------------------------------------------------- ticket
    private View buildTicket() {
        LinearLayout t = vertical();
        t.setBackgroundColor(WHITE);
        t.setPadding(dp(14), dp(12), dp(14), dp(12));

        LinearLayout seg = horizontal();
        eatInBtn = segment("Eat in", "Eat In");
        takeAwayBtn = segment("Take away", "Take Away");
        seg.addView(eatInBtn, weightLp(8));
        seg.addView(takeAwayBtn, weightLp(0));
        t.addView(seg, new LinearLayout.LayoutParams(MATCH, WRAP));

        ScrollView ls = new ScrollView(this);
        ticketLines = vertical();
        ls.addView(ticketLines);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, 0, 1);
        lp.topMargin = dp(8);
        t.addView(ls, lp);

        LinearLayout actions = horizontal();
        actions.addView(smallAction("Voucher", v -> voucherDialog()), weightLp(6));
        actions.addView(smallAction("Discount", v -> discountDialog()), weightLp(6));
        actions.addView(smallAction("Hold", v -> holdDialog()), weightLp(6));
        actions.addView(smallAction("Clear", v -> {
            if (!cart.isEmpty()) ask("Clear this order?", "All items are removed.", "Clear", () -> {
                cart.clear();
                renderTicket();
            });
        }), weightLp(0));
        t.addView(actions, top(MATCH, 8));

        adjustBox = vertical();
        t.addView(adjustBox, top(MATCH, 6));
        totalsBox = vertical();
        t.addView(divider(LINE), dividerLp());
        t.addView(totalsBox, new LinearLayout.LayoutParams(MATCH, WRAP));
        payBtn = solidButton("Pay", RED, WHITE, 20);
        payBtn.setOnClickListener(v -> pay());
        t.addView(payBtn, top(MATCH, 10));
        return t;
    }

    private TextView segment(String label, final String type) {
        TextView s = tv(label, 16, INK, true);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, dp(10), 0, dp(10));
        s.setOnClickListener(v -> {
            cart.orderType = type;
            cart.changed();
            renderTicket();
            requestQuote();
        });
        return s;
    }

    private TextView smallAction(String label, View.OnClickListener l) {
        TextView b = outlineButton(label, INK, 14);
        b.setPadding(dp(4), dp(8), dp(4), dp(8));
        b.setOnClickListener(l);
        return b;
    }

    private void renderTicket() {
        if (ticketLines == null) return;
        boolean eatIn = "Eat In".equals(cart.orderType);
        eatInBtn.setBackground(eatIn ? rounded(INK, 8) : bordered(WHITE, LINE, 8));
        eatInBtn.setTextColor(eatIn ? WHITE : INK);
        takeAwayBtn.setBackground(!eatIn ? rounded(INK, 8) : bordered(WHITE, LINE, 8));
        takeAwayBtn.setTextColor(!eatIn ? WHITE : INK);

        ticketLines.removeAllViews();
        if (cart.isEmpty()) {
            TextView e = tv("Tap items on the menu to start an order.", 15, MUTED, false);
            e.setPadding(0, dp(20), 0, dp(20));
            ticketLines.addView(e);
        }
        boolean fresh = cart.quoteFresh();
        for (final Cart.Line l : new ArrayList<>(cart.lines)) {
            LinearLayout row = horizontal();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(6), 0, dp(6));
            LinearLayout info = vertical();
            info.addView(tv(l.name, 15, INK, true));
            if (!l.optionLabel.isEmpty()) info.addView(tv(l.optionLabel, 13, MUTED, false));
            Cart.QLine q = fresh ? cart.quote.find(l) : null;
            if (q != null && q.lineDiscount > 0) info.addView(tv(q.campaignName + " −" + rp(q.lineDiscount), 13, GREEN, false));
            row.addView(info, new LinearLayout.LayoutParams(0, WRAP, 1));
            TextView minus = roundButton("−", INK, WHITE);
            TextView plus = roundButton("+", INK, WHITE);
            minus.setOnClickListener(v -> {
                cart.setQty(l, l.qty - 1);
                renderTicket();
                requestQuote();
            });
            plus.setOnClickListener(v -> {
                cart.setQty(l, l.qty + 1);
                renderTicket();
                requestQuote();
            });
            row.addView(minus, new LinearLayout.LayoutParams(dp(40), dp(40)));
            row.addView(centered(String.valueOf(l.qty), 16, INK, true), new LinearLayout.LayoutParams(dp(34), WRAP));
            row.addView(plus, new LinearLayout.LayoutParams(dp(40), dp(40)));
            TextView total = tv(rp(l.listUnitPrice * l.qty), 15, INK, true);
            total.setGravity(Gravity.END);
            row.addView(total, new LinearLayout.LayoutParams(dp(96), WRAP));
            ticketLines.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
        }

        adjustBox.removeAllViews();
        if (!cart.voucherCode.isEmpty()) {
            String msg = !fresh ? "checking…" : cart.quote.voucherMessage;
            adjustBox.addView(adjustRow("Voucher " + cart.voucherCode + ": " + msg, fresh && cart.quote.voucherApplied, () -> {
                cart.voucherCode = "";
                cart.changed();
                renderTicket();
                requestQuote();
            }));
        }
        if (!cart.manualType.isEmpty()) {
            String what = "PCT".equals(cart.manualType) ? cart.manualValue + "% off" : rp(cart.manualValue) + " off";
            String approval = fresh && cart.quote.manualNeedsApproval && !"manager".equals(Api.staffRole()) ? ", manager PIN needed at pay" : "";
            adjustBox.addView(adjustRow("Discount " + what + " (" + cart.manualReason + ")" + approval, true, () -> {
                cart.clearManual();
                cart.changed();
                renderTicket();
                requestQuote();
            }));
        }
        renderTotals();
    }

    private View adjustRow(String text, boolean ok, final Runnable remove) {
        LinearLayout r = horizontal();
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(tv(text, 14, ok ? GREEN : RED, false), new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView x = tv("Remove", 14, MUTED, true);
        x.setPadding(dp(10), dp(8), dp(4), dp(8));
        x.setOnClickListener(v -> remove.run());
        r.addView(x, wrap());
        return r;
    }

    private void renderTotals() {
        totalsBox.removeAllViews();
        if (cart.isEmpty()) {
            payBtn.setText("Pay");
            payBtn.setAlpha(0.4f);
            return;
        }
        if (!cart.quoteFresh()) {
            String why = quoteError != null ? quoteError
                    : cart.quote != null && cart.quotedRevision == cart.revision && !cart.quote.errors.isEmpty()
                    ? TextUtils.join(" ", cart.quote.errors) : "Updating prices…";
            totalsBox.addView(tv(why, 14, quoteError != null ? RED : MUTED, false));
            payBtn.setText("Pay");
            payBtn.setAlpha(0.4f);
            return;
        }
        Cart.Quote q = cart.quote;
        totalsBox.addView(totalRow("Items", rp(q.subtotal), false));
        if (q.campaignDiscount > 0) totalsBox.addView(totalRow("Promotions", "−" + rp(q.campaignDiscount), false));
        if (q.orderDiscount > 0) totalsBox.addView(totalRow(q.hasManual ? "Discount" : "Voucher", "−" + rp(q.orderDiscount), false));
        totalsBox.addView(totalRow("Tax " + q.taxPct + "%", rp(q.tax), false));
        totalsBox.addView(totalRow("Total", rp(q.total), true));
        boolean ok = payable();
        payBtn.setText("Pay " + rp(q.total));
        payBtn.setAlpha(ok ? 1f : 0.4f);
    }

    private boolean payable() {
        return cart.quoteFresh() && sync().online() && (cart.voucherCode.isEmpty() || cart.quote.voucherApplied || cart.quote.hasManual);
    }

    private View totalRow(String label, String value, boolean big) {
        LinearLayout r = horizontal();
        r.setPadding(0, dp(2), 0, dp(2));
        r.addView(tv(label, big ? 20 : 14, big ? INK : MUTED, big), new LinearLayout.LayoutParams(0, WRAP, 1));
        r.addView(tv(value, big ? 20 : 14, INK, big), wrap());
        return r;
    }

    private void requestQuote() {
        handler.removeCallbacks(quoteRunnable);
        if (cart.isEmpty()) return;
        handler.postDelayed(quoteRunnable, 250);
    }

    private void fetchQuote() {
        final int rev = cart.revision;
        final JSONObject body = cart.toJson();
        call(() -> Api.post("/api/quote", body), (r, error, code) -> {
            if (rev != cart.revision) return;
            if (error != null) {
                if (handled(code)) return;
                quoteError = error;
            } else {
                quoteError = null;
                cart.quote = Cart.Quote.parse(r);
                cart.quotedRevision = rev;
            }
            if (mode == Mode.TILL) renderTicket();
        });
    }

    // ---------------------------------------------------------------- voucher, discount, hold
    private void voucherDialog() {
        if (!cart.manualType.isEmpty()) {
            info("Discount already applied", "An order can have a voucher or a cashier discount, not both. Remove the discount first.");
            return;
        }
        final EditText code = new EditText(this);
        code.setHint("Voucher code");
        code.setSingleLine(true);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        code.setText(cart.voucherCode);
        LinearLayout c = dialogCard("Apply a voucher", "The server checks the code, minimum spend and expiry.");
        c.addView(code, top(MATCH, 10));
        final Dialog d = cardDialog(c);
        c.addView(dialogButtons(d, "Apply", v -> {
            cart.voucherCode = code.getText().toString().trim().toUpperCase(Locale.US);
            cart.changed();
            d.dismiss();
            renderTicket();
            requestQuote();
        }), top(MATCH, 16));
        showImmersive(d, dialogWidth());
    }

    private void discountDialog() {
        final String[] type = {cart.manualType.isEmpty() ? "PCT" : cart.manualType};
        LinearLayout c = dialogCard("Cashier discount", "Replaces any voucher. Above " + (catalog() == null ? 10 : catalog().manualPinAbovePct)
                + "% of the order needs a manager PIN when paying.");
        RadioGroup rg = new RadioGroup(this);
        rg.setOrientation(LinearLayout.HORIZONTAL);
        final RadioButton pct = radio("Percent off");
        final RadioButton amt = radio("Amount off (Rp)");
        rg.addView(pct);
        rg.addView(amt);
        rg.check("PCT".equals(type[0]) ? pct.getId() : amt.getId());
        rg.setOnCheckedChangeListener((g, id) -> type[0] = id == pct.getId() ? "PCT" : "AMOUNT");
        c.addView(rg, top(MATCH, 10));
        final EditText value = numberField("Value");
        if (cart.manualValue > 0) value.setText(String.valueOf(cart.manualValue));
        c.addView(value, top(MATCH, 6));
        final EditText reason = new EditText(this);
        reason.setHint("Reason");
        reason.setSingleLine(true);
        reason.setText(cart.manualReason);
        LinearLayout reasons = horizontal();
        for (final String r : new String[]{"Complaint", "Staff meal", "Regular customer"}) {
            TextView chip = outlineButton(r, INK, 13);
            chip.setPadding(dp(8), dp(6), dp(8), dp(6));
            chip.setOnClickListener(v -> reason.setText(r));
            LinearLayout.LayoutParams p = wrap();
            p.rightMargin = dp(6);
            reasons.addView(chip, p);
        }
        c.addView(reasons, top(MATCH, 10));
        c.addView(reason, top(MATCH, 6));
        final TextView err = tv("", 14, RED, false);
        c.addView(err, top(MATCH, 6));
        final Dialog d = cardDialog(c);
        c.addView(dialogButtons(d, "Apply discount", v -> {
            int val = parseAmount(value.getText().toString());
            String why = reason.getText().toString().trim();
            if (val <= 0 || ("PCT".equals(type[0]) && val > 100)) {
                err.setText("PCT".equals(type[0]) ? "Enter a percentage from 1 to 100." : "Enter an amount above 0.");
                return;
            }
            if (why.isEmpty()) {
                err.setText("Give a reason. It appears in the backoffice report.");
                return;
            }
            cart.manualType = type[0];
            cart.manualValue = val;
            cart.manualReason = why;
            cart.approvalPin = "";
            cart.voucherCode = "";
            cart.changed();
            d.dismiss();
            renderTicket();
            requestQuote();
        }), top(MATCH, 14));
        showImmersive(d, dialogWidth());
    }

    private void holdDialog() {
        if (cart.isEmpty()) {
            toast("Nothing to hold");
            return;
        }
        LinearLayout c = dialogCard("Hold this order", "Park it and serve the next customer. Recall it from Held.");
        final EditText label = new EditText(this);
        label.setHint("Name or table, e.g. Table 4");
        label.setSingleLine(true);
        c.addView(label, top(MATCH, 10));
        final Dialog d = cardDialog(c);
        c.addView(dialogButtons(d, "Hold", v -> {
            final JSONObject body = new JSONObject();
            try {
                body.put("label", label.getText().toString().trim());
                JSONObject cj = new JSONObject();
                cj.put("orderType", cart.orderType);
                cj.put("voucherCode", cart.voucherCode);
                cj.put("lines", cart.linesJson());
                body.put("cart", cj);
            } catch (Exception ignored) {
            }
            call(() -> Api.post("/api/held", body), (r, error, code) -> {
                if (error != null) {
                    if (!handled(code)) toast(error);
                    return;
                }
                d.dismiss();
                cart.clear();
                renderTicket();
                toast("Order held");
            });
        }), top(MATCH, 14));
        showImmersive(d, dialogWidth());
    }

    private void heldOrders() {
        call(() -> Api.get("/api/held"), (r, error, code) -> {
            if (error != null) {
                if (!handled(code)) toast(error);
                return;
            }
            final JSONArray held = r.optJSONArray("held");
            if (held == null || held.length() == 0) {
                info("Held orders", "No orders are on hold.");
                return;
            }
            String[] labels = new String[held.length()];
            for (int i = 0; i < held.length(); i++) {
                JSONObject h = held.optJSONObject(i);
                JSONArray lines = h.optJSONObject("cart").optJSONArray("lines");
                int n = 0;
                for (int k = 0; lines != null && k < lines.length(); k++) n += lines.optJSONObject(k).optInt("qty");
                labels[i] = h.optString("label") + "  ·  " + itemCount(n) + "  ·  " + timeOf(h.optLong("createdAt")) + "  ·  " + Order.str(h, "staffName");
            }
            AlertDialog d = new AlertDialog.Builder(this)
                    .setTitle("Recall a held order")
                    .setItems(labels, (di, which) -> {
                        final int id = held.optJSONObject(which).optInt("id");
                        Runnable recall = () -> recallHeld(id);
                        if (cart.isEmpty()) recall.run();
                        else ask("Replace the current order?", "The items on the till now will be cleared.", "Replace", recall);
                    })
                    .setNegativeButton("Close", null)
                    .create();
            showImmersive(d, -1);
        });
    }

    private void recallHeld(final int id) {
        call(() -> Api.post("/api/held/" + id + "/recall", null), (r, error, code) -> {
            if (error != null) {
                if (!handled(code)) toast(error);
                return;
            }
            Catalog c = catalog();
            JSONObject cj = r.optJSONObject("cart");
            cart.clear();
            int missing = 0;
            JSONArray lines = cj == null ? null : cj.optJSONArray("lines");
            for (int i = 0; lines != null && i < lines.length(); i++) {
                JSONObject l = lines.optJSONObject(i);
                Catalog.Product p = c == null ? null : c.product(l.optInt("productId"));
                if (p == null) {
                    missing++;
                    continue;
                }
                Catalog.Option o = l.isNull("optionId") ? null : c.option(p, l.optInt("optionId"));
                cart.add(p, o, l.optInt("qty", 1));
            }
            if (cj != null) {
                cart.orderType = cj.optString("orderType", "Eat In");
                cart.voucherCode = Order.str(cj, "voucherCode");
            }
            cart.changed();
            renderTicket();
            requestQuote();
            toast(missing == 0 ? "Held order recalled" : missing + " item(s) are no longer on the menu and were left out");
        });
    }

    // ================================================================ payment
    private void pay() {
        if (!payable()) {
            if (!cart.isEmpty() && !cart.voucherCode.isEmpty() && cart.quoteFresh() && !cart.quote.voucherApplied) {
                toast("Remove the voucher that does not apply");
            }
            return;
        }
        if (cart.quote.manualNeedsApproval && cart.approvalPin.isEmpty() && !"manager".equals(Api.staffRole())) {
            managerPin("Approve the discount", "This discount is " + Math.round(cart.quote.manualPct) + "% of the order.", pin -> {
                cart.approvalPin = pin;
                showPayment(null, cart.quote.total);
            });
            return;
        }
        showPayment(null, cart.quote.total);
    }

    private void startPayment(Order o) {
        if (mode != Mode.TILL) return;
        if (!cart.isEmpty()) {
            ask("Collect order " + o.number + "?", "The order on the till now stays where it is. You can finish it after.", "Collect",
                    () -> showPayment(o, o.total));
            return;
        }
        showPayment(o, o.total);
    }

    /** Payment screen for the till's cart (existing == null) or a kiosk "pay at counter" order. */
    private void showPayment(final Order existing, final int total) {
        dismissDialog();
        final List<JSONObject> taken = new ArrayList<>();
        final String requestId = newRequestId();

        LinearLayout page = vertical();
        page.setBackgroundColor(PAPER);
        LinearLayout bar = horizontal();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(WHITE);
        bar.setPadding(dp(16), 0, dp(10), 0);
        bar.addView(tv(existing == null ? "Payment" : "Payment for order " + existing.number, 20, INK, true), new LinearLayout.LayoutParams(0, WRAP, 1));
        final TextView back = outlineButton("Back to the order", INK, 15);
        bar.addView(back, wrap());
        page.addView(bar, new LinearLayout.LayoutParams(MATCH, dp(60)));
        page.addView(divider(LINE), new LinearLayout.LayoutParams(MATCH, dp(1)));

        LinearLayout body = wide ? horizontal() : vertical();
        body.setPadding(dp(16), dp(16), dp(16), dp(16));

        // left: what is being paid
        LinearLayout summary = vertical();
        summary.setBackground(bordered(WHITE, LINE, 10));
        summary.setPadding(dp(16), dp(14), dp(16), dp(14));
        summary.addView(tv(existing == null ? (cart.orderType.equals("Eat In") ? "Eat in" : "Take away") : "Kiosk order, " + (existing.orderType.equals("Eat In") ? "eat in" : "take away"), 14, MUTED, true));
        if (existing == null) {
            for (Cart.Line l : cart.lines) summary.addView(totalRow(l.qty + " × " + l.name + (l.optionLabel.isEmpty() ? "" : ", " + l.optionLabel), rp(l.listUnitPrice * l.qty), false));
            if (cart.quote.campaignDiscount > 0) summary.addView(totalRow("Promotions", "−" + rp(cart.quote.campaignDiscount), false));
            if (cart.quote.orderDiscount > 0) summary.addView(totalRow(cart.quote.hasManual ? "Discount" : "Voucher", "−" + rp(cart.quote.orderDiscount), false));
            summary.addView(totalRow("Tax", rp(cart.quote.tax), false));
        } else {
            for (Order.Line l : existing.lines) summary.addView(totalRow(l.qty + " × " + l.name + (l.option.isEmpty() ? "" : ", " + l.option), rp(l.unitPrice * l.qty), false));
            if (existing.campaignDiscount > 0) summary.addView(totalRow("Promotions", "−" + rp(existing.campaignDiscount), false));
            if (existing.voucherDiscount > 0) summary.addView(totalRow("Voucher " + existing.voucherCode, "−" + rp(existing.voucherDiscount), false));
            summary.addView(totalRow("Tax", rp(existing.tax), false));
        }
        summary.addView(divider(LINE), dividerLp());
        summary.addView(totalRow("Total", rp(total), true));

        // right: take payments
        LinearLayout pay = vertical();
        pay.setBackground(bordered(WHITE, LINE, 10));
        pay.setPadding(dp(16), dp(14), dp(16), dp(14));
        final TextView remainingTv = tv("", 30, INK, true);
        pay.addView(tv("Left to pay", 14, MUTED, true));
        pay.addView(remainingTv);
        final LinearLayout takenBox = vertical();
        pay.addView(takenBox, top(MATCH, 6));
        pay.addView(tv("Amount for this payment", 14, INK, true), top(MATCH, 12));
        final EditText amountEt = numberField("Amount");
        pay.addView(amountEt, new LinearLayout.LayoutParams(MATCH, WRAP));
        pay.addView(tv("Change it to split the bill across methods.", 13, MUTED, false));
        final LinearLayout methods = horizontal();
        pay.addView(methods, top(MATCH, 12));
        final LinearLayout cashBox = vertical();
        pay.addView(cashBox, top(MATCH, 8));
        final TextView err = tv("", 15, RED, false);
        pay.addView(err, top(MATCH, 8));

        final int[] remaining = {total};
        final Runnable[] refresh = new Runnable[1];
        final Runnable submit = () -> submitPayment(existing, requestId, taken, err);
        refresh[0] = () -> {
            remainingTv.setText(rp(remaining[0]));
            takenBox.removeAllViews();
            for (JSONObject p : taken) {
                String extra = "Cash".equals(p.optString("method")) && p.optInt("tendered") > p.optInt("amount")
                        ? "  (received " + rp(p.optInt("tendered")) + ")" : p.has("ref") ? "  " + p.optString("ref") : "";
                takenBox.addView(tv(p.optString("method") + "  " + rp(p.optInt("amount")) + extra, 15, GREEN, true));
            }
            amountEt.setText(String.valueOf(remaining[0]));
            back.setText(taken.isEmpty() ? "Back to the order" : "Cancel payment");
            cashBox.removeAllViews();
            if (remaining[0] == 0) submit.run();
        };

        final PaymentSink sink = (method, amount, tendered, ref) -> {
            JSONObject p = new JSONObject();
            try {
                p.put("method", method);
                p.put("amount", amount);
                if (tendered > 0) p.put("tendered", tendered);
                if (ref != null) p.put("ref", ref);
            } catch (Exception ignored) {
            }
            taken.add(p);
            remaining[0] -= amount;
            refresh[0].run();
        };

        for (final String m : new String[]{"Cash", PaymentSim.CARD, PaymentSim.QRIS, PaymentSim.EWALLET}) {
            TextView b = outlineButton(m, INK, 16);
            b.setPadding(dp(6), dp(14), dp(6), dp(14));
            b.setOnClickListener(v -> {
                err.setText("");
                int amt = parseAmount(amountEt.getText().toString());
                if (amt <= 0 || amt > remaining[0]) {
                    err.setText("Enter an amount from Rp 1 to " + rp(remaining[0]) + ".");
                    return;
                }
                if (remaining[0] == 0) return;
                if ("Cash".equals(m)) {
                    cashStep(cashBox, amt, sink);
                } else {
                    cashBox.removeAllViews();
                    PaymentSim.start(this, m, amt, (ok, method, ref, msg) -> {
                        if (ok) sink.take(method, amt, 0, ref);
                        else if (msg != null) err.setText("Payment not completed: " + msg);
                    });
                }
            });
            methods.addView(b, weightLp(m.equals(PaymentSim.EWALLET) ? 0 : 8));
        }

        back.setOnClickListener(v -> {
            if (taken.isEmpty()) {
                showTill();
                return;
            }
            ask("Cancel this payment?", "Payments already taken are voided. In this demo no real money moved.", "Cancel payment", this::showTill);
        });

        if (wide) {
            body.addView(summary, new LinearLayout.LayoutParams(0, WRAP, 1));
            View gap = new View(this);
            body.addView(gap, new LinearLayout.LayoutParams(dp(16), 1));
            body.addView(pay, new LinearLayout.LayoutParams(0, WRAP, 1));
        } else {
            body.addView(pay, new LinearLayout.LayoutParams(MATCH, WRAP));
            body.addView(summary, top(MATCH, 12));
        }
        ScrollView sc = new ScrollView(this);
        sc.addView(body);
        page.addView(sc, new LinearLayout.LayoutParams(MATCH, 0, 1));
        setRoot(Mode.PAYMENT, page);
        refresh[0].run();
    }

    interface PaymentSink {
        void take(String method, int amount, int tendered, String ref);
    }

    private void cashStep(final LinearLayout box, final int amount, final PaymentSink sink) {
        box.removeAllViews();
        box.setBackground(rounded(SAND, 8));
        box.setPadding(dp(12), dp(12), dp(12), dp(12));
        box.addView(tv("Cash: " + rp(amount), 18, INK, true));
        final EditText received = numberField("Cash received");
        final TextView change = tv("", 22, INK, true);
        final TextView take = solidButton("Take cash", INK, WHITE, 17);
        final Runnable update = () -> {
            int got = parseAmount(received.getText().toString());
            boolean ok = got >= amount;
            change.setText(got == 0 ? "" : ok ? "Change: " + rp(got - amount) : "Short by " + rp(amount - got));
            change.setTextColor(ok ? GREEN : RED);
            take.setAlpha(ok ? 1f : 0.4f);
        };
        LinearLayout quick = horizontal();
        List<Integer> q = quickCash(amount);
        for (int i = 0; i < Math.min(4, q.size()); i++) {
            final int v = q.get(i);
            TextView b = outlineButton(v == amount ? "Exact" : rp(v), INK, 14);
            b.setPadding(dp(4), dp(10), dp(4), dp(10));
            b.setOnClickListener(x -> received.setText(String.valueOf(v)));
            quick.addView(b, weightLp(i < 3 ? 6 : 0));
        }
        box.addView(quick, top(MATCH, 8));
        received.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                update.run();
            }
        });
        box.addView(received, top(MATCH, 8));
        box.addView(change, top(MATCH, 4));
        take.setOnClickListener(v -> {
            int got = parseAmount(received.getText().toString());
            if (got < amount) return;
            sink.take("Cash", amount, got, null);
        });
        box.addView(take, top(MATCH, 8));
        update.run();
    }

    private static List<Integer> quickCash(int due) {
        TreeSet<Integer> s = new TreeSet<>();
        s.add(due);
        for (int step : new int[]{10000, 50000, 100000}) s.add(((due + step - 1) / step) * step);
        for (int note : new int[]{50000, 100000}) if (note >= due) s.add(note);
        return new ArrayList<>(s);
    }

    private void submitPayment(final Order existing, String requestId, final List<JSONObject> taken, final TextView err) {
        err.setTextColor(MUTED);
        err.setText("Sending to the kitchen…");
        final JSONArray payments = new JSONArray();
        int change = 0;
        for (JSONObject p : taken) {
            payments.put(p);
            if (p.has("tendered")) change += p.optInt("tendered") - p.optInt("amount");
        }
        final int changeDue = change;
        final JSONObject body;
        final String path;
        if (existing == null) {
            body = cart.toJson();
            path = "/api/orders";
        } else {
            body = new JSONObject();
            path = "/api/orders/" + existing.id + "/pay";
        }
        try {
            body.put("payments", payments);
            if (existing == null) body.put("requestId", requestId);
        } catch (Exception ignored) {
        }
        call(() -> Api.post(path, body), (r, error, code) -> {
            if (error != null) {
                if (handled(code)) return;
                err.setTextColor(RED);
                err.setText("AMOUNT_MISMATCH".equals(code)
                        ? "The total changed while paying (a promotion started or ended). Cancel this payment and charge again."
                        : error);
                return;
            }
            Order o = Order.parse(r);
            if (existing == null) cart.clear();
            showPaid(o, changeDue);
        });
    }

    private void showPaid(final Order o, int change) {
        LinearLayout col = vertical();
        col.setBackground(bordered(WHITE, LINE, 12));
        col.setPadding(dp(28), dp(24), dp(28), dp(24));
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(centered("Paid. Sent to the kitchen.", 20, GREEN, true), new LinearLayout.LayoutParams(MATCH, WRAP));
        col.addView(centered("Order number", 15, MUTED, false), top(MATCH, 16));
        col.addView(centered(o.number, 64, INK, true), new LinearLayout.LayoutParams(MATCH, WRAP));
        if (change > 0) {
            col.addView(centered("Give change", 15, MUTED, false), top(MATCH, 12));
            col.addView(centered(rp(change), 40, INK, true), new LinearLayout.LayoutParams(MATCH, WRAP));
        }
        col.addView(centered(rp(o.total) + " by " + o.paidWith(), 15, MUTED, false), top(MATCH, 12));
        TextView receipt = outlineButton("Show receipt", INK, 15);
        receipt.setOnClickListener(v -> info("Receipt " + o.number, receiptText(o)));
        col.addView(receipt, top(MATCH, 16));
        TextView next = solidButton("Next customer", RED, WHITE, 18);
        next.setOnClickListener(v -> showTill());
        col.addView(next, top(MATCH, 10));
        setRoot(Mode.PAYMENT, centeredPage(col, 480));
    }

    // ================================================================ find, refund, cancel
    private void findOrder() {
        LinearLayout c = dialogCard("Find an order", "Today's orders, newest first. Type a number to filter.");
        final EditText q = numberField("Order number");
        c.addView(q, top(MATCH, 8));
        final LinearLayout list = vertical();
        ScrollView sc = new ScrollView(this);
        sc.addView(list);
        c.addView(sc, new LinearLayout.LayoutParams(MATCH, dp(360)));
        final Dialog d = cardDialog(c);
        final Runnable fill = () -> {
            list.removeAllViews();
            String f = q.getText().toString().trim();
            List<Order> all = new ArrayList<>(sync().orders());
            Collections.reverse(all);
            int shown = 0;
            for (final Order o : all) {
                if (!f.isEmpty() && !o.number.startsWith(f)) continue;
                if (++shown > 60) break;
                LinearLayout row = horizontal();
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(4), dp(10), dp(4), dp(10));
                row.addView(tv(o.number, 20, INK, true), new LinearLayout.LayoutParams(dp(64), WRAP));
                row.addView(tv(timeOf(o.createdAt) + "  ·  " + rp(o.total), 15, INK, false), new LinearLayout.LayoutParams(0, WRAP, 1));
                row.addView(chip(Order.statusLabel(o.status), statusColor(o.status), WHITE, 12), wrap());
                row.setBackground(pressable(WHITE, 6));
                row.setOnClickListener(v -> {
                    d.dismiss();
                    orderDetail(o);
                });
                list.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
                list.addView(divider(LINE), new LinearLayout.LayoutParams(MATCH, dp(1)));
            }
            if (shown == 0) list.addView(tv(f.isEmpty() ? "No orders yet today." : "No order " + f + " today.", 15, MUTED, false), top(MATCH, 12));
        };
        q.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c2) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c2) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                fill.run();
            }
        });
        fill.run();
        TextView close = outlineButton("Close", MUTED, 15);
        close.setOnClickListener(v -> d.dismiss());
        c.addView(close, top(MATCH, 10));
        showImmersive(d, Math.min(screenWidth() - dp(32), dp(560)));
    }

    private void orderDetail(final Order o) {
        LinearLayout c = vertical();
        c.setBackground(rounded(WHITE, 12));
        c.setPadding(dp(22), dp(20), dp(22), dp(16));
        LinearLayout head = horizontal();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(tv("Order " + o.number, 24, INK, true), new LinearLayout.LayoutParams(0, WRAP, 1));
        head.addView(chip(Order.statusLabel(o.status), statusColor(o.status), WHITE, 13), wrap());
        c.addView(head);
        c.addView(tv(("KIOSK".equals(o.source) ? "Kiosk" : "Counter") + " · " + (o.orderType.equals("Eat In") ? "eat in" : "take away")
                + " · " + timeOf(o.createdAt) + (o.staffName.isEmpty() ? "" : " · " + o.staffName), 14, MUTED, false));
        c.addView(divider(LINE), dividerLp());
        for (Order.Line l : o.lines) {
            String refunded = l.refundedQty > 0 ? "  (" + l.refundedQty + " refunded)" : "";
            c.addView(totalRow(l.qty + " × " + l.name + (l.option.isEmpty() ? "" : ", " + l.option) + refunded, rp(l.unitPrice * l.qty), false));
        }
        c.addView(divider(LINE), dividerLp());
        if (o.campaignDiscount + o.voucherDiscount + o.manualDiscount > 0) {
            c.addView(totalRow("Discounts", "−" + rp(o.campaignDiscount + o.voucherDiscount + o.manualDiscount), false));
        }
        c.addView(totalRow("Total", rp(o.total), true));
        for (Order.Payment p : o.payments) {
            c.addView(tv((p.isRefund() ? "Refund  " : "Paid  ") + p.method + "  " + rp(p.amount) + "  " + timeOf(p.at), 14, p.isRefund() ? RED : GREEN, false));
        }
        if (!o.cancelReason.isEmpty()) c.addView(tv("Cancelled: " + o.cancelReason, 14, RED, false));

        final Dialog d = cardDialog(wrapScroll(c));
        LinearLayout actions = vertical();
        if (Order.AWAITING_PAYMENT.equals(o.status)) actions.addView(action("Take payment", true, v -> {
            d.dismiss();
            startPayment(o);
        }));
        if (Order.READY.equals(o.status)) actions.addView(action("Hand over", true, v -> {
            d.dismiss();
            handOver(o);
        }));
        if (o.paid && !Order.CANCELLED.equals(o.status)) actions.addView(action("Refund items", false, v -> {
            d.dismiss();
            refundDialog(o);
        }));
        if (!Order.CANCELLED.equals(o.status)) actions.addView(action(o.paid ? "Cancel and refund everything" : "Cancel order", false, v -> {
            d.dismiss();
            cancelDialog(o);
        }));
        if (o.paid) actions.addView(action("Show receipt", false, v -> info("Receipt " + o.number, receiptText(o))));
        actions.addView(action("Close", false, v -> d.dismiss()));
        c.addView(actions, top(MATCH, 12));
        showImmersive(d, Math.min(screenWidth() - dp(32), dp(520)));
    }

    private TextView action(String label, boolean primary, View.OnClickListener l) {
        TextView b = primary ? solidButton(label, INK, WHITE, 16) : outlineButton(label, INK, 15);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
        p.topMargin = dp(8);
        b.setLayoutParams(p);
        return b;
    }

    private void cancelDialog(final Order o) {
        LinearLayout c = dialogCard("Cancel order " + o.number,
                o.paid ? "Everything paid is refunded to the same methods. A manager PIN is needed." : "The order has not been paid, so nothing is refunded.");
        final EditText reason = reasonField(c, new String[]{"Customer left", "Wrong order", "Duplicate"});
        final TextView err = tv("", 14, RED, false);
        c.addView(err, top(MATCH, 6));
        final Dialog d = cardDialog(c);
        c.addView(dialogButtons(d, "Cancel order", v -> {
            final String why = reason.getText().toString().trim();
            if (why.isEmpty()) {
                err.setText("Give a reason.");
                return;
            }
            d.dismiss();
            withApproval(o.paid, "Approve the cancel", "Order " + o.number + " is paid: " + rp(o.total - o.refunded) + " goes back.", pin -> {
                final JSONObject b = new JSONObject();
                try {
                    b.put("reason", why);
                    if (pin != null) b.put("approvalPin", pin);
                } catch (Exception ignored) {
                }
                call(() -> Api.post("/api/orders/" + o.id + "/cancel", b), (r, error, code) -> {
                    if (error != null) {
                        if (!handled(code)) info("Not cancelled", error);
                        return;
                    }
                    Order done = Order.parse(r);
                    int cash = 0;
                    for (Order.Payment p : done.payments) if (p.isRefund() && "Cash".equals(p.method)) cash += p.amount;
                    info("Order " + o.number + " cancelled", cash > 0 ? "Give back " + rp(cash) + " in cash from the drawer." : "Any card, QRIS or e-wallet payment is refunded automatically.");
                });
            });
        }), top(MATCH, 14));
        showImmersive(d, dialogWidth());
    }

    private void refundDialog(final Order o) {
        final List<String> methods = o.refundableMethods();
        if (methods.isEmpty()) {
            info("Nothing to refund", "Order " + o.number + " has already been refunded in full.");
            return;
        }
        LinearLayout c = dialogCard("Refund items from order " + o.number, "Choose what goes back. The amount includes the order's discounts and tax.");
        final int[] qty = new int[o.lines.size()];
        for (int i = 0; i < o.lines.size(); i++) {
            final int idx = i;
            final Order.Line l = o.lines.get(i);
            if (l.refundable() <= 0) continue;
            LinearLayout row = horizontal();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(tv(l.name + (l.option.isEmpty() ? "" : ", " + l.option), 15, INK, false), new LinearLayout.LayoutParams(0, WRAP, 1));
            final TextView n = centered("0", 16, INK, true);
            TextView minus = roundButton("−", INK, WHITE);
            TextView plus = roundButton("+", INK, WHITE);
            minus.setOnClickListener(v -> {
                if (qty[idx] > 0) n.setText(String.valueOf(--qty[idx]));
            });
            plus.setOnClickListener(v -> {
                if (qty[idx] < l.refundable()) n.setText(String.valueOf(++qty[idx]));
            });
            row.addView(minus, new LinearLayout.LayoutParams(dp(40), dp(40)));
            row.addView(n, new LinearLayout.LayoutParams(dp(36), WRAP));
            row.addView(plus, new LinearLayout.LayoutParams(dp(40), dp(40)));
            c.addView(row, top(MATCH, 6));
        }
        c.addView(tv("Refund to", 14, INK, true), top(MATCH, 12));
        RadioGroup rg = new RadioGroup(this);
        rg.setOrientation(LinearLayout.HORIZONTAL);
        final String[] method = {methods.get(0)};
        for (final String m : methods) {
            RadioButton rb = radio(m);
            rg.addView(rb);
            if (m.equals(method[0])) rg.check(rb.getId());
            rb.setOnClickListener(v -> method[0] = m);
        }
        c.addView(rg);
        final EditText reason = reasonField(c, new String[]{"Cold food", "Wrong item", "Missing item"});
        final TextView err = tv("", 14, RED, false);
        c.addView(err, top(MATCH, 6));
        final Dialog d = cardDialog(wrapScroll(c));
        c.addView(dialogButtons(d, "Refund", v -> {
            final JSONArray lines = new JSONArray();
            try {
                for (int i = 0; i < qty.length; i++) {
                    if (qty[i] <= 0) continue;
                    JSONObject x = new JSONObject();
                    x.put("lineId", o.lines.get(i).id);
                    x.put("qty", qty[i]);
                    lines.put(x);
                }
            } catch (Exception ignored) {
            }
            final String why = reason.getText().toString().trim();
            if (lines.length() == 0) {
                err.setText("Choose at least one item.");
                return;
            }
            if (why.isEmpty()) {
                err.setText("Give a reason.");
                return;
            }
            d.dismiss();
            withApproval(true, "Approve the refund", "Refund from order " + o.number + " to " + method[0] + ".", pin -> {
                final JSONObject b = new JSONObject();
                try {
                    b.put("lines", lines);
                    b.put("method", method[0]);
                    b.put("reason", why);
                    if (pin != null) b.put("approvalPin", pin);
                } catch (Exception ignored) {
                }
                call(() -> Api.post("/api/orders/" + o.id + "/refund", b), (r, error, code) -> {
                    if (error != null) {
                        if (!handled(code)) info("Not refunded", error);
                        return;
                    }
                    int amount = r.optInt("amount");
                    info("Refunded " + rp(amount), "Cash".equals(method[0])
                            ? "Give " + rp(amount) + " back from the drawer."
                            : rp(amount) + " goes back to the customer's " + method[0] + ".");
                });
            });
        }), top(MATCH, 14));
        showImmersive(d, dialogWidth());
    }

    /** Runs the action after a manager PIN, unless no approval is needed or a manager is signed in. */
    private void withApproval(boolean needed, String title, String message, final PinOk action) {
        if (!needed || "manager".equals(Api.staffRole())) {
            action.ok(null);
            return;
        }
        managerPin(title, message, action);
    }

    private String receiptText(Order o) {
        StringBuilder b = new StringBuilder();
        b.append(storeName()).append("  ·  ").append(timeOf(o.createdAt)).append('\n');
        b.append(o.orderType.equals("Eat In") ? "Eat in" : "Take away").append("\n\n");
        for (Order.Line l : o.lines) {
            b.append(l.qty).append(" × ").append(l.name);
            if (!l.option.isEmpty()) b.append(", ").append(l.option);
            b.append("   ").append(rp(l.unitPrice * l.qty)).append('\n');
            if (l.lineDiscount > 0) b.append("   ").append(l.campaignName).append("  −").append(rp(l.lineDiscount)).append('\n');
        }
        if (o.voucherDiscount > 0) b.append("Voucher ").append(o.voucherCode).append("  −").append(rp(o.voucherDiscount)).append('\n');
        if (o.manualDiscount > 0) b.append("Discount (").append(o.manualReason).append(")  −").append(rp(o.manualDiscount)).append('\n');
        b.append("Tax  ").append(rp(o.tax)).append('\n');
        b.append("Total  ").append(rp(o.total)).append("\n\n");
        for (Order.Payment p : o.payments) {
            b.append(p.isRefund() ? "Refund " : "Paid ").append(p.method).append("  ").append(rp(p.amount));
            if (p.tendered > 0) b.append("  (received ").append(rp(p.tendered)).append(", change ").append(rp(p.change)).append(')');
            b.append('\n');
        }
        return b.toString();
    }

    // ================================================================ cash drawer and shift close
    private void drawer() {
        call(() -> Api.get("/api/shift"), (r, error, code) -> {
            if (error != null) {
                if (!handled(code)) toast(error);
                return;
            }
            shift = r.optJSONObject("shift");
            if (shift == null) {
                loadShift();
                return;
            }
            LinearLayout c = dialogCard("Cash drawer", "Shift opened by " + shift.optString("openedBy") + " at " + timeOf(shift.optLong("openedAt")) + ".");
            c.addView(totalRow("Opening cash", rp(shift.optInt("openingFloat")), false), top(MATCH, 8));
            c.addView(totalRow("Cash sales", "+" + rp(shift.optInt("cashSales")), false));
            c.addView(totalRow("Cash refunds", "−" + rp(shift.optInt("cashRefunds")), false));
            c.addView(totalRow("Cash in", "+" + rp(shift.optInt("cashIn")), false));
            c.addView(totalRow("Cash out", "−" + rp(shift.optInt("cashOut")), false));
            c.addView(divider(LINE), dividerLp());
            c.addView(totalRow("Should be in the drawer", rp(shift.optInt("expectedCash")), true));
            final Dialog d = cardDialog(c);
            LinearLayout row = horizontal();
            TextView in = outlineButton("Cash in", INK, 15);
            in.setOnClickListener(v -> {
                d.dismiss();
                cashMove("IN");
            });
            TextView out = outlineButton("Cash out", INK, 15);
            out.setOnClickListener(v -> {
                d.dismiss();
                cashMove("OUT");
            });
            row.addView(in, weightLp(8));
            row.addView(out, weightLp(0));
            c.addView(row, top(MATCH, 14));
            TextView close = solidButton("Close shift", INK, WHITE, 16);
            close.setOnClickListener(v -> {
                d.dismiss();
                showCloseShift();
            });
            c.addView(close, top(MATCH, 8));
            TextView done = outlineButton("Done", MUTED, 15);
            done.setOnClickListener(v -> d.dismiss());
            c.addView(done, top(MATCH, 8));
            showImmersive(d, dialogWidth());
        });
    }

    private void cashMove(final String type) {
        LinearLayout c = dialogCard(type.equals("IN") ? "Put cash in the drawer" : "Take cash out of the drawer",
                type.equals("IN") ? "For example, more change from the safe." : "For example, paying a supplier.");
        final EditText amount = numberField("Amount (Rp)");
        c.addView(amount, top(MATCH, 8));
        final EditText reason = reasonField(c, type.equals("IN") ? new String[]{"Change top-up"} : new String[]{"Supplier", "Bank drop"});
        final TextView err = tv("", 14, RED, false);
        c.addView(err, top(MATCH, 6));
        final Dialog d = cardDialog(c);
        c.addView(dialogButtons(d, "Save", v -> {
            final JSONObject b = new JSONObject();
            try {
                b.put("type", type);
                b.put("amount", parseAmount(amount.getText().toString()));
                b.put("reason", reason.getText().toString().trim());
            } catch (Exception ignored) {
            }
            call(() -> Api.post("/api/shift/cash", b), (r, error, code) -> {
                if (error != null) {
                    if (!handled(code)) err.setText(error);
                    return;
                }
                shift = r.optJSONObject("shift");
                d.dismiss();
                toast("Saved");
            });
        }), top(MATCH, 14));
        showImmersive(d, dialogWidth());
    }

    private void showCloseShift() {
        if (shift == null) return;
        final int expected = shift.optInt("expectedCash");
        LinearLayout col = vertical();
        col.setBackground(bordered(WHITE, LINE, 12));
        col.setPadding(dp(24), dp(20), dp(24), dp(20));
        col.addView(tv("Close the shift", 26, INK, true));
        col.addView(tv("Count every note and coin in the drawer. Enter how many of each you have.", 15, MUTED, false), top(MATCH, 4));
        final int[] counts = new int[NOTES.length];
        final TextView countedTv = tv("", 22, INK, true);
        final TextView diffTv = tv("", 18, INK, true);
        final Runnable update = () -> {
            int total = 0;
            for (int i = 0; i < NOTES.length; i++) total += NOTES[i] * counts[i];
            countedTv.setText("Counted " + rp(total));
            int diff = total - expected;
            diffTv.setText(diff == 0 ? "The drawer balances." : diff < 0 ? "Short by " + rp(-diff) : "Over by " + rp(diff));
            diffTv.setTextColor(diff == 0 ? GREEN : diff < 0 ? RED : AMBER);
        };
        LinearLayout grid = vertical();
        for (int i = 0; i < NOTES.length; i++) {
            final int idx = i;
            LinearLayout row = horizontal();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(tv(rp(NOTES[i]), 16, INK, true), new LinearLayout.LayoutParams(dp(120), WRAP));
            final EditText n = numberField("0");
            n.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {
                }

                @Override
                public void onTextChanged(CharSequence s, int a, int b, int c) {
                }

                @Override
                public void afterTextChanged(Editable s) {
                    counts[idx] = Math.min(10000, parseAmount(s.toString()));
                    update.run();
                }
            });
            row.addView(n, new LinearLayout.LayoutParams(dp(110), WRAP));
            grid.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
        }
        col.addView(grid, top(MATCH, 10));
        col.addView(divider(LINE), dividerLp());
        col.addView(totalRow("Should be in the drawer", rp(expected), false));
        col.addView(countedTv);
        col.addView(diffTv);
        final EditText note = new EditText(this);
        note.setHint("Note (optional), e.g. why it is short");
        col.addView(note, top(MATCH, 8));
        final TextView err = tv("", 14, RED, false);
        col.addView(err, top(MATCH, 6));
        TextView close = solidButton("Close shift and sign out", RED, WHITE, 17);
        close.setOnClickListener(v -> {
            int counted = 0;
            for (int i = 0; i < NOTES.length; i++) counted += NOTES[i] * counts[i];
            final JSONObject b = new JSONObject();
            try {
                b.put("countedCash", counted);
                b.put("note", note.getText().toString().trim());
            } catch (Exception ignored) {
            }
            call(() -> Api.post("/api/shift/close", b), (r, error, code) -> {
                if (error != null) {
                    if (!handled(code)) err.setText(error);
                    return;
                }
                JSONObject s = r.optJSONObject("shift");
                int diff = s == null ? 0 : s.optInt("difference");
                shift = null;
                signOut(() -> {
                    showLogin();
                    info("Shift closed", (diff == 0 ? "The drawer balanced." : diff < 0 ? "The drawer was short by " + rp(-diff) + "." : "The drawer was over by " + rp(diff) + ".")
                            + "\nThe full shift report is in the backoffice under Reports, Shifts and cash.");
                });
            });
        });
        col.addView(close, top(MATCH, 10));
        TextView back = outlineButton("Back to the till", MUTED, 15);
        back.setOnClickListener(v -> showTill());
        col.addView(back, top(MATCH, 8));
        update.run();
        setRoot(Mode.CLOSE_SHIFT, centeredPage(col, 520));
    }

    // ================================================================ small builders
    private LinearLayout dialogCard(String title, String sub) {
        LinearLayout c = vertical();
        c.setBackground(rounded(WHITE, 12));
        c.setPadding(dp(22), dp(20), dp(22), dp(16));
        c.addView(tv(title, 20, INK, true));
        if (sub != null) c.addView(tv(sub, 14, MUTED, false), top(MATCH, 4));
        return c;
    }

    private View dialogButtons(final Dialog d, String okLabel, View.OnClickListener ok) {
        LinearLayout row = horizontal();
        TextView cancel = outlineButton("Cancel", MUTED, 15);
        cancel.setOnClickListener(v -> d.dismiss());
        TextView go = solidButton(okLabel, INK, WHITE, 16);
        go.setOnClickListener(ok);
        row.addView(cancel, weightLp(8));
        row.addView(go, weightLp(0));
        return row;
    }

    private EditText reasonField(LinearLayout c, String[] quick) {
        final EditText reason = new EditText(this);
        reason.setHint("Reason");
        reason.setSingleLine(true);
        LinearLayout chips = horizontal();
        for (final String r : quick) {
            TextView chip = outlineButton(r, INK, 13);
            chip.setPadding(dp(8), dp(6), dp(8), dp(6));
            chip.setOnClickListener(v -> reason.setText(r));
            LinearLayout.LayoutParams p = wrap();
            p.rightMargin = dp(6);
            chips.addView(chip, p);
        }
        c.addView(chips, top(MATCH, 10));
        c.addView(reason, top(MATCH, 4));
        return reason;
    }

    private EditText numberField(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        e.setFontFeatureSettings("tnum");
        return e;
    }

    private RadioButton radio(String label) {
        RadioButton rb = new RadioButton(this);
        rb.setId(View.generateViewId());
        rb.setText(label);
        rb.setTextColor(INK);
        rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        rb.setButtonTintList(ColorStateList.valueOf(INK));
        rb.setPadding(dp(4), dp(8), dp(16), dp(8));
        return rb;
    }

    private ScrollView wrapScroll(View v) {
        ScrollView sc = new ScrollView(this);
        sc.addView(v);
        return sc;
    }

    private ScrollView centeredPage(View col, int maxWidthDp) {
        LinearLayout outer = vertical();
        outer.setGravity(Gravity.CENTER);
        outer.setPadding(dp(16), dp(24), dp(16), dp(24));
        outer.addView(col, new LinearLayout.LayoutParams(Math.min(screenWidth() - dp(32), dp(maxWidthDp)), WRAP));
        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(true);
        sc.setBackgroundColor(PAPER);
        sc.addView(outer, new FrameLayout.LayoutParams(MATCH, WRAP));
        return sc;
    }

    private int dialogWidth() {
        return Math.min(screenWidth() - dp(32), dp(480));
    }

    private static int parseAmount(String s) {
        String digits = s == null ? "" : s.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) return 0;
        if (digits.length() > 9) return 999_999_999;
        return Integer.parseInt(digits);
    }
}
