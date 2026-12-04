package com.demo.kiosk;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Paint;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AlphaAnimation;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Customer self-order kiosk: welcome → menu → review (server quote, voucher) → pay → order number. */
public class KioskActivity extends BaseActivity {

    static final long IDLE_TIMEOUT_MS = 90_000L;

    enum Screen { CONNECTING, WELCOME, MENU, CART, PAYMENT, PROCESSING, DONE }

    private FrameLayout root;
    private TextView offlineBar;
    private final Cart cart = new Cart();
    private Screen current = Screen.CONNECTING;
    private int selectedCategory = 0; // 0 = Popular
    private Catalog shownCatalog;
    private String quoteError;
    private String checkoutId;

    // menu screen views
    private LinearLayout gridHost;
    private ScrollView itemScroll;
    private TextView catTitle, cartCountTv, cartTotalTv, reviewBtn;
    private final List<LinearLayout> catViews = new ArrayList<>();
    private final List<Integer> catIds = new ArrayList<>();

    // cart screen views
    private LinearLayout cartList, summaryBox;
    private TextView checkoutBtn;

    private final Runnable idleTimeout = () -> {
        if (current == Screen.MENU || current == Screen.CART || current == Screen.PAYMENT) {
            cart.clear();
            toast("Session timed out, starting over");
            showWelcome();
        }
    };

    private final Runnable quoteRunnable = this::fetchQuote;

