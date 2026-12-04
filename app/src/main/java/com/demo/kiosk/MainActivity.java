package com.demo.kiosk;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.ScaleAnimation;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * "Bun & Run" self-order kiosk — a dummy fast-food kiosk app for demos and testing.
 * Everything (menu, cart, payment) is local and simulated: no network, no real payments.
 * The whole UI is built in code so the project has no library dependencies.
 */
public class MainActivity extends Activity {

    // ---------------------------------------------------------------- palette
    static final int RED = 0xFFD32F2F;
    static final int RED_DARK = 0xFFB71C1C;
    static final int YELLOW = 0xFFFFB300;
    static final int CREAM = 0xFFFFF8E7;
    static final int SAND = 0xFFF3E6CC;
    static final int INK = 0xFF2B2118;
    static final int MUTED = 0xFF7A6A5A;
    static final int LINE = 0xFFEADFCB;
    static final int GREEN = 0xFF2E7D32;
    static final int WHITE = Color.WHITE;

    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    static final long IDLE_TIMEOUT_MS = 90_000L;
    static final double TAX_RATE = 0.10; // PB1 restaurant tax (Indonesia)

    enum Screen { WELCOME, MENU, CART, PAYMENT, PROCESSING, DONE }

    // ---------------------------------------------------------------- menu data
    static final class Item {
        final int cat;
        final String emoji, name, desc;
        final int price;
        final boolean popular;

        Item(int cat, String emoji, String name, String desc, int price, boolean popular) {
            this.cat = cat;
            this.emoji = emoji;
            this.name = name;
            this.desc = desc;
            this.price = price;
            this.popular = popular;
        }
    }

    static final class Opt {
        final String label;
        final int extra;

        Opt(String label, int extra) {
            this.label = label;
            this.extra = extra;
        }
    }

    static final class CartLine {
        final Item item;
        final Opt opt;
        int qty;

        CartLine(Item item, Opt opt, int qty) {
            this.item = item;
            this.opt = opt;
            this.qty = qty;
        }

        int unit() {
            return item.price + (opt == null ? 0 : opt.extra);
        }
    }

    static final String[] CATS = {"Popular", "Burgers", "Chicken", "Sides", "Drinks", "Desserts", "Breakfast"};
    static final String[] CAT_EMOJI = {"⭐", "🍔", "🍗", "🍟", "🥤", "🍦", "🍳"};

    static final Item[] MENU = {
            new Item(1, "🍔", "Classic Cheeseburger", "Beef patty, cheddar, pickles, onion, ketchup & mustard", 25000, true),
            new Item(1, "🍔", "Double Beef Stack", "Two beef patties, double cheese, house sauce, lettuce", 45000, true),
            new Item(1, "🌶️", "Spicy Chicken Burger", "Crispy spicy chicken fillet, lettuce, chili mayo", 32000, false),
            new Item(1, "🐟", "Fish Fillet Burger", "Golden fish fillet, tartar sauce, cheese", 30000, false),
            new Item(1, "🥓", "BBQ Bacon Burger", "Beef patty, smoky beef bacon, onion rings, BBQ sauce", 48000, false),
            new Item(2, "🍗", "Crispy Chicken + Rice", "One piece of crispy fried chicken with steamed rice", 22000, true),
            new Item(2, "🍗", "Chicken Bites (6 pcs)", "Bite-sized chicken pieces with two dips", 28000, false),
            new Item(2, "🔥", "Hot Wings (4 pcs)", "Spicy glazed chicken wings", 30000, false),
            new Item(2, "🍛", "Teriyaki Chicken Bowl", "Grilled chicken, rice, egg, teriyaki sauce", 35000, false),
            new Item(3, "🍟", "French Fries", "Crispy golden fries, lightly salted", 18000, true),
            new Item(3, "🥔", "Hash Brown", "Crunchy potato hash brown", 12000, false),
            new Item(3, "🌽", "Sweet Corn Cup", "Buttered sweet corn", 15000, false),
            new Item(3, "🥗", "Garden Salad", "Fresh greens, tomato, cucumber, sesame dressing", 20000, false),
            new Item(4, "🥤", "Cola", "Ice-cold fizzy cola", 12000, true),
            new Item(4, "🍋", "Iced Lemon Tea", "Freshly brewed tea with lemon", 14000, false),
            new Item(4, "☕", "Hot Coffee", "Freshly brewed black coffee", 18000, false),
            new Item(4, "🍊", "Orange Juice", "100% orange juice", 16000, false),
            new Item(4, "💧", "Mineral Water", "600 ml bottled water", 8000, false),
            new Item(5, "🍦", "Soft Serve Cone", "Creamy vanilla soft serve", 8000, true),
            new Item(5, "🍨", "Choco Sundae", "Soft serve with hot chocolate fudge", 15000, false),
            new Item(5, "🥧", "Apple Pie", "Warm crispy pie with cinnamon apple filling", 14000, false),
            new Item(5, "🍪", "Choco Chip Cookie", "Freshly baked cookie", 10000, false),
            new Item(6, "🍳", "Egg & Cheese Muffin", "Toasted muffin, egg, cheese", 22000, false),
            new Item(6, "🥞", "Pancakes (3 pcs)", "Fluffy pancakes with butter & syrup", 25000, false),
            new Item(6, "🥣", "Chicken Porridge", "Rice porridge, shredded chicken, crackers", 20000, false),
    };

