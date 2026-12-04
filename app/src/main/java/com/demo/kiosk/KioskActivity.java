package com.demo.kiosk;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AlphaAnimation;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Customer self-order kiosk: welcome → menu → review → pay (card / QRIS / at counter) → order number. */
public class KioskActivity extends BaseActivity {

    static final long IDLE_TIMEOUT_MS = 90_000L;

    enum Screen { WELCOME, MENU, CART, PAYMENT, PROCESSING, DONE }

    private FrameLayout root;
    private final List<Order.Line> cart = new ArrayList<>();
    private Screen current = Screen.WELCOME;
    private String orderType = "Eat In";
    private int selectedCategory = 0;

    // menu screen views
    private LinearLayout gridHost;
    private ScrollView itemScroll;
    private TextView catTitle, cartCountTv, cartTotalTv, reviewBtn;
    private final List<LinearLayout> catViews = new ArrayList<>();

    // cart screen views
    private LinearLayout cartList;
    private TextView subtotalTv, taxTv, totalTv, checkoutBtn;

    private final Runnable idleTimeout = new Runnable() {
        @Override
        public void run() {
            if (current == Screen.MENU || current == Screen.CART || current == Screen.PAYMENT) {
                cart.clear();
                toast("Session timed out — starting over");
                showWelcome();
            }
        }
    };

    // ---------------------------------------------------------------- lifecycle
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        root = new FrameLayout(this);
        root.setBackgroundColor(CREAM);
        setContentView(root);
        showWelcome();
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        resetIdle();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        switch (current) {
            case WELCOME:
                showWelcome();
                break;
            case MENU:
                showMenu();
                break;
            case CART:
                showCart();
                break;
            case PAYMENT:
                showPayment();
                break;
            default:
                break;
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        switch (current) {
            case WELCOME:
                confirmExit();
                break;
            case MENU:
                confirmStartOver();
                break;
            case CART:
                showMenu();
                break;
            case PAYMENT:
                showCart();
                break;
            case DONE:
                showWelcome();
                break;
            default:
                break;
        }
    }

    private void setScreen(Screen s, View v) {
        handler.removeCallbacksAndMessages(null);
        current = s;
        root.removeAllViews();
        root.addView(v, new FrameLayout.LayoutParams(MATCH, MATCH));
        AlphaAnimation fade = new AlphaAnimation(0f, 1f);
        fade.setDuration(220);
        v.startAnimation(fade);
        resetIdle();
    }

    private void resetIdle() {
        handler.removeCallbacks(idleTimeout);
        handler.postDelayed(idleTimeout, IDLE_TIMEOUT_MS);
    }

    // ================================================================ 1. WELCOME
    private void showWelcome() {
        dismissDialog();
        cart.clear();
        selectedCategory = 0;

        LinearLayout col = vertical();
        col.setGravity(Gravity.CENTER);
        col.setPadding(dp(24), dp(32), dp(24), dp(32));

        TextView demo = chip("DEMO APP", YELLOW, INK, 12);
        demo.setOnLongClickListener(v -> {
            confirmExit();
            return true;
        });
        col.addView(demo, wrap());

        TextView logo = centered("🍔", 110, INK, false);
        col.addView(logo, top(WRAP, 20));
        pulse(logo);

        col.addView(centered("Bun & Run", 54, WHITE, true), wrap());
        TextView sub = tv("SELF-ORDER KIOSK", 18, YELLOW, true);
        sub.setLetterSpacing(0.25f);
        col.addView(sub, wrap());

        col.addView(centered("Where will you eat today?", 24, WHITE, false), top(WRAP, 44));

        LinearLayout choices = horizontal();
        choices.setGravity(Gravity.CENTER);
        int cardW = Math.min(dp(230), (screenWidth() - dp(88)) / 2);
        choices.addView(choiceCard("🍽️", "Eat In"), cardLp(cardW));
        choices.addView(choiceCard("🛍️", "Take Away"), cardLp(cardW));
        col.addView(choices, top(WRAP, 16));

        col.addView(centered("Touch an option to start your order", 16, 0xDDFFFFFF, false), top(WRAP, 24));
        col.addView(centered("Demo app for testing only. No real orders are placed and no payments are taken.",
                12, 0xAAFFFFFF, false), top(WRAP, 36));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(RED);
        scroll.addView(col, new FrameLayout.LayoutParams(MATCH, WRAP));
        setScreen(Screen.WELCOME, scroll);
    }