    // ---------------------------------------------------------------- lifecycle
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        root = new FrameLayout(this);
        root.setBackgroundColor(PAPER);
        setContentView(root);
        offlineBar = centered("Ordering is paused while this kiosk reconnects to the store.", 16, WHITE, true);
        offlineBar.setBackgroundColor(AMBER);
        offlineBar.setPadding(dp(12), dp(12), dp(12), dp(12));
        showConnecting();
    }

    @Override
    protected void onSync() {
        Catalog c = catalog();
        offlineBar.setVisibility(sync().online() ? View.GONE : View.VISIBLE);
        if (c == null) return;
        if (current == Screen.CONNECTING) {
            shownCatalog = c;
            showWelcome();
            return;
        }
        if (c != shownCatalog) {
            shownCatalog = c;
            if (current == Screen.MENU) {
                renderCategories();
                renderGrid();
            } else if (current == Screen.CART) {
                requestQuote();
            }
        }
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
            case CONNECTING:
                deviceMenu();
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
        root.addView(offlineBar, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM));
        offlineBar.setVisibility(sync().online() || s == Screen.CONNECTING ? View.GONE : View.VISIBLE);
        AlphaAnimation fade = new AlphaAnimation(0f, 1f);
        fade.setDuration(180);
        v.startAnimation(fade);
        resetIdle();
    }

    private void resetIdle() {
        handler.removeCallbacks(idleTimeout);
        handler.postDelayed(idleTimeout, IDLE_TIMEOUT_MS);
    }

    // ================================================================ 0. CONNECTING
    private void showConnecting() {
        LinearLayout col = message("Connecting to the store…", "This kiosk is loading the menu from the store server.", true);
        col.getChildAt(0).setOnLongClickListener(v -> {
            deviceMenu();
            return true;
        });
        setScreen(Screen.CONNECTING, centeredScroll(col, 520, true));
    }

    // ================================================================ 1. WELCOME
    private void showWelcome() {
        dismissDialog();
        cart.clear();
        selectedCategory = 0;

        LinearLayout col = vertical();
        col.setGravity(Gravity.CENTER);
        col.setPadding(dp(24), dp(40), dp(24), dp(40));

        TextView brand = centered(storeName(), 60, WHITE, true);
        brand.setOnLongClickListener(v -> {
            deviceMenu();
            return true;
        });
        col.addView(brand, wrap());
        col.addView(centered("Order here and pay by card or QRIS", 20, YELLOW, true), top(WRAP, 4));
        col.addView(centered("Where will you eat today?", 26, WHITE, false), top(WRAP, 56));

        LinearLayout choices = horizontal();
        choices.setGravity(Gravity.CENTER);
        int cardW = Math.min(dp(280), (screenWidth() - dp(88)) / 2);
        choices.addView(choiceCard("Eat in", "We bring it to your table"), cardLp(cardW));
        choices.addView(choiceCard("Take away", "Packed to go"), cardLp(cardW));
        col.addView(choices, top(WRAP, 18));

        col.addView(centered("Demo app: no real orders are placed and no real payments are taken.", 13, 0xCCFFFFFF, false), top(WRAP, 48));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(RED);
        scroll.addView(col, new FrameLayout.LayoutParams(MATCH, WRAP));
        setScreen(Screen.WELCOME, scroll);
    }

    private View choiceCard(final String label, String sub) {
        LinearLayout c = vertical();
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(16), dp(36), dp(16), dp(36));
        c.setBackground(pressable(WHITE, 12));
        c.addView(centered(label, 30, INK, true), wrap());
        c.addView(centered(sub, 16, MUTED, false), top(WRAP, 6));
        c.setOnClickListener(v -> {
            cart.clear();
            cart.orderType = label.equals("Eat in") ? "Eat In" : "Take Away";
            selectedCategory = 0;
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
        page.setBackgroundColor(PAPER);
        page.addView(topBar(storeName(), null, null), new LinearLayout.LayoutParams(MATCH, dp(64)));
        Catalog c = catalog();
        if (c != null && !c.banners.isEmpty()) {
            TextView banner = tv(TextUtils.join("   ·   ", c.banners), 16, INK, true);
            banner.setBackgroundColor(YELLOW);
            banner.setPadding(dp(20), dp(10), dp(20), dp(10));
            page.addView(banner, new LinearLayout.LayoutParams(MATCH, WRAP));
        }

        LinearLayout body = horizontal();
        ScrollView catScroll = new ScrollView(this);
        catScroll.setBackgroundColor(SAND);
        catScroll.setVerticalScrollBarEnabled(false);
        LinearLayout cats = vertical();
        cats.setPadding(0, dp(8), 0, dp(8));
        catScroll.addView(cats);
        body.addView(catScroll, new LinearLayout.LayoutParams(dp(catWidthDp()), MATCH));
        catsHost = cats;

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
        renderCategories();
        renderGrid();
        updateCartBar();
    }

    private LinearLayout catsHost;

    private int catWidthDp() {
        return screenWidthDp() < 600 ? 96 : 128;
    }

    private void renderCategories() {
        Catalog c = catalog();
        if (c == null || catsHost == null) return;
        catsHost.removeAllViews();
        catViews.clear();
        catIds.clear();
        catIds.add(0);
        for (Catalog.Category cat : c.categories) catIds.add(cat.id);
        if (!catIds.contains(selectedCategory)) selectedCategory = 0;
        for (final int id : catIds) {
            String name = id == 0 ? "Popular" : nameOf(c, id);
            LinearLayout v = vertical();
            v.setGravity(Gravity.CENTER);
            v.setPadding(dp(4), dp(12), dp(4), dp(12));
            String pic = c.categoryPicture(id);
            if (!pic.isEmpty()) v.addView(centered(pic, 30, INK, false), wrap());
            TextView label = centered(name, 14, INK, true);
            v.addView(label, wrap());
            v.setTag(label);
            v.setOnClickListener(x -> {
                selectedCategory = id;
                styleCategories();
                renderGrid();
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
            p.setMargins(dp(6), dp(3), dp(6), dp(3));
            catsHost.addView(v, p);
            catViews.add(v);
        }
        styleCategories();
    }

    private static String nameOf(Catalog c, int categoryId) {
        for (Catalog.Category cat : c.categories) if (cat.id == categoryId) return cat.name;
        return "";
    }

    private void styleCategories() {
        for (int i = 0; i < catViews.size(); i++) {
            LinearLayout v = catViews.get(i);
            boolean on = catIds.get(i) == selectedCategory;
            v.setBackground(on ? rounded(WHITE, 10) : new RippleDrawable(ColorStateList.valueOf(0x22000000), null, rounded(WHITE, 10)));
            ((TextView) v.getTag()).setTextColor(on ? RED : INK);
        }
    }

    private void renderGrid() {
        Catalog c = catalog();
        if (c == null || gridHost == null) return;
        gridHost.removeAllViews();
        catTitle.setText(selectedCategory == 0 ? "Popular" : nameOf(c, selectedCategory));
        List<Catalog.Product> items = c.productsIn(selectedCategory);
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
        if (items.isEmpty()) {
            gridHost.addView(tv("Nothing in this category right now.", 18, MUTED, false), top(MATCH, 20));
        }
        itemScroll.scrollTo(0, 0);
    }

    private View itemCard(final Catalog.Product p) {
        LinearLayout c = vertical();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(10), dp(12), dp(10), dp(14));
        c.setBackground(pressableBordered(WHITE, LINE, 12));
        c.addView(centered(p.picture, 52, INK, false), new LinearLayout.LayoutParams(MATCH, dp(84)));
        TextView n = centered(p.name, 17, INK, true);
        n.setMinLines(2);
        n.setMaxLines(2);
        n.setEllipsize(TextUtils.TruncateAt.END);
        c.addView(n, new LinearLayout.LayoutParams(MATCH, WRAP));
        if (p.hasPromoPrice()) {
            TextView was = tv(rp(p.price), 14, MUTED, false);
            was.setPaintFlags(was.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            c.addView(was, top(WRAP, 4));
            c.addView(tv(rp(p.promoPrice), 18, RED, true), wrap());
        } else {
            c.addView(tv(rp(p.price), 18, INK, true), top(WRAP, 4));
        }
        if (!p.promoLabel.isEmpty()) c.addView(chip(p.promoLabel, YELLOW, INK, 12), top(WRAP, 6));
        c.setOnClickListener(v -> showItemDialog(p));
        return c;
    }

    private View bottomBar() {
        LinearLayout b = horizontal();
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setBackgroundColor(WHITE);
        b.setPadding(dp(20), dp(12), dp(16), dp(12));
        LinearLayout info = vertical();
        cartCountTv = tv("", 15, MUTED, false);
        cartTotalTv = tv("", 22, INK, true);
        info.addView(cartCountTv);
        info.addView(cartTotalTv);
        b.addView(info, new LinearLayout.LayoutParams(0, WRAP, 1));
        reviewBtn = solidButton("Review order", RED, WHITE, 18);
        reviewBtn.setOnClickListener(v -> {
            if (!cart.isEmpty()) showCart();
        });
        b.addView(reviewBtn, wrap());
        LinearLayout wrapper = vertical();
        wrapper.addView(divider(LINE), new LinearLayout.LayoutParams(MATCH, dp(1)));
        wrapper.addView(b, new LinearLayout.LayoutParams(MATCH, WRAP));
        return wrapper;
    }

    private void updateCartBar() {
        if (cartCountTv == null || current != Screen.MENU) return;
        int n = cart.count();
        cartCountTv.setText(n == 0 ? "Your order is empty" : "Your order: " + itemCount(n));
        cartTotalTv.setText(n == 0 ? "" : rp(cart.listSubtotal()));
        reviewBtn.setEnabled(n > 0);
        reviewBtn.setAlpha(n > 0 ? 1f : 0.4f);
    }

    // ---------------------------------------------------------------- item dialog
    private void showItemDialog(final Catalog.Product p) {
        final List<Catalog.Option> opts = catalog().options(p);
        final int[] sel = {0};
        final int[] qty = {1};

        LinearLayout c = vertical();
        c.setBackground(rounded(WHITE, 16));
        c.setPadding(dp(24), dp(24), dp(24), dp(20));

        LinearLayout head = horizontal();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(tv(p.picture, 56, INK, false), wrap());
        LinearLayout info = vertical();
        info.setPadding(dp(16), 0, 0, 0);
        info.addView(tv(p.name, 24, INK, true));
        if (!p.description.isEmpty()) info.addView(tv(p.description, 15, MUTED, false));
        info.addView(tv(rp(p.price) + (p.promoLabel.isEmpty() ? "" : "   " + p.promoLabel), 18, INK, true));
        head.addView(info, new LinearLayout.LayoutParams(0, WRAP, 1));
        c.addView(head);

        final TextView addBtn = solidButton("", RED, WHITE, 18);
        final Runnable refresh = () -> {
            int unit = p.price + (opts.isEmpty() ? 0 : opts.get(sel[0]).extra);
            addBtn.setText("Add to order: " + rp(unit * qty[0]));
        };

        if (!opts.isEmpty()) {
            c.addView(tv("Choose one", 16, INK, true), top(WRAP, 20));
            RadioGroup rg = new RadioGroup(this);
            final int[] ids = new int[opts.size()];
            for (int i = 0; i < opts.size(); i++) {
                Catalog.Option o = opts.get(i);
                RadioButton rb = new RadioButton(this);
                ids[i] = View.generateViewId();
                rb.setId(ids[i]);
                rb.setText(o.label + (o.extra > 0 ? "   +" + rp(o.extra) : ""));
                rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
                rb.setTextColor(INK);
                rb.setButtonTintList(ColorStateList.valueOf(INK));
                rb.setPadding(dp(8), dp(12), dp(8), dp(12));
                rg.addView(rb, new RadioGroup.LayoutParams(MATCH, WRAP));
            }
            rg.check(ids[0]);
            rg.setOnCheckedChangeListener((g, checkedId) -> {
                for (int i = 0; i < ids.length; i++) if (ids[i] == checkedId) sel[0] = i;
                refresh.run();
            });
            c.addView(rg, new LinearLayout.LayoutParams(MATCH, WRAP));
        }

        LinearLayout qRow = horizontal();
        qRow.setGravity(Gravity.CENTER_VERTICAL);
        qRow.addView(tv("How many?", 16, INK, true), new LinearLayout.LayoutParams(0, WRAP, 1));
        final TextView qtyTv = centered("1", 24, INK, true);
        TextView minus = roundButton("−", INK, WHITE);
        TextView plus = roundButton("+", INK, WHITE);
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
        qRow.addView(minus, new LinearLayout.LayoutParams(dp(52), dp(52)));
        qRow.addView(qtyTv, new LinearLayout.LayoutParams(dp(60), WRAP));
        qRow.addView(plus, new LinearLayout.LayoutParams(dp(52), dp(52)));
        c.addView(qRow, top(MATCH, 18));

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
            cart.add(p, opts.isEmpty() ? null : opts.get(sel[0]), qty[0]);
            d.dismiss();
            updateCartBar();
            toast(qty[0] + " × " + p.name + " added");
        });
        btns.addView(addBtn, new LinearLayout.LayoutParams(0, WRAP, 1));
        c.addView(btns, top(MATCH, 24));
        refresh.run();
        showImmersive(d, Math.min(screenWidth() - dp(32), dp(540)));
    }

    private void confirmStartOver() {
        if (cart.isEmpty()) {
            showWelcome();
            return;
        }
        ask("Start over?", "Your current order will be cleared.", "Start over", this::showWelcome);
    }

    // ================================================================ 3. REVIEW (server-priced)
    private void showCart() {
        dismissDialog();
        LinearLayout page = vertical();
        page.setBackgroundColor(PAPER);
        page.addView(topBar("Your order", "Back to menu", this::showMenu), new LinearLayout.LayoutParams(MATCH, dp(64)));

        ScrollView sc = new ScrollView(this);
        cartList = vertical();
        cartList.setPadding(dp(16), dp(16), dp(16), dp(16));
        sc.addView(cartList);
        page.addView(sc, new LinearLayout.LayoutParams(MATCH, 0, 1));

        LinearLayout sum = vertical();
        sum.setBackgroundColor(WHITE);
        sum.setPadding(dp(20), dp(14), dp(20), dp(16));
        summaryBox = vertical();
        sum.addView(summaryBox, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout btns = horizontal();
        TextView more = outlineButton("Add more", INK, 16);
        more.setOnClickListener(v -> showMenu());
        LinearLayout.LayoutParams mp = wrap();
        mp.rightMargin = dp(12);
        btns.addView(more, mp);
        checkoutBtn = solidButton("", RED, WHITE, 18);
        checkoutBtn.setOnClickListener(v -> {
            if (canCheckout()) showPayment();
        });
        btns.addView(checkoutBtn, new LinearLayout.LayoutParams(0, WRAP, 1));
        sum.addView(btns, top(MATCH, 12));
        page.addView(divider(LINE), new LinearLayout.LayoutParams(MATCH, dp(1)));
        page.addView(sum, new LinearLayout.LayoutParams(MATCH, WRAP));

        setScreen(Screen.CART, page);
        renderCartLines();
        updateSummary();
        requestQuote();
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
                quoteError = error;
            } else {
                quoteError = null;
                cart.quote = Cart.Quote.parse(r);
                cart.quotedRevision = rev;
            }
            if (current == Screen.CART) {
                renderCartLines();
                updateSummary();
            }
        });
    }

    private boolean canCheckout() {
        return cart.quoteFresh() && sync().online()
                && (cart.voucherCode.isEmpty() || cart.quote.voucherApplied);
    }

    private void renderCartLines() {
        cartList.removeAllViews();
        cartList.addView(tv((cart.orderType.equals("Eat In") ? "Eat in" : "Take away") + "  ·  " + itemCount(cart.count()), 16, MUTED, true),
                bottom(MATCH, 10));
        boolean fresh = cart.quoteFresh();
        for (final Cart.Line l : new ArrayList<>(cart.lines)) {
            LinearLayout row = horizontal();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(bordered(WHITE, LINE, 12));
            row.setPadding(dp(14), dp(12), dp(10), dp(12));
            row.addView(tv(l.picture, 34, INK, false), wrap());

            LinearLayout info = vertical();
            info.setPadding(dp(12), 0, dp(8), 0);
            info.addView(tv(l.name, 18, INK, true));
            if (!l.optionLabel.isEmpty()) info.addView(tv(l.optionLabel, 14, MUTED, false));
            info.addView(tv(rp(l.listUnitPrice * l.qty), 17, INK, true));
            Cart.QLine q = fresh ? cart.quote.find(l) : null;
            if (q != null && q.lineDiscount > 0) {
                info.addView(tv(q.campaignName + ": −" + rp(q.lineDiscount), 15, GREEN, true));
            }
            row.addView(info, new LinearLayout.LayoutParams(0, WRAP, 1));

            TextView minus = roundButton("−", INK, WHITE);
            TextView plus = roundButton("+", INK, WHITE);
            minus.setOnClickListener(v -> changeQty(l, l.qty - 1));
            plus.setOnClickListener(v -> changeQty(l, l.qty + 1));
            row.addView(minus, new LinearLayout.LayoutParams(dp(44), dp(44)));
            row.addView(centered(String.valueOf(l.qty), 19, INK, true), new LinearLayout.LayoutParams(dp(44), WRAP));
            row.addView(plus, new LinearLayout.LayoutParams(dp(44), dp(44)));
            TextView rm = tv("Remove", 15, MUTED, false);
            rm.setPadding(dp(14), dp(10), dp(6), dp(10));
            rm.setOnClickListener(v -> changeQty(l, 0));
            row.addView(rm, wrap());
            cartList.addView(row, bottom(MATCH, 10));
        }
        cartList.addView(voucherBox(), top(MATCH, 6));
    }

    private View voucherBox() {
        LinearLayout box = vertical();
        box.setBackground(bordered(WHITE, LINE, 12));
        box.setPadding(dp(16), dp(12), dp(16), dp(12));
        if (cart.voucherCode.isEmpty()) {
            box.addView(tv("Have a voucher code?", 16, INK, true));
            LinearLayout row = horizontal();
            row.setGravity(Gravity.CENTER_VERTICAL);
            final EditText code = new EditText(this);
            code.setHint("Voucher code");
            code.setSingleLine(true);
            code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
            code.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            row.addView(code, new LinearLayout.LayoutParams(0, WRAP, 1));
            TextView apply = outlineButton("Apply", INK, 16);
            apply.setOnClickListener(v -> {
                String c = code.getText().toString().trim().toUpperCase(Locale.US);
                if (c.isEmpty()) return;
                cart.voucherCode = c;
                cart.changed();
                renderCartLines();
                updateSummary();
                requestQuote();
            });
            LinearLayout.LayoutParams ap = wrap();
            ap.leftMargin = dp(10);
            row.addView(apply, ap);
            box.addView(row, top(MATCH, 6));
        } else {
            LinearLayout row = horizontal();
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout info = vertical();
            info.addView(tv("Voucher " + cart.voucherCode, 16, INK, true));
            String msg = !cart.quoteFresh() ? "Checking…" : cart.quote.voucherMessage;
            boolean ok = cart.quoteFresh() && cart.quote.voucherApplied;
            info.addView(tv(msg, 15, ok ? GREEN : cart.quoteFresh() ? RED : MUTED, ok));
            row.addView(info, new LinearLayout.LayoutParams(0, WRAP, 1));
            TextView remove = outlineButton("Remove", INK, 15);
            remove.setOnClickListener(v -> {
                cart.voucherCode = "";
                cart.changed();
                renderCartLines();
                updateSummary();
                requestQuote();
            });
            row.addView(remove, wrap());
            box.addView(row);
        }
        return box;
    }

    private void changeQty(Cart.Line l, int qty) {
        cart.setQty(l, qty);
        if (cart.isEmpty()) {
            toast("Your order is empty");
            showMenu();
            return;
        }
        renderCartLines();
        updateSummary();
        requestQuote();
    }

    private void updateSummary() {
        summaryBox.removeAllViews();
        if (!cart.quoteFresh()) {
            String why = quoteError != null ? quoteError
                    : cart.quote != null && cart.quotedRevision == cart.revision && !cart.quote.errors.isEmpty()
                    ? TextUtils.join(" ", cart.quote.errors) : "Updating prices…";
            summaryBox.addView(tv(why, 16, quoteError != null ? RED : MUTED, false));
            checkoutBtn.setText("Checkout");
            checkoutBtn.setAlpha(0.4f);
            return;
        }
        Cart.Quote q = cart.quote;
        summaryBox.addView(summaryRow("Items", rp(q.subtotal), false, INK));
        if (q.campaignDiscount > 0) summaryBox.addView(summaryRow("Promotions", "−" + rp(q.campaignDiscount), false, GREEN));
        if (q.voucherDiscount > 0) summaryBox.addView(summaryRow("Voucher " + cart.voucherCode, "−" + rp(q.voucherDiscount), false, GREEN));
        summaryBox.addView(summaryRow("Tax (" + q.taxPct + "%)", rp(q.tax), false, INK));
        summaryBox.addView(summaryRow("Total", rp(q.total), true, INK));
        boolean ok = canCheckout();
        checkoutBtn.setText(ok ? "Checkout: " + rp(q.total) : !sync().online() ? "Waiting for connection" : "Remove the voucher to continue");
        checkoutBtn.setAlpha(ok ? 1f : 0.4f);
    }

    private View summaryRow(String label, String value, boolean bold, int valueColor) {
        LinearLayout r = horizontal();
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(3), 0, dp(3));
        r.addView(tv(label, bold ? 22 : 16, bold ? INK : MUTED, bold), new LinearLayout.LayoutParams(0, WRAP, 1));
        r.addView(tv(value, bold ? 22 : 16, valueColor, bold), wrap());
        return r;
    }

    // ================================================================ 4. PAYMENT
    private void showPayment() {
        dismissDialog();
        if (!cart.quoteFresh()) {
            showCart();
            return;
        }
        checkoutId = newRequestId();
        LinearLayout page = vertical();
        page.setBackgroundColor(PAPER);
        page.addView(topBar("Payment", "Back", this::showCart), new LinearLayout.LayoutParams(MATCH, dp(64)));

        LinearLayout col = vertical();
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(tv("Total to pay", 18, MUTED, false), wrap());
        col.addView(tv(rp(cart.quote.total), 46, INK, true), wrap());
        col.addView(tv("How would you like to pay?", 22, INK, true), top(WRAP, 28));
        col.addView(payOption("Debit or credit card", "Tap, or insert and enter your PIN", () -> payCashless(PaymentSim.CARD)), top(MATCH, 14));
        col.addView(payOption("QRIS", "Scan with any e-wallet or banking app", () -> payCashless(PaymentSim.QRIS)), top(MATCH, 12));
        col.addView(payOption("Pay at the counter", "Cash or card at the front counter", () -> submitOrder(false, null, null)), top(MATCH, 12));
        col.addView(centered("Demo mode: payments are simulated.", 14, MUTED, false), top(MATCH, 20));

        page.addView(centeredScroll(col, 600, false), new LinearLayout.LayoutParams(MATCH, 0, 1));
        setScreen(Screen.PAYMENT, page);
    }

    private View payOption(String title, String sub, final Runnable action) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(pressableBordered(WHITE, LINE, 12));
        row.setPadding(dp(22), dp(20), dp(22), dp(20));
        LinearLayout info = vertical();
        info.addView(tv(title, 21, INK, true));
        info.addView(tv(sub, 15, MUTED, false));
        row.addView(info, new LinearLayout.LayoutParams(0, WRAP, 1));
        row.addView(tv("›", 34, INK, true), wrap());
        row.setOnClickListener(v -> {
            if (sync().online()) action.run();
            else toast("Waiting for the connection to the store");
        });
        return row;
    }

    private void payCashless(String method) {
        current = Screen.PROCESSING; // stops the idle reset while the terminal is open
        handler.removeCallbacks(idleTimeout);
        PaymentSim.start(this, method, cart.quote.total, (ok, m, ref, msg) -> {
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
        final JSONObject body = cart.toJson();
        try {
            body.put("requestId", checkoutId);
            if (paid) {
                JSONObject p = new JSONObject();
                p.put("method", method);
                p.put("amount", cart.quote.total);
                p.put("ref", ref);
                body.put("payments", new JSONArray().put(p));
            } else {
                body.put("payLater", true);
            }
        } catch (Exception ignored) {
        }
        showMessageScreen("Sending your order…", null, true);
        call(() -> Api.post("/api/orders", body), (r, error, code) -> {
            if (error == null) {
                Order o = Order.parse(r);
                cart.clear();
                showDone(o);
                return;
            }
            showSendError(paid, method, ref, error, code);
        });
    }

    private void showSendError(final boolean paid, final String method, final String ref, String error, String code) {
        boolean priceChanged = "AMOUNT_MISMATCH".equals(code) || "VOUCHER_INVALID".equals(code);
        String detail;
        if (paid && priceChanged) {
            detail = "Prices changed while you were paying, so the order was not sent. Your payment (reference " + ref
                    + ") was approved: please show this screen at the counter and staff will sort it out.";
        } else if (paid) {
            detail = "Your payment was approved (reference " + ref + "). Please don't pay again. Tap Try again, or ask a staff member.\n\n" + error;
        } else {
            detail = error;
        }
        LinearLayout col = message("We couldn't send your order", detail, false);
        if (!priceChanged) {
            TextView retry = solidButton("Try again", RED, WHITE, 18);
            retry.setOnClickListener(v -> submitOrder(paid, method, ref));
            col.addView(retry, top(MATCH, 24));
        }
        TextView back = outlineButton(paid ? "Start over" : "Back to my order", INK, 16);
        back.setOnClickListener(v -> {
            if (paid) showWelcome();
            else showCart();
        });
        col.addView(back, top(MATCH, 12));
        setScreen(Screen.PROCESSING, centeredScroll(col, 560, true));
    }

    private void showMessageScreen(String title, String sub, boolean spinner) {
        setScreen(Screen.PROCESSING, centeredScroll(message(title, sub, spinner), 520, true));
    }

    private LinearLayout message(String title, String sub, boolean spinner) {
        LinearLayout col = vertical();
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(centered(title, 28, INK, true), new LinearLayout.LayoutParams(MATCH, WRAP));
        if (sub != null) col.addView(centered(sub, 17, MUTED, false), top(MATCH, 10));
        if (spinner) {
            ProgressBar pb = new ProgressBar(this);
            pb.setIndeterminateTintList(ColorStateList.valueOf(INK));
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(dp(56), dp(56));
            pp.topMargin = dp(24);
            col.addView(pb, pp);
        }
        return col;
    }

    // ================================================================ 5. DONE
    private void showDone(Order r) {
        dismissDialog();
        LinearLayout col = vertical();
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        col.addView(tv(r.paid ? "Thank you, your order is in" : "Your order is saved", 30, INK, true), wrap());
        col.addView(centered(r.paid ? "Paid by " + r.paidWith() : "Please pay at the counter and show this number.",
                18, r.paid ? GREEN : AMBER, true), top(MATCH, 6));

        col.addView(tv("Your order number", 18, MUTED, false), top(WRAP, 28));
        TextView num = centered(r.number, 80, INK, true);
        num.setBackground(rounded(YELLOW, 16));
        num.setPadding(dp(40), dp(2), dp(40), dp(2));
        col.addView(num, top(WRAP, 6));

        col.addView(centered(r.paid
                        ? "Watch the order screen: your number appears under “Ready to collect” when your food is waiting at the counter."
                        : "The kitchen starts your order as soon as you have paid.",
                17, INK, false), top(MATCH, 18));

        LinearLayout rc = vertical();
        rc.setBackground(bordered(WHITE, LINE, 12));
        rc.setPadding(dp(20), dp(16), dp(20), dp(16));
        rc.addView(centered("Receipt (demo)", 15, MUTED, true), new LinearLayout.LayoutParams(MATCH, WRAP));
        rc.addView(centered(storeName() + "  ·  " + timeOf(r.createdAt), 13, MUTED, false), new LinearLayout.LayoutParams(MATCH, WRAP));
        rc.addView(divider(LINE), dividerLp());
        for (Order.Line l : r.lines) {
            rc.addView(receiptRow(l.qty + " × " + l.name + (l.option.isEmpty() ? "" : "\n     " + l.option), rp(l.unitPrice * l.qty), false));
            if (l.lineDiscount > 0) rc.addView(receiptRow("     " + l.campaignName, "−" + rp(l.lineDiscount), false));
        }
        rc.addView(divider(LINE), dividerLp());
        if (r.voucherDiscount > 0) rc.addView(receiptRow("Voucher " + r.voucherCode, "−" + rp(r.voucherDiscount), false));
        rc.addView(receiptRow("Tax", rp(r.tax), false));
        rc.addView(receiptRow("Total", rp(r.total), true));
        rc.addView(receiptRow(r.orderType.equals("Eat In") ? "Eat in" : "Take away", "", false));
        col.addView(rc, top(MATCH, 24));

        TextView again = solidButton("Start a new order", RED, WHITE, 18);
        again.setOnClickListener(v -> showWelcome());
        col.addView(again, top(MATCH, 20));
        TextView countdown = tv("", 14, MUTED, false);
        col.addView(countdown, top(WRAP, 10));

        setScreen(Screen.DONE, centeredScroll(col, 540, true));
        startCountdown(countdown, 30, "Back to the start screen in %ds", this::showWelcome);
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
        t.setOnLongClickListener(v -> {
            deviceMenu();
            return true;
        });
        bar.addView(t, new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView type = chip(cart.orderType.equals("Eat In") ? "Eat in" : "Take away", WHITE, INK, 14);
        LinearLayout.LayoutParams tp = wrap();
        tp.rightMargin = dp(10);
        bar.addView(type, tp);
        TextView over = outlineButton("Start over", WHITE, 15);
        over.setOnClickListener(v -> confirmStartOver());
        bar.addView(over, wrap());
        return bar;
    }

    private ScrollView centeredScroll(LinearLayout col, int maxWidthDp, boolean centerVertically) {
        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(true);
        sc.setBackgroundColor(PAPER);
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
                label.setText(String.format(Locale.US, fmt, left[0]));
                left[0]--;
                handler.postDelayed(this, 1000);
            }
        };
        tick.run();
    }
}