    // Shared option arrays (identity is used to merge identical cart lines).
    static final Opt[] MEAL_OPTS = {
            new Opt("Item only", 0),
            new Opt("Make it a Meal (+ Fries & Cola)", 20000),
            new Opt("Large Meal (+ Large Fries & Cola)", 28000),
    };
    static final Opt[] SIDE_OPTS = {new Opt("Regular", 0), new Opt("Large", 5000)};
    static final Opt[] DRINK_OPTS = {new Opt("Small", 0), new Opt("Medium", 3000), new Opt("Large", 6000)};
    static final Opt[] NO_OPTS = {};

    static Opt[] optionsFor(int cat) {
        switch (cat) {
            case 1:
            case 2:
                return MEAL_OPTS;
            case 3:
                return SIDE_OPTS;
            case 4:
                return DRINK_OPTS;
            default:
                return NO_OPTS;
        }
    }

    // ---------------------------------------------------------------- state
    private FrameLayout root;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<CartLine> cart = new ArrayList<>();
    private Screen current = Screen.WELCOME;
    private String orderType = "Eat In";
    private int selectedCategory = 0;
    private int orderCounter = 100 + new Random().nextInt(800);
    private Dialog openDialog;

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
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root = new FrameLayout(this);
        root.setBackgroundColor(CREAM);
        setContentView(root);
        showWelcome();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars(getWindow());
    }

    @SuppressWarnings("deprecation")
    static void hideSystemBars(Window w) {
        w.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        resetIdle();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Re-layout for the new width (grid columns etc.). Timed screens are left alone.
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
                super.onBackPressed();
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
                break; // PROCESSING: ignore back while "paying"
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        dismissDialog();
        super.onDestroy();
    }

    private void setScreen(Screen s, View v) {
        handler.removeCallbacksAndMessages(null); // cancels timers of the previous screen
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

        col.addView(chip("DEMO APP", YELLOW, INK, 12), wrap());

        TextView logo = tv("🍔", 110, INK, false);
        logo.setGravity(Gravity.CENTER);
        col.addView(logo, top(WRAP, 20));
        pulse(logo);

        TextView brand = tv("Bun & Run", 54, WHITE, true);
        brand.setGravity(Gravity.CENTER);
        col.addView(brand, wrap());

        TextView sub = tv("SELF-ORDER KIOSK", 18, YELLOW, true);
        sub.setLetterSpacing(0.25f);
        col.addView(sub, wrap());

        TextView q = tv("Where will you eat today?", 24, WHITE, false);
        q.setGravity(Gravity.CENTER);
        col.addView(q, top(WRAP, 44));

        LinearLayout choices = horizontal();
        choices.setGravity(Gravity.CENTER);
        int cardW = Math.min(dp(230), (screenWidth() - dp(88)) / 2);
        choices.addView(choiceCard("🍽️", "Eat In"), cardLp(cardW));
        choices.addView(choiceCard("🛍️", "Take Away"), cardLp(cardW));
        col.addView(choices, top(WRAP, 16));

        TextView hint = tv("Touch an option to start your order", 16, 0xDDFFFFFF, false);
        hint.setGravity(Gravity.CENTER);
        col.addView(hint, top(WRAP, 24));

        TextView disc = tv("Demo app for testing only — no real orders are placed and no payments are taken.",
                12, 0xAAFFFFFF, false);
        disc.setGravity(Gravity.CENTER);
        col.addView(disc, top(WRAP, 36));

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
        TextView e = tv(emoji, 60, INK, false);
        e.setGravity(Gravity.CENTER);
        TextView l = tv(label, 24, INK, true);
        l.setGravity(Gravity.CENTER);
        c.addView(e, wrap());
        c.addView(l, wrap());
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

        // category rail
        ScrollView catScroll = new ScrollView(this);
        catScroll.setBackgroundColor(SAND);
        catScroll.setVerticalScrollBarEnabled(false);
        LinearLayout cats = vertical();
        cats.setPadding(0, dp(8), 0, dp(8));
        catViews.clear();
        for (int i = 0; i < CATS.length; i++) {
            final int idx = i;
            LinearLayout c = vertical();
            c.setGravity(Gravity.CENTER);
            c.setPadding(dp(4), dp(12), dp(4), dp(12));
            TextView e = tv(CAT_EMOJI[i], 28, INK, false);
            e.setGravity(Gravity.CENTER);
            TextView l = tv(CATS[i], 13, INK, true);
            l.setGravity(Gravity.CENTER);
            c.addView(e, wrap());
            c.addView(l, wrap());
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

        // item grid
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
            if (on) {
                c.setBackground(rounded(WHITE, 14));
            } else {
                c.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000), null, rounded(WHITE, 14)));
            }
            ((TextView) c.getChildAt(1)).setTextColor(on ? RED : INK);
        }
    }

    private void renderGrid() {
        gridHost.removeAllViews();
        catTitle.setText(CAT_EMOJI[selectedCategory] + "  " + CATS[selectedCategory]);
        List<Item> items = itemsIn(selectedCategory);
        int cols = Math.max(2, Math.min(5, (int) ((screenWidthDp() - catWidthDp() - 20) / 170)));
        LinearLayout row = null;
        for (int i = 0; i < items.size(); i++) {
            if (i % cols == 0) {
                row = horizontal();
                gridHost.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
            }
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, MATCH, 1);
            p.setMargins(dp(6), dp(6), dp(6), dp(6));
            row.addView(itemCard(items.get(i)), p);
        }
        int rem = items.size() % cols;
        if (row != null && rem != 0) {
            for (int k = rem; k < cols; k++) {
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, 1, 1);
                p.setMargins(dp(6), dp(6), dp(6), dp(6));
                row.addView(new View(this), p);
            }
        }
        itemScroll.scrollTo(0, 0);
    }

    private View itemCard(final Item it) {
        LinearLayout c = vertical();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(10), dp(10), dp(10), dp(14));
        c.setBackground(pressable(WHITE, 18));
        c.setElevation(dp(2));

        FrameLayout top = new FrameLayout(this);
        TextView e = tv(it.emoji, 50, INK, false);
        e.setGravity(Gravity.CENTER);
        top.addView(e, new FrameLayout.LayoutParams(MATCH, dp(84)));
        if (it.popular) {
            top.addView(chip("POPULAR", YELLOW, INK, 10),
                    new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.START));
        }
        c.addView(top, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView n = tv(it.name, 16, INK, true);
        n.setGravity(Gravity.CENTER);
        n.setMinLines(2);
        n.setMaxLines(2);
        n.setEllipsize(TextUtils.TruncateAt.END);
        c.addView(n, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView p = tv(rp(it.price), 17, RED, true);
        c.addView(p, top(WRAP, 4));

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
        if (cartCountTv == null) return;
        int n = cartQty();
        cartCountTv.setText(n == 0 ? "Your order is empty" : "🛒  " + itemCount(n));
        cartTotalTv.setText(rp(subtotal()));
        reviewBtn.setEnabled(n > 0);
        reviewBtn.setAlpha(n > 0 ? 1f : 0.4f);
    }

    // ---------------------------------------------------------------- item dialog
    private void showItemDialog(final Item it) {
        final Opt[] opts = optionsFor(it.cat);
        final int[] sel = {0};
        final int[] qty = {1};
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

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
        final TextView qtyTv = tv("1", 22, INK, true);
        qtyTv.setGravity(Gravity.CENTER);
        TextView minus = roundButton("−");
        TextView plus = roundButton("+");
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

        ScrollView sv = new ScrollView(this);
        sv.addView(c);
        d.setContentView(sv);
        if (d.getWindow() != null) d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        showImmersive(d, Math.min(screenWidth() - dp(32), dp(520)));
    }

    private void addToCart(Item it, Opt opt, int qty) {
        for (CartLine l : cart) {
            if (l.item == it && l.opt == opt) {
                l.qty += qty;
                return;
            }
        }
        cart.add(new CartLine(it, opt, qty));
    }

    private void confirmStartOver() {
        if (cart.isEmpty()) {
            showWelcome();
            return;
        }
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("Start over?")
                .setMessage("Your current order will be cleared.")
                .setNegativeButton("Keep Ordering", null)
                .setPositiveButton("Start Over", (di, w) -> showWelcome())
                .create();
        showImmersive(d, -1);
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
        TextView head = tv(typeEmoji() + "  " + orderType + "  ·  " + itemCount(cartQty()), 16, MUTED, true);
        cartList.addView(head, bottom(MATCH, 10));
        for (final CartLine l : cart) {
            LinearLayout row = horizontal();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(rounded(WHITE, 16));
            row.setPadding(dp(14), dp(12), dp(10), dp(12));

            row.addView(tv(l.item.emoji, 36, INK, false), wrap());

            LinearLayout info = vertical();
            info.setPadding(dp(12), 0, dp(8), 0);
            info.addView(tv(l.item.name, 17, INK, true));
            if (l.opt != null) info.addView(tv(l.opt.label, 14, MUTED, false));
            info.addView(tv(rp(l.unit()) + " each", 13, MUTED, false));
            info.addView(tv(rp(l.unit() * l.qty), 17, RED, true));
            row.addView(info, new LinearLayout.LayoutParams(0, WRAP, 1));

            TextView minus = roundButton("−");
            TextView plus = roundButton("+");
            TextView q = tv(String.valueOf(l.qty), 18, INK, true);
            q.setGravity(Gravity.CENTER);
            minus.setOnClickListener(v -> changeQty(l, -1));
            plus.setOnClickListener(v -> changeQty(l, 1));
            row.addView(minus, new LinearLayout.LayoutParams(dp(40), dp(40)));
            row.addView(q, new LinearLayout.LayoutParams(dp(40), WRAP));
            row.addView(plus, new LinearLayout.LayoutParams(dp(40), dp(40)));

            TextView rm = tv("✕", 20, MUTED, false);
            rm.setPadding(dp(14), dp(6), dp(6), dp(6));
            rm.setOnClickListener(v -> changeQty(l, -l.qty));
            row.addView(rm, wrap());

            cartList.addView(row, bottom(MATCH, 10));
        }
    }

    private void changeQty(CartLine l, int delta) {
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
        taxTv.setText(rp(tax()));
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
        col.addView(tv(typeEmoji() + "  " + orderType + "  ·  " + itemCount(cartQty()), 15, MUTED, false), wrap());
        col.addView(tv("How would you like to pay?", 22, INK, true), top(WRAP, 28));

        col.addView(payOption("💳", "Debit / Credit Card", "Tap, insert or swipe at the card reader",
                this::showCardPayment), top(MATCH, 14));
        col.addView(payOption("📱", "QRIS", "Scan with any e-wallet or mobile banking app",
                this::showQrisPayment), top(MATCH, 12));
        col.addView(payOption("💵", "Pay at Counter", "Pay with cash at the front counter",
                () -> finishOrder("Pay at Counter", false)), top(MATCH, 12));

        TextView note = tv("Demo mode — no real payment will be taken.", 13, MUTED, false);
        note.setGravity(Gravity.CENTER);
        col.addView(note, top(WRAP, 20));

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

    private void showCardPayment() {
        LinearLayout col = vertical();
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView e = tv("💳", 96, INK, false);
        col.addView(e, wrap());
        pulse(e);

        TextView t = tv("Follow the instructions on the card reader", 24, INK, true);
        t.setGravity(Gravity.CENTER);
        col.addView(t, top(WRAP, 12));
        col.addView(tv(rp(total()), 32, RED, true), top(WRAP, 8));

        final ProgressBar pb = new ProgressBar(this);
        pb.setIndeterminateTintList(ColorStateList.valueOf(RED));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(dp(56), dp(56));
        pp.topMargin = dp(24);
        col.addView(pb, pp);

        final TextView status = tv("Tap, insert or swipe your card…", 17, MUTED, false);
        status.setGravity(Gravity.CENTER);
        col.addView(status, top(WRAP, 12));

        final TextView cancel = outlineButton("Cancel Payment", RED, 16);
        cancel.setOnClickListener(v -> showPayment());
        col.addView(cancel, top(WRAP, 28));

        TextView note = tv("Demo mode — the card reader is simulated.", 13, MUTED, false);
        col.addView(note, top(WRAP, 16));

        setScreen(Screen.PROCESSING, centeredScroll(col, 560, true));

        handler.postDelayed(() -> status.setText("Reading card… please don't remove it"), 2500);
        handler.postDelayed(() -> {
            status.setText("Processing payment…");
            cancel.setVisibility(View.INVISIBLE);
        }, 4000);
        handler.postDelayed(() -> {
            status.setText("✓ Approved");
            status.setTextColor(GREEN);
            pb.setVisibility(View.INVISIBLE);
        }, 6000);
        handler.postDelayed(() -> finishOrder("Debit / Credit Card", true), 7000);
    }

    private void showQrisPayment() {
        LinearLayout col = vertical();
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView t = tv("Scan to pay with QRIS", 26, INK, true);
        t.setGravity(Gravity.CENTER);
        col.addView(t, wrap());
        col.addView(tv(rp(total()), 32, RED, true), top(WRAP, 4));

        int size = Math.min(dp(280), (int) (screenWidth() * 0.6f));
        FakeQrView qr = new FakeQrView(this, total() + orderCounter);
        qr.setBackground(rounded(WHITE, 16));
        qr.setElevation(dp(3));
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(size, size);
        qp.topMargin = dp(16);
        col.addView(qr, qp);

        col.addView(tv("DEMO QR — not a real payment code", 13, MUTED, true), top(WRAP, 8));
        TextView how = tv("Open your e-wallet or mobile banking app and scan the code above.", 16, INK, false);
        how.setGravity(Gravity.CENTER);
        col.addView(how, top(WRAP, 12));

        final TextView status = tv("", 15, MUTED, false);
        status.setGravity(Gravity.CENTER);
        col.addView(status, top(WRAP, 10));

        TextView simulate = solidButton("Simulate Successful Payment", GREEN, WHITE, 17);
        simulate.setOnClickListener(v -> finishOrder("QRIS", true));
        col.addView(simulate, top(MATCH, 20));

        TextView cancel = outlineButton("Cancel", RED, 16);
        cancel.setOnClickListener(v -> showPayment());
        col.addView(cancel, top(WRAP, 12));

        setScreen(Screen.PROCESSING, centeredScroll(col, 520, true));
        startCountdown(status, 20, "Waiting for payment… auto-approves in %ds (demo)",
                () -> finishOrder("QRIS", true));
    }

    // ================================================================ 5. DONE
    private void finishOrder(String method, boolean paid) {
        dismissDialog();
        orderCounter++;
        String number = (orderType.equals("Eat In") ? "E" : "T") + orderCounter;
        List<CartLine> lines = new ArrayList<>(cart);
        int sub = subtotal(), tax = tax(), tot = total();
        cart.clear();

        LinearLayout col = vertical();
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView check = tv(paid ? "✓" : "!", 56, WHITE, true);
        check.setGravity(Gravity.CENTER);
        check.setBackground(oval(paid ? GREEN : YELLOW));
        col.addView(check, new LinearLayout.LayoutParams(dp(110), dp(110)));

        col.addView(tv("Thank you!", 34, INK, true), top(WRAP, 14));
        TextView st = tv(paid ? "Payment approved · " + method : "Please pay at the counter when your number is called",
                17, paid ? GREEN : RED_DARK, true);
        st.setGravity(Gravity.CENTER);
        col.addView(st, top(WRAP, 4));

        col.addView(tv("Your order number", 18, MUTED, false), top(WRAP, 24));
        TextView num = tv(number, 72, INK, true);
        num.setGravity(Gravity.CENTER);
        num.setBackground(rounded(YELLOW, 20));
        num.setPadding(dp(36), dp(2), dp(36), dp(2));
        col.addView(num, top(WRAP, 6));

        TextView instr = tv(orderType.equals("Eat In")
                        ? "🍽️  Please take a seat — we'll bring your order to your table."
                        : "🛍️  Please wait near the counter and watch for your number on the screen.",
                16, INK, false);
        instr.setGravity(Gravity.CENTER);
        col.addView(instr, top(WRAP, 16));

        // receipt
        LinearLayout r = vertical();
        r.setBackground(rounded(WHITE, 16));
        r.setPadding(dp(20), dp(16), dp(20), dp(16));
        TextView rh = tv("RECEIPT · DEMO", 14, MUTED, true);
        rh.setLetterSpacing(0.15f);
        rh.setGravity(Gravity.CENTER);
        r.addView(rh, new LinearLayout.LayoutParams(MATCH, WRAP));
        String when = new SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US).format(new Date());
        TextView rd = tv("Bun & Run Kiosk  ·  " + when, 13, MUTED, false);
        rd.setGravity(Gravity.CENTER);
        r.addView(rd, new LinearLayout.LayoutParams(MATCH, WRAP));
        r.addView(divider(), dividerLp());
        for (CartLine l : lines) {
            String label = l.qty + " × " + l.item.name + (l.opt != null ? "\n     " + l.opt.label : "");
            r.addView(receiptRow(label, rp(l.unit() * l.qty), false));
        }
        r.addView(divider(), dividerLp());
        r.addView(receiptRow("Subtotal", rp(sub), false));
        r.addView(receiptRow("Tax (PB1 10%)", rp(tax), false));
        r.addView(receiptRow("Total", rp(tot), true));
        r.addView(receiptRow("Payment", paid ? method : "Pay at counter (unpaid)", false));
        r.addView(receiptRow("Order type", orderType, false));
        col.addView(r, top(MATCH, 24));

        TextView again = solidButton("Start New Order", RED, WHITE, 18);
        again.setOnClickListener(v -> showWelcome());
        col.addView(again, top(MATCH, 20));

        final TextView countdown = tv("", 14, MUTED, false);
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

    // ================================================================ shared UI pieces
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

        TextView type = chip(typeEmoji() + " " + orderType, YELLOW, INK, 14);
        LinearLayout.LayoutParams tp = wrap();
        tp.rightMargin = dp(10);
        bar.addView(type, tp);

        TextView over = outlineButton("Start Over", WHITE, 15);
        over.setOnClickListener(v -> confirmStartOver());
        bar.addView(over, wrap());
        return bar;
    }

    /** Centers a column horizontally with a max width; optionally centers it vertically too. */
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

    private void showImmersive(Dialog d, int width) {
        dismissDialog();
        openDialog = d;
        Window w = d.getWindow();
        // Showing the dialog un-focusable first keeps the system bars hidden.
        if (w != null) {
            w.setFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
        d.show();
        if (w != null) {
            hideSystemBars(w);
            w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            if (width > 0) w.setLayout(width, WRAP);
        }
    }

    private void dismissDialog() {
        if (openDialog != null && openDialog.isShowing()) openDialog.dismiss();
        openDialog = null;
    }

    private void startCountdown(final TextView label, final int seconds, final String fmt, final Runnable onDone) {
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

    private void pulse(View v) {
        ScaleAnimation a = new ScaleAnimation(1f, 1.08f, 1f, 1.08f,
                Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, 0.5f);
        a.setDuration(900);
        a.setRepeatMode(Animation.REVERSE);
        a.setRepeatCount(Animation.INFINITE);
        v.startAnimation(a);
    }

    // ---------------------------------------------------------------- view helpers
    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private int screenWidth() {
        return getResources().getDisplayMetrics().widthPixels;
    }

    private float screenWidthDp() {
        DisplayMetrics m = getResources().getDisplayMetrics();
        return m.widthPixels / m.density;
    }

    private LinearLayout vertical() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout horizontal() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(WRAP, WRAP);
    }

    private LinearLayout.LayoutParams top(int width, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, WRAP);
        p.topMargin = dp(topDp);
        return p;
    }

    private LinearLayout.LayoutParams bottom(int width, int bottomDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, WRAP);
        p.bottomMargin = dp(bottomDp);
        return p;
    }

    private TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    private RippleDrawable pressable(int color, float radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(0x22000000), rounded(color, radiusDp), rounded(WHITE, radiusDp));
    }

    /** Non-clickable label pill (taps fall through to the parent). */
    private TextView chip(String s, int bg, int fg, float sp) {
        TextView t = tv(s, sp, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(bg, 50));
        t.setPadding(dp(12), dp(4), dp(12), dp(4));
        return t;
    }

    private TextView solidButton(String s, int bg, int fg, float sp) {
        TextView t = tv(s, sp, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(pressable(bg, 14));
        t.setPadding(dp(20), dp(14), dp(20), dp(14));
        t.setClickable(true);
        return t;
    }

    private TextView outlineButton(String s, int color, float sp) {
        TextView t = tv(s, sp, color, true);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setStroke(dp(2), color);
        g.setColor(Color.TRANSPARENT);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000), g, rounded(WHITE, 14)));
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), dp(10), dp(16), dp(10));
        t.setClickable(true);
        return t;
    }

    private TextView roundButton(String s) {
        TextView t = tv(s, 22, RED, true);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setStroke(dp(2), RED);
        g.setColor(WHITE);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33D32F2F), g, oval(WHITE)));
        t.setClickable(true);
        return t;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        return v;
    }

    private LinearLayout.LayoutParams dividerLp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, dp(1));
        p.setMargins(0, dp(10), 0, dp(10));
        return p;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- cart math
    private String typeEmoji() {
        return orderType.equals("Eat In") ? "🍽️" : "🛍️";
    }

    private List<Item> itemsIn(int cat) {
        List<Item> r = new ArrayList<>();
        for (Item it : MENU) {
            if (cat == 0 ? it.popular : it.cat == cat) r.add(it);
        }
        return r;
    }

    private int cartQty() {
        int n = 0;
        for (CartLine l : cart) n += l.qty;
        return n;
    }

    private int subtotal() {
        int s = 0;
        for (CartLine l : cart) s += l.unit() * l.qty;
        return s;
    }

    private int tax() {
        return (int) Math.round(subtotal() * TAX_RATE);
    }

    private int total() {
        return subtotal() + tax();
    }

    static String itemCount(int n) {
        return n + (n == 1 ? " item" : " items");
    }

    static String rp(int v) {
        return "Rp " + String.format(Locale.US, "%,d", v).replace(',', '.');
    }

    // ---------------------------------------------------------------- fake QR
    /** Draws a QR-looking pattern. It is random noise, not a scannable or payable code. */
    static class FakeQrView extends View {
        private static final int N = 25;
        private final boolean[][] m = new boolean[N][N];
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        FakeQrView(Context c, long seed) {
            super(c);
            Random r = new Random(seed);
            for (int y = 0; y < N; y++) {
                for (int x = 0; x < N; x++) m[y][x] = r.nextInt(100) < 48;
            }
            finder(0, 0);
            finder(N - 7, 0);
            finder(0, N - 7);
            paint.setColor(0xFF111111);
        }

        private void finder(int ox, int oy) {
            for (int y = -1; y <= 7; y++) {
                for (int x = -1; x <= 7; x++) {
                    int px = ox + x, py = oy + y;
                    if (px < 0 || py < 0 || px >= N || py >= N) continue;
                    boolean inside = x >= 0 && x <= 6 && y >= 0 && y <= 6;
                    boolean border = x == 0 || x == 6 || y == 0 || y == 6;
                    boolean core = x >= 2 && x <= 4 && y >= 2 && y <= 4;
                    m[py][px] = inside && (border || core);
                }
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = Math.min(getWidth(), getHeight());
            float cell = size / (N + 4);
            float off = cell * 2;
            for (int y = 0; y < N; y++) {
                for (int x = 0; x < N; x++) {
                    if (m[y][x]) {
                        canvas.drawRect(off + x * cell, off + y * cell,
                                off + (x + 1) * cell, off + (y + 1) * cell, paint);
                    }
                }
            }
        }
    }
}
