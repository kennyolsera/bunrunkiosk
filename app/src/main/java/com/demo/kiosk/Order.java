package com.demo.kiosk;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * One customer order. Lifecycle:
 * AWAITING_PAYMENT (kiosk "pay at counter") -> PREPARING (paid, on kitchen screen)
 * -> READY (bumped by kitchen, shown on the ready board) -> COLLECTED (handed over).
 * CANCELLED can happen from AWAITING_PAYMENT or PREPARING.
 */
public class Order {

    public static final String AWAITING_PAYMENT = "AWAITING_PAYMENT";
    public static final String PREPARING = "PREPARING";
    public static final String READY = "READY";
    public static final String COLLECTED = "COLLECTED";
    public static final String CANCELLED = "CANCELLED";

    public static final String SRC_KIOSK = "KIOSK";
    public static final String SRC_COUNTER = "COUNTER";

    public static final double TAX_RATE = 0.10; // PB1 restaurant tax (Indonesia)

    public static class Line {
        public String itemId = "", name = "", emoji = "", option;
        public int unitPrice, qty;

        public Line() {
        }

        public Line(MenuData.Item it, MenuData.Opt opt, int qty) {
            this.itemId = it.id;
            this.name = it.name;
            this.emoji = it.emoji;
            this.option = opt == null ? null : opt.label;
            this.unitPrice = it.price + (opt == null ? 0 : opt.extra);
            this.qty = qty;
        }

        public int total() {
            return unitPrice * qty;
        }

        public Line copy() {
            Line l = new Line();
            l.itemId = itemId;
            l.name = name;
            l.emoji = emoji;
            l.option = option;
            l.unitPrice = unitPrice;
            l.qty = qty;
            return l;
        }

        JSONObject toJson() throws JSONException {
            JSONObject j = new JSONObject();
            j.put("itemId", itemId);
            j.put("name", name);
            j.put("emoji", emoji);
            if (option != null) j.put("option", option);
            j.put("unitPrice", unitPrice);
            j.put("qty", qty);
            return j;
        }

        static Line fromJson(JSONObject j) {
            Line l = new Line();
            l.itemId = j.optString("itemId", "");
            l.name = j.optString("name", "");
            l.emoji = j.optString("emoji", "");
            String o = j.optString("option", "");
            l.option = o.isEmpty() ? null : o;
            l.unitPrice = j.optInt("unitPrice", 0);
            l.qty = j.optInt("qty", 1);
            return l;
        }
    }

    public String id = "";
    public String number = "";
    public String source = SRC_KIOSK;
    public String orderType = "Eat In";
    public String status = AWAITING_PAYMENT;
    public String paymentMethod = "";
    public String paymentRef = "";
    public boolean paid;
    public long createdAt, paidAt, readyAt, collectedAt;
    public final List<Line> lines = new ArrayList<>();

    public int subtotal() {
        int s = 0;
        for (Line l : lines) s += l.total();
        return s;
    }

    public static int taxOf(int subtotal) {
        return (int) Math.round(subtotal * TAX_RATE);
    }

    public int tax() {
        return taxOf(subtotal());
    }

    public int total() {
        return subtotal() + tax();
    }

    public int itemCount() {
        int n = 0;
        for (Line l : lines) n += l.qty;
        return n;
    }

    /** When the order reached the kitchen (paid time, or creation time as a fallback). */
    public long kitchenSince() {
        return paidAt > 0 ? paidAt : createdAt;
    }

    public JSONObject toJson() {
        try {
            JSONObject j = new JSONObject();
            j.put("id", id);
            j.put("number", number);
            j.put("source", source);
            j.put("orderType", orderType);
            j.put("status", status);
            j.put("paymentMethod", paymentMethod);
            j.put("paymentRef", paymentRef);
            j.put("paid", paid);
            j.put("createdAt", createdAt);
            j.put("paidAt", paidAt);
            j.put("readyAt", readyAt);
            j.put("collectedAt", collectedAt);
            JSONArray a = new JSONArray();
            for (Line l : lines) a.put(l.toJson());
            j.put("lines", a);
            j.put("total", total());
            return j;
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
    }

    public static Order fromJson(JSONObject j) {
        Order o = new Order();
        o.id = j.optString("id", "");
        o.number = j.optString("number", "");
        o.source = j.optString("source", SRC_KIOSK);
        o.orderType = j.optString("orderType", "Eat In");
        o.status = j.optString("status", AWAITING_PAYMENT);
        o.paymentMethod = j.optString("paymentMethod", "");
        o.paymentRef = j.optString("paymentRef", "");
        o.paid = j.optBoolean("paid", false);
        o.createdAt = j.optLong("createdAt", 0);
        o.paidAt = j.optLong("paidAt", 0);
        o.readyAt = j.optLong("readyAt", 0);
        o.collectedAt = j.optLong("collectedAt", 0);
        JSONArray a = j.optJSONArray("lines");
        if (a != null) {
            for (int i = 0; i < a.length(); i++) {
                JSONObject lj = a.optJSONObject(i);
                if (lj != null) o.lines.add(Line.fromJson(lj));
            }
        }
        return o;
    }

    public Order copy() {
        return fromJson(toJson());
    }

    public static String statusLabel(String s) {
        switch (s) {
            case AWAITING_PAYMENT:
                return "Awaiting payment";
            case PREPARING:
                return "In kitchen";
            case READY:
                return "Ready";
            case COLLECTED:
                return "Collected";
            case CANCELLED:
                return "Cancelled";
            default:
                return s;
        }
    }

    public static String sourceLabel(String s) {
        return SRC_COUNTER.equals(s) ? "Counter" : "Kiosk";
    }
}
