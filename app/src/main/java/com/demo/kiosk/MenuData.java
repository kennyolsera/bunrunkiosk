package com.demo.kiosk;

import java.util.ArrayList;
import java.util.List;

/** Static menu for the "Bun & Run" demo brand. Prices in IDR. */
public final class MenuData {

    private MenuData() {
    }

    public static final class Item {
        public final String id, emoji, name, desc;
        public final int cat, price;
        public final boolean popular;

        Item(String id, int cat, String emoji, String name, String desc, int price, boolean popular) {
            this.id = id;
            this.cat = cat;
            this.emoji = emoji;
            this.name = name;
            this.desc = desc;
            this.price = price;
            this.popular = popular;
        }
    }

    public static final class Opt {
        public final String label;
        public final int extra;

        Opt(String label, int extra) {
            this.label = label;
            this.extra = extra;
        }
    }

    public static final String[] CATS = {"Popular", "Burgers", "Chicken", "Sides", "Drinks", "Desserts", "Breakfast"};
    public static final String[] CAT_EMOJI = {"⭐", "🍔", "🍗", "🍟", "🥤", "🍦", "🍳"};

    public static final Item[] ITEMS = {
            new Item("B1", 1, "🍔", "Classic Cheeseburger", "Beef patty, cheddar, pickles, onion, ketchup & mustard", 25000, true),
            new Item("B2", 1, "🍔", "Double Beef Stack", "Two beef patties, double cheese, house sauce, lettuce", 45000, true),
            new Item("B3", 1, "🌶️", "Spicy Chicken Burger", "Crispy spicy chicken fillet, lettuce, chili mayo", 32000, false),
            new Item("B4", 1, "🐟", "Fish Fillet Burger", "Golden fish fillet, tartar sauce, cheese", 30000, false),
            new Item("B5", 1, "🥓", "BBQ Bacon Burger", "Beef patty, smoky beef bacon, onion rings, BBQ sauce", 48000, false),
            new Item("C1", 2, "🍗", "Crispy Chicken + Rice", "One piece of crispy fried chicken with steamed rice", 22000, true),
            new Item("C2", 2, "🍗", "Chicken Bites (6 pcs)", "Bite-sized chicken pieces with two dips", 28000, false),
            new Item("C3", 2, "🔥", "Hot Wings (4 pcs)", "Spicy glazed chicken wings", 30000, false),
            new Item("C4", 2, "🍛", "Teriyaki Chicken Bowl", "Grilled chicken, rice, egg, teriyaki sauce", 35000, false),
            new Item("S1", 3, "🍟", "French Fries", "Crispy golden fries, lightly salted", 18000, true),
            new Item("S2", 3, "🥔", "Hash Brown", "Crunchy potato hash brown", 12000, false),
            new Item("S3", 3, "🌽", "Sweet Corn Cup", "Buttered sweet corn", 15000, false),
            new Item("S4", 3, "🥗", "Garden Salad", "Fresh greens, tomato, cucumber, sesame dressing", 20000, false),
            new Item("D1", 4, "🥤", "Cola", "Ice-cold fizzy cola", 12000, true),
            new Item("D2", 4, "🍋", "Iced Lemon Tea", "Freshly brewed tea with lemon", 14000, false),
            new Item("D3", 4, "☕", "Hot Coffee", "Freshly brewed black coffee", 18000, false),
            new Item("D4", 4, "🍊", "Orange Juice", "100% orange juice", 16000, false),
            new Item("D5", 4, "💧", "Mineral Water", "600 ml bottled water", 8000, false),
            new Item("E1", 5, "🍦", "Soft Serve Cone", "Creamy vanilla soft serve", 8000, true),
            new Item("E2", 5, "🍨", "Choco Sundae", "Soft serve with hot chocolate fudge", 15000, false),
            new Item("E3", 5, "🥧", "Apple Pie", "Warm crispy pie with cinnamon apple filling", 14000, false),
            new Item("E4", 5, "🍪", "Choco Chip Cookie", "Freshly baked cookie", 10000, false),
            new Item("F1", 6, "🍳", "Egg & Cheese Muffin", "Toasted muffin, egg, cheese", 22000, false),
            new Item("F2", 6, "🥞", "Pancakes (3 pcs)", "Fluffy pancakes with butter & syrup", 25000, false),
            new Item("F3", 6, "🥣", "Chicken Porridge", "Rice porridge, shredded chicken, crackers", 20000, false),
    };

    public static final Opt[] MEAL_OPTS = {
            new Opt("Item only", 0),
            new Opt("Make it a Meal (+ Fries & Cola)", 20000),
            new Opt("Large Meal (+ Large Fries & Cola)", 28000),
    };
    public static final Opt[] SIDE_OPTS = {new Opt("Regular", 0), new Opt("Large", 5000)};
    public static final Opt[] DRINK_OPTS = {new Opt("Small", 0), new Opt("Medium", 3000), new Opt("Large", 6000)};
    public static final Opt[] NO_OPTS = {};

    public static Opt[] optionsFor(int cat) {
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

    /** Category 0 is "Popular". */
    public static List<Item> itemsIn(int cat) {
        List<Item> r = new ArrayList<>();
        for (Item it : ITEMS) {
            if (cat == 0 ? it.popular : it.cat == cat) r.add(it);
        }
        return r;
    }
}