    private View choiceCard(String emoji, final String label) {
        LinearLayout c = vertical();
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(16), dp(24), dp(16), dp(24));
        c.setBackground(pressable(WHITE, 24));
        c.setElevation(dp(6));
        c.addView(centered(emoji, 60, INK, false), wrap());
        c.addView(centered(label, 24, INK, true), wrap());
        c.setOnClickListener(v -> {
            orderType = label;
            selectedCategory = 0;
            cart.clear();
            showMenu();
        });
        return c;
    }

    private LinearLayout.LayoutParams cardLp(int w) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, WRAP);
        p.setMargins(dp(10), dp(10), dp(10), dp(10));
        return p;
    }

    // ================================================================ 2. MENU
    private void showMenu() {
        LinearLayout page = vertical();
        page.setBackgroundColor(CREAM);
        page.addView(topBar("Bun & Run", null, null), new LinearLayout.LayoutParams(MATCH, dp(64)));

        LinearLayout body = horizontal();

        ScrollView catScroll = new ScrollView(this);
        catScroll.setBackgroundColor(SAND);
        catScroll.setVerticalScrollBarEnabled(false);
        LinearLayout cats = vertical();
        cats.setPadding(0, dp(8), 0, dp(8));
        catViews.clear();
        for (int i = 0; i < MenuData.CATS.length; i++) {
            final int idx = i;
            LinearLayout c = vertical();
            c.setGravity(Gravity.CENTER);
            c.setPadding(dp(4), dp(12), dp(4), dp(12));
            c.addView(centered(MenuData.CAT_EMOJI[i], 28, INK, false), wrap());
            c.addView(centered(MenuData.CATS[i], 13, INK, true), wrap());
            c.setOnClickListener(v -> {
                selectedCategory = idx;
                refreshCategories();
                renderGrid();
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
            p.setMargins(dp(6), dp(3), dp(6), dp(3));
            cats.addView(c, p);
            catViews.add(c);
        }
        catScroll.addView(cats);
        body.addView(catScroll, new LinearLayout.LayoutParams(dp(catWidthDp()), MATCH));

        itemScroll = new ScrollView(this);
        LinearLayout itemsCol = vertical();
        itemsCol.setPadding(dp(10), dp(14), dp(10), dp(14));
        catTitle = tv("", 26, INK, true);
        catTitle.setPadding(dp(6), 0, 0, dp(4));
        itemsCol.addView(catTitle, wrap());
        gridHost = vertical();
        itemsCol.addView(gridHost, new LinearLayout.LayoutParams(MATCH, WRAP));
        itemScroll.addView(itemsCol);
        body.addView(itemScroll, new LinearLayout.LayoutParams(0, MATCH, 1));

        page.addView(body, new LinearLayout.LayoutParams(MATCH, 0, 1));
        page.addView(bottomBar(), new LinearLayout.LayoutParams(MATCH, WRAP));

        setScreen(Screen.MENU, page);
        refreshCategories();
        renderGrid();
        updateCartBar();
    }

    private int catWidthDp() {
        return screenWidthDp() < 600 ? 92 : 120;
    }

    private void refreshCategories() {
        for (int i = 0; i < catViews.size(); i++) {
            LinearLayout c = catViews.get(i);
            boolean on = i == selectedCategory;
            if (on) c.setBackground(rounded(WHITE, 14));
            else c.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000), null, rounded(WHITE, 14)));
            ((TextView) c.getChildAt(1)).setTextColor(on ? RED : INK);
        }
    }

    private void renderGrid() {
        gridHost.removeAllViews();
        catTitle.setText(MenuData.CAT_EMOJI[selectedCategory] + "  " + MenuData.CATS[selectedCategory]);
        List<MenuData.Item> items = MenuData.itemsIn(selectedCategory);
        int cols = Math.max(2, Math.min(5, (int) ((screenWidthDp() - catWidthDp() - 20) / 170)));
        LinearLayout row = null;
        for (int i = 0; i < items.size(); i++) {
            if (i % cols == 0) {
                row = horizontal();
                gridHost.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
            }
            LinearLayout.LayoutParams p = margins(0, MATCH, 6);
            p.weight = 1;
            row.addView(itemCard(items.get(i)), p);
        }
        int rem = items.size() % cols;
        if (row != null && rem != 0) {
            for (int k = rem; k < cols; k++) {
                LinearLayout.LayoutParams p = margins(0, 1, 6);
                p.weight = 1;
                row.addView(new View(this), p);
            }
        }
        itemScroll.scrollTo(0, 0);
    }

    private View itemCard(final MenuData.Item it) {
        LinearLayout c = vertical();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(10), dp(10), dp(10), dp(14));
        c.setBackground(pressable(WHITE, 18));
        c.setElevation(dp(2));

        FrameLayout topBox = new FrameLayout(this);
        topBox.addView(centered(it.emoji, 50, INK, false), new FrameLayout.LayoutParams(MATCH, dp(84)));
        if (it.popular) {
            topBox.addView(chip("POPULAR", YELLOW, INK, 10),
                    new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.START));
        }
        c.addView(topBox, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView n = centered(it.name, 16, INK, true);
        n.setMinLines(2);
        n.setMaxLines(2);
        n.setEllipsize(TextUtils.TruncateAt.END);
        c.addView(n, new LinearLayout.LayoutParams(MATCH, WRAP));
        c.addView(tv(rp(it.price), 17, RED, true), top(WRAP, 4));

        TextView add = chip("+  Add", RED, WHITE, 14);
        add.setPadding(dp(18), dp(6), dp(18), dp(6));
        c.addView(add, top(WRAP, 8));

        c.setOnClickListener(v -> showItemDialog(it));
        return c;
    }

    private View bottomBar() {
        LinearLayout b = horizontal();
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setBackgroundColor(WHITE);
        b.setElevation(dp(10));
        b.setPadding(dp(20), dp(12), dp(16), dp(12));

        LinearLayout info = vertical();
        cartCountTv = tv("", 14, MUTED, false);
        cartTotalTv = tv("", 22, INK, true);
        info.addView(cartCountTv);
        info.addView(cartTotalTv);
        b.addView(info, new LinearLayout.LayoutParams(0, WRAP, 1));

        reviewBtn = solidButton("Review Order  ›", RED, WHITE, 18);
        reviewBtn.setOnClickListener(v -> {
            if (!cart.isEmpty()) showCart();
        });
        b.addView(reviewBtn, wrap());
        return b;
    }

    private void updateCartBar() {
        if (cartCountTv == null || current != Screen.MENU) return;
        int n = cartQty();
        cartCountTv.setText(n == 0 ? "Your order is empty" : "🛒  " + itemCount(n));
        cartTotalTv.setText(rp(subtotal()));
        reviewBtn.setEnabled(n > 0);
        reviewBtn.setAlpha(n > 0 ? 1f : 0.4f);
    }

    // ---------------------------------------------------------------- item dialog
    private void showItemDialog(final MenuData.Item it) {
        final MenuData.Opt[] opts = MenuData.optionsFor(it.cat);
        final int[] sel = {0};
        final int[] qty = {1};

        LinearLayout c = vertical();
        c.setBackground(rounded(WHITE, 24));
        c.setPadding(dp(24), dp(24), dp(24), dp(20));

        LinearLayout head = horizontal();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(tv(it.emoji, 60, INK, false), wrap());
        LinearLayout info = vertical();
        info.setPadding(dp(16), 0, 0, 0);
        info.addView(tv(it.name, 22, INK, true));
        info.addView(tv(it.desc, 14, MUTED, false));
        info.addView(tv(rp(it.price), 18, RED, true));
        head.addView(info, new LinearLayout.LayoutParams(0, WRAP, 1));
        c.addView(head);

        final TextView addBtn = solidButton("", RED, WHITE, 17);
        final Runnable refresh = () -> {
            int unit = it.price + (opts.length > 0 ? opts[sel[0]].extra : 0);
            addBtn.setText("Add to Order · " + rp(unit * qty[0]));
        };

        if (opts.length > 0) {
            c.addView(tv(it.cat == 4 ? "Choose a size" : "Choose an option", 16, INK, true), top(WRAP, 20));
            RadioGroup rg = new RadioGroup(this);
            final int[] ids = new int[opts.length];
            for (int i = 0; i < opts.length; i++) {
                RadioButton rb = new RadioButton(this);
                ids[i] = View.generateViewId();
                rb.setId(ids[i]);
                rb.setText(opts[i].label + (opts[i].extra > 0 ? "   +" + rp(opts[i].extra) : ""));
                rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                rb.setTextColor(INK);
                rb.setButtonTintList(ColorStateList.valueOf(RED));
                rb.setPadding(dp(8), dp(10), dp(8), dp(10));
                rg.addView(rb, new RadioGroup.LayoutParams(MATCH, WRAP));
            }
            rg.check(ids[0]);
            rg.setOnCheckedChangeListener((g, checkedId) -> {
                for (int i = 0; i < ids.length; i++) {
                    if (ids[i] == checkedId) sel[0] = i;
                }
                refresh.run();
            });
            c.addView(rg, new LinearLayout.LayoutParams(MATCH, WRAP));
        }

        LinearLayout qRow = horizontal();
        qRow.setGravity(Gravity.CENTER_VERTICAL);
        qRow.addView(tv("Quantity", 16, INK, true), new LinearLayout.LayoutParams(0, WRAP, 1));
        final TextView qtyTv = centered("1", 22, INK, true);
        TextView minus = roundButton("−", RED, WHITE);
        TextView plus = roundButton("+", RED, WHITE);
        minus.setOnClickListener(v -> {
            if (qty[0] > 1) {
                qty[0]--;
                qtyTv.setText(String.valueOf(qty[0]));
                refresh.run();
            }
        });
        plus.setOnClickListener(v -> {
            if (qty[0] < 20) {
                qty[0]++;
                qtyTv.setText(String.valueOf(qty[0]));
                refresh.run();
            }
        });
        qRow.addView(minus, new LinearLayout.LayoutParams(dp(48), dp(48)));
        qRow.addView(qtyTv, new LinearLayout.LayoutParams(dp(56), WRAP));
        qRow.addView(plus, new LinearLayout.LayoutParams(dp(48), dp(48)));
        c.addView(qRow, top(MATCH, 16));

        ScrollView sv = new ScrollView(this);
        sv.addView(c);
        final Dialog d = cardDialog(sv);

        LinearLayout btns = horizontal();
        TextView cancel = outlineButton("Cancel", INK, 16);
        cancel.setOnClickListener(v -> d.dismiss());
        LinearLayout.LayoutParams cp = wrap();
        cp.rightMargin = dp(12);
        btns.addView(cancel, cp);
        addBtn.setOnClickListener(v -> {
            addToCart(it, opts.length > 0 ? opts[sel[0]] : null, qty[0]);
            d.dismiss();
            updateCartBar();
            toast(qty[0] + " × " + it.name + " added");
        });
        btns.addView(addBtn, new LinearLayout.LayoutParams(0, WRAP, 1));
        c.addView(btns, top(MATCH, 24));
        refresh.run();

        showImmersive(d, Math.min(screenWidth() - dp(32), dp(520)));
    }

    private void addToCart(MenuData.Item it, MenuData.Opt opt, int qty) {
        String optLabel = opt == null ? null : opt.label;
        for (Order.Line l : cart) {
            if (l.itemId.equals(it.id) && TextUtils.equals(l.option, optLabel)) {
                l.qty += qty;
                return;
            }
        }
        cart.add(new Order.Line(it, opt, qty));
    }

    private void confirmStartOver() {
        if (cart.isEmpty()) {
            showWelcome();
            return;
        }
        ask("Start over?", "Your current order will be cleared.", "Start Over", this::showWelcome);
    }

    // ================================================================ 3. CART
    private void showCart() {
        dismissDialog();
        LinearLayout page = vertical();
        page.setBackgroundColor(CREAM);
        page.addView(topBar("Your Order", "‹ Menu", this::showMenu), new LinearLayout.LayoutParams(MATCH, dp(64)));

        ScrollView sc = new ScrollView(this);
        cartList = vertical();
        cartList.setPadding(dp(16), dp(16), dp(16), dp(16));
        sc.addView(cartList);
        page.addView(sc, new LinearLayout.LayoutParams(MATCH, 0, 1));

        LinearLayout sum = vertical();
        sum.setBackgroundColor(WHITE);
        sum.setElevation(dp(10));
        sum.setPadding(dp(20), dp(14), dp(20), dp(16));
        subtotalTv = tv("", 16, INK, false);
        taxTv = tv("", 16, INK, false);
        totalTv = tv("", 22, INK, true);
        sum.addView(summaryRow("Subtotal", subtotalTv, false));
        sum.addView(summaryRow("Tax (PB1 10%)", taxTv, false));
        sum.addView(summaryRow("Total", totalTv, true));

        LinearLayout btns = horizontal();
        TextView more = outlineButton("+ Add More", RED, 16);
        more.setOnClickListener(v -> showMenu());
        LinearLayout.LayoutParams mp = wrap();
        mp.rightMargin = dp(12);
        btns.addView(more, mp);
        checkoutBtn = solidButton("", RED, WHITE, 18);
        checkoutBtn.setOnClickListener(v -> showPayment());
        btns.addView(checkoutBtn, new LinearLayout.LayoutParams(0, WRAP, 1));
        sum.addView(btns, top(MATCH, 12));
        page.addView(sum, new LinearLayout.LayoutParams(MATCH, WRAP));

        setScreen(Screen.CART, page);
        renderCartLines();
        updateSummary();
    }

    private void renderCartLines() {
        cartList.removeAllViews();
        cartList.addView(tv(typeEmoji(orderType) + "  " + orderType + "  ·  " + itemCount(cartQty()), 16, MUTED, true),
                bottom(MATCH, 10));
        for (final Order.Line l : cart) {
            LinearLayout row = horizontal();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(rounded(WHITE, 16));
            row.setPadding(dp(14), dp(12), dp(10), dp(12));

            row.addView(tv(l.emoji, 36, INK, false), wrap());

            LinearLayout info = vertical();
            info.setPadding(dp(12), 0, dp(8), 0);
            info.addView(tv(l.name, 17, INK, true));
            if (l.option != null) info.addView(tv(l.option, 14, MUTED, false));
            info.addView(tv(rp(l.unitPrice) + " each", 13, MUTED, false));
            info.addView(tv(rp(l.total()), 17, RED, true));
            row.addView(info, new LinearLayout.LayoutParams(0, WRAP, 1));

            TextView minus = roundButton("−", RED, WHITE);
            TextView plus = roundButton("+", RED, WHITE);
            minus.setOnClickListener(v -> changeQty(l, -1));
            plus.setOnClickListener(v -> changeQty(l, 1));
            row.addView(minus, new LinearLayout.LayoutParams(dp(40), dp(40)));
            row.addView(centered(String.valueOf(l.qty), 18, INK, true), new LinearLayout.LayoutParams(dp(40), WRAP));
            row.addView(plus, new LinearLayout.LayoutParams(dp(40), dp(40)));

            TextView rm = tv("✕", 20, MUTED, false);
            rm.setPadding(dp(14), dp(6), dp(6), dp(6));
            rm.setOnClickListener(v -> changeQty(l, -l.qty));
            row.addView(rm, wrap());

            cartList.addView(row, bottom(MATCH, 10));
        }
    }

    private void changeQty(Order.Line l, int delta) {
        l.qty += delta;
        if (l.qty <= 0) cart.remove(l);
        if (cart.isEmpty()) {
            toast("Your order is empty");
            showMenu();
            return;
        }
        renderCartLines();
        updateSummary();
    }

    private void updateSummary() {
        subtotalTv.setText(rp(subtotal()));
        taxTv.setText(rp(Order.taxOf(subtotal())));
        totalTv.setText(rp(total()));
        checkoutBtn.setText("Checkout · " + rp(total()));
    }

    private View summaryRow(String label, TextView value, boolean bold) {
        LinearLayout r = horizontal();
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(3), 0, dp(3));
        r.addView(tv(label, bold ? 20 : 16, bold ? INK : MUTED, bold), new LinearLayout.LayoutParams(0, WRAP, 1));
        r.addView(value, wrap());
        return r;
    }

    // ================================================================ 4. PAYMENT
    private void showPayment() {
        dismissDialog();
        LinearLayout page = vertical();
        page.setBackgroundColor(CREAM);
        page.addView(topBar("Payment", "‹ Order", this::showCart), new LinearLayout.LayoutParams(MATCH, dp(64)));

        LinearLayout col = vertical();
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(tv("Total to pay", 18, MUTED, false), wrap());
        col.addView(tv(rp(total()), 44, INK, true), wrap());
        col.addView(tv(typeEmoji(orderType) + "  " + orderType + "  ·  " + itemCount(cartQty()), 15, MUTED, false), wrap());
        col.addView(tv("How would you like to pay?", 22, INK, true), top(WRAP, 28));

        col.addView(payOption("💳", "Debit / Credit Card", "Tap, or insert and enter your PIN",
                () -> payCashless(PaymentSim.CARD)), top(MATCH, 14));
        col.addView(payOption("📱", "QRIS", "Scan with any e-wallet or mobile banking app",
                () -> payCashless(PaymentSim.QRIS)), top(MATCH, 12));
        col.addView(payOption("💵", "Pay at Counter", "Pay with cash or card at the front counter",
                () -> submitOrder(false, "", "")), top(MATCH, 12));

        col.addView(centered("Demo mode: payments are simulated.", 13, MUTED, false), top(MATCH, 20));

        page.addView(centeredScroll(col, 600, false), new LinearLayout.LayoutParams(MATCH, 0, 1));
        setScreen(Screen.PAYMENT, page);
    }

    private View payOption(String emoji, String title, String sub, final Runnable action) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(pressable(WHITE, 18));
        row.setElevation(dp(2));
        row.setPadding(dp(20), dp(18), dp(20), dp(18));
        row.addView(tv(emoji, 38, INK, false), wrap());
        LinearLayout info = vertical();
        info.setPadding(dp(16), 0, dp(8), 0);
        info.addView(tv(title, 20, INK, true));
        info.addView(tv(sub, 14, MUTED, false));
        row.addView(info, new LinearLayout.LayoutParams(0, WRAP, 1));
        row.addView(tv("›", 32, RED, true), wrap());
        row.setOnClickListener(v -> action.run());
        return row;
    }

    private void payCashless(String method) {
        // PROCESSING stops the idle timer while the simulator is open.
        current = Screen.PROCESSING;
        handler.removeCallbacks(idleTimeout);
        PaymentSim.start(this, method, total(), (ok, m, ref, msg) -> {
            if (ok) {
                submitOrder(true, m, ref);
            } else {
                current = Screen.PAYMENT;
                resetIdle();
                if (msg != null) toast("Payment not completed: " + msg);
            }
        });
    }

    private void submitOrder(final boolean paid, final String method, final String ref) {
        Order o = new Order();
        o.source = Order.SRC_KIOSK;
        o.orderType = orderType;
        o.paid = paid;
        o.paymentMethod = paid ? method : "";
        o.paymentRef = paid ? ref : "";
        for (Order.Line l : cart) o.lines.add(l.copy());

        showMessage("⏳", "Sending your order…", null, true);
        store().create(o, (r, err) -> {
            if (r != null) {
                cart.clear();
                showDone(r);
            } else {
                showSendError(paid, method, ref, err);
            }
        });
    }

    private void showSendError(final boolean paid, final String method, final String ref, String err) {
        LinearLayout col = message("⚠️", "We couldn't send your order",
                (paid ? "Your payment was approved (ref " + ref + "). Please don't pay again. Tap Retry, or ask a staff member.\n\n"
                        : "") + err, false);
        TextView retry = solidButton("Retry", RED, WHITE, 18);
        retry.setOnClickListener(v -> submitOrder(paid, method, ref));
        col.addView(retry, top(MATCH, 24));
        if (!paid) {
            TextView back = outlineButton("Back", INK, 16);
            back.setOnClickListener(v -> showPayment());
            col.addView(back, top(MATCH, 12));
        }
        setScreen(Screen.PROCESSING, centeredScroll(col, 520, true));
    }

    private void showMessage(String emoji, String title, String sub, boolean spinner) {
        setScreen(Screen.PROCESSING, centeredScroll(message(emoji, title, sub, spinner), 520, true));
    }

    private LinearLayout message(String emoji, String title, String sub, boolean spinner) {
        LinearLayout col = vertical();
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(centered(emoji, 72, INK, false), wrap());
        col.addView(centered(title, 26, INK, true), top(MATCH, 8));
        if (sub != null) col.addView(centered(sub, 16, MUTED, false), top(MATCH, 8));
        if (spinner) {
            ProgressBar pb = new ProgressBar(this);
            pb.setIndeterminateTintList(ColorStateList.valueOf(RED));
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(dp(56), dp(56));
            pp.topMargin = dp(20);
            col.addView(pb, pp);
        }
        return col;
    }

    // ================================================================ 5. DONE
    private void showDone(Order r) {
        dismissDialog();
        LinearLayout col = vertical();
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView check = centered(r.paid ? "✓" : "!", 56, WHITE, true);
        check.setBackground(oval(r.paid ? GREEN : YELLOW));
        col.addView(check, new LinearLayout.LayoutParams(dp(110), dp(110)));

        col.addView(tv("Thank you!", 34, INK, true), top(WRAP, 14));
        col.addView(centered(r.paid ? "Payment approved · " + r.paymentMethod
                        : "Please pay at the counter. Show them your order number.",
                17, r.paid ? GREEN : RED_DARK, true), top(MATCH, 4));

        col.addView(tv("Your order number", 18, MUTED, false), top(WRAP, 24));
        TextView num = centered(r.number, 72, INK, true);
        num.setBackground(rounded(YELLOW, 20));
        num.setPadding(dp(36), dp(2), dp(36), dp(2));
        col.addView(num, top(WRAP, 6));

        col.addView(centered(r.paid
                        ? "📺  Watch the Order Ready screen. Your number turns green when your food is ready."
                        : "💵  Your order goes to the kitchen as soon as you've paid.",
                16, INK, false), top(MATCH, 16));

        LinearLayout rc = vertical();
        rc.setBackground(rounded(WHITE, 16));
        rc.setPadding(dp(20), dp(16), dp(20), dp(16));
        TextView rh = centered("RECEIPT · DEMO", 14, MUTED, true);
        rh.setLetterSpacing(0.15f);
        rc.addView(rh, new LinearLayout.LayoutParams(MATCH, WRAP));
        rc.addView(centered("Bun & Run Kiosk  ·  " + timeOf(r.createdAt), 13, MUTED, false),
                new LinearLayout.LayoutParams(MATCH, WRAP));
        rc.addView(divider(LINE), dividerLp());
        for (Order.Line l : r.lines) {
            rc.addView(receiptRow(l.qty + " × " + l.name + (l.option != null ? "\n     " + l.option : ""),
                    rp(l.total()), false));
        }
        rc.addView(divider(LINE), dividerLp());
        rc.addView(receiptRow("Subtotal", rp(r.subtotal()), false));
        rc.addView(receiptRow("Tax (PB1 10%)", rp(r.tax()), false));
        rc.addView(receiptRow("Total", rp(r.total()), true));
        rc.addView(receiptRow("Payment", r.paid ? r.paymentMethod + "\n" + r.paymentRef : "Pay at counter (unpaid)", false));
        rc.addView(receiptRow("Order type", r.orderType, false));
        col.addView(rc, top(MATCH, 24));

        TextView again = solidButton("Start New Order", RED, WHITE, 18);
        again.setOnClickListener(v -> showWelcome());
        col.addView(again, top(MATCH, 20));

        TextView countdown = tv("", 14, MUTED, false);
        col.addView(countdown, top(WRAP, 10));

        setScreen(Screen.DONE, centeredScroll(col, 520, true));
        startCountdown(countdown, 30, "Returning to the start screen in %ds", this::showWelcome);
    }

    private View receiptRow(String label, String value, boolean bold) {
        LinearLayout row = horizontal();
        row.setPadding(0, dp(3), 0, dp(3));
        row.addView(tv(label, bold ? 18 : 15, INK, bold), new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView v = tv(value, bold ? 18 : 15, INK, bold);
        v.setGravity(Gravity.END);
        row.addView(v, wrap());
        return row;
    }

    // ================================================================ shared pieces
    private View topBar(String title, String backLabel, final Runnable backAction) {
        LinearLayout bar = horizontal();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(RED);
        bar.setPadding(dp(12), 0, dp(12), 0);
        if (backLabel != null) {
            TextView back = outlineButton(backLabel, WHITE, 15);
            back.setOnClickListener(v -> backAction.run());
            LinearLayout.LayoutParams p = wrap();
            p.rightMargin = dp(12);
            bar.addView(back, p);
        }
        TextView t = tv(title, 22, WHITE, true);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(t, new LinearLayout.LayoutParams(0, WRAP, 1));

        TextView type = chip(typeEmoji(orderType) + " " + orderType, YELLOW, INK, 14);
        LinearLayout.LayoutParams tp = wrap();
        tp.rightMargin = dp(10);
        bar.addView(type, tp);

        TextView over = outlineButton("Start Over", WHITE, 15);
        over.setOnClickListener(v -> confirmStartOver());
        bar.addView(over, wrap());
        return bar;
    }

    private ScrollView centeredScroll(LinearLayout col, int maxWidthDp, boolean centerVertically) {
        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(true);
        sc.setBackgroundColor(CREAM);
        LinearLayout outer = vertical();
        outer.setGravity(centerVertically ? Gravity.CENTER : Gravity.CENTER_HORIZONTAL);
        outer.setPadding(dp(16), dp(28), dp(16), dp(28));
        int w = Math.min(screenWidth() - dp(32), dp(maxWidthDp));
        outer.addView(col, new LinearLayout.LayoutParams(w, WRAP));
        sc.addView(outer, new FrameLayout.LayoutParams(MATCH, WRAP));
        return sc;
    }

    private void startCountdown(final TextView label, int seconds, final String fmt, final Runnable onDone) {
        final int[] left = {seconds};
        Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (left[0] <= 0) {
                    onDone.run();
                    return;
                }
                label.setText(String.format(java.util.Locale.US, fmt, left[0]));
                left[0]--;
                handler.postDelayed(this, 1000);
            }
        };
        tick.run();
    }

    private int cartQty() {
        int n = 0;
        for (Order.Line l : cart) n += l.qty;
        return n;
    }

    private int subtotal() {
        int s = 0;
        for (Order.Line l : cart) s += l.total();
        return s;
    }

    private int total() {
        return subtotal() + Order.taxOf(subtotal());
    }
}
