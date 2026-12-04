package com.demo.kiosk;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Menu, live campaigns and store settings, as sent by GET /api/catalog. Read-only. */
public final class Catalog {

    public static final class Category {
        public final int id;
        public final String name;

        Category(int id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    public static final class Option {
        public final int id;
        public final String label;
        public final int extra;

        Option(int id, String label, int extra) {
            this.id = id;
            this.label = label;
            this.extra = extra;
        }
    }

    public static final class Product {
        public final int id, categoryId, price, promoPrice;
        public final Integer optionGroupId;
        public final String name, description, picture, promoLabel;
        public final boolean popular;

        Product(JSONObject j) {
            id = j.optInt("id");
            categoryId = j.optInt("categoryId");
            name = j.optString("name", "");
            description = j.optString("description", "");
            picture = j.optString("picture", "");
            price = j.optInt("price");
            popular = j.optBoolean("popular", false);
            optionGroupId = j.isNull("optionGroupId") ? null : j.optInt("optionGroupId");
            promoPrice = j.isNull("promoPrice") ? -1 : j.optInt("promoPrice", -1);
            promoLabel = j.isNull("promoLabel") ? "" : j.optString("promoLabel", "");
        }

        public boolean hasPromoPrice() {
            return promoPrice >= 0 && promoPrice < price;
        }
    }

    public String storeName = "";
    public int taxPct, warnMinutes = 4, lateMinutes = 8, manualPinAbovePct = 10;
    public final List<Category> categories = new ArrayList<>();
    public final List<Product> products = new ArrayList<>();
    public final List<String> banners = new ArrayList<>();
    private final Map<Integer, List<Option>> optionGroups = new HashMap<>();
    private final Map<Integer, Product> byId = new HashMap<>();

    public static Catalog parse(JSONObject j) {
        Catalog c = new Catalog();
        JSONObject s = j.optJSONObject("settings");
        if (s != null) {
            c.storeName = s.optString("storeName", "");
            c.taxPct = s.optInt("taxPct", 0);
            c.warnMinutes = s.optInt("warnMinutes", 4);
            c.lateMinutes = s.optInt("lateMinutes", 8);
            c.manualPinAbovePct = s.optInt("manualPinAbovePct", 10);
        }
        JSONArray cats = j.optJSONArray("categories");
        for (int i = 0; cats != null && i < cats.length(); i++) {
            JSONObject x = cats.optJSONObject(i);
            if (x != null) c.categories.add(new Category(x.optInt("id"), x.optString("name", "")));
        }
        JSONArray groups = j.optJSONArray("optionGroups");
        for (int i = 0; groups != null && i < groups.length(); i++) {
            JSONObject g = groups.optJSONObject(i);
            if (g == null) continue;
            List<Option> opts = new ArrayList<>();
            JSONArray oa = g.optJSONArray("options");
            for (int k = 0; oa != null && k < oa.length(); k++) {
                JSONObject o = oa.optJSONObject(k);
                if (o != null) opts.add(new Option(o.optInt("id"), o.optString("label", ""), o.optInt("extra")));
            }
            c.optionGroups.put(g.optInt("id"), opts);
        }
        JSONArray prods = j.optJSONArray("products");
        for (int i = 0; prods != null && i < prods.length(); i++) {
            JSONObject p = prods.optJSONObject(i);
            if (p == null) continue;
            Product product = new Product(p);
            c.products.add(product);
            c.byId.put(product.id, product);
        }
        JSONArray camps = j.optJSONArray("campaigns");
        for (int i = 0; camps != null && i < camps.length(); i++) {
            JSONObject x = camps.optJSONObject(i);
            if (x != null) c.banners.add(x.optString("banner", x.optString("name", "")));
        }
        return c;
    }

    public Product product(int id) {
        return byId.get(id);
    }

    public List<Option> options(Product p) {
        if (p == null || p.optionGroupId == null) return Collections.emptyList();
        List<Option> o = optionGroups.get(p.optionGroupId);
        return o == null ? Collections.<Option>emptyList() : o;
    }

    public Option option(Product p, int optionId) {
        for (Option o : options(p)) if (o.id == optionId) return o;
        return null;
    }

    /** categoryId 0 means the "Popular" tab. */
    public List<Product> productsIn(int categoryId) {
        List<Product> r = new ArrayList<>();
        for (Product p : products) {
            if (categoryId == 0 ? p.popular : p.categoryId == categoryId) r.add(p);
        }
        return r;
    }

    /** Picture of the first product in a category, used as the category's image on the kiosk. */
    public String categoryPicture(int categoryId) {
        for (Product p : products) {
            if ((categoryId == 0 ? p.popular : p.categoryId == categoryId) && !p.picture.isEmpty()) return p.picture;
        }
        return "";
    }
}
