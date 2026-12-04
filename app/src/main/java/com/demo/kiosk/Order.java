package com.demo.kiosk;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** An order as stored on the server. Devices never compute its money fields. */
public final class Order {

    public static final String AWAITING_PAYMENT = "AWAITING_PAYMENT";
    public static final String PREPARING = "PREPARING";
    public static final String READY = "READY";
    public static final String COLLECTED = "COLLECTED";
    public static final String CANCELLED = "CANCELLED";

    public static final class Line {
        public int id, productId, unitPrice, qty, lineDiscount, refundedQty;
        public String name, option, picture, campaignName;

        public int total() {
            return unitPrice * qty - lineDiscount;
        }

        public int refundable() {
            return qty - refundedQty;
        }
    }

    public static final class Payment {
        public String method, kind, ref, reason;
        public int amount, tendered, change;
        public long at;

        public boolean isRefund() {
            return "REFUND".equals(kind);
        }
    }

    public int id;
    public String number = "", source = "", orderType = "", status = "", staffName = "";
    public String voucherCode = "", manualReason = "", cancelReason = "";
    public long createdAt, paidAt, readyAt, collectedAt, cancelledAt;
    public boolean paid;
    public int subtotal, campaignDiscount, voucherDiscount, manualDiscount, tax, total, refunded;
    public final List<Line> lines = new ArrayList<>();
    public final List<Payment> payments = new ArrayList<>();

    public static Order parse(JSONObject j) {
        Order o = new Order();
        o.id = j.optInt("id");
        o.number = j.optString("number", "");
        o.source = j.optString("source", "");
        o.orderType = j.optString("orderType", "");
        o.status = j.optString("status", "");
        o.staffName = str(j, "staffName");
        o.voucherCode = str(j, "voucherCode");
        o.manualReason = str(j, "manualReason");
        o.cancelReason = str(j, "cancelReason");
        o.createdAt = j.optLong("createdAt");
        o.paidAt = j.optLong("paidAt");
        o.readyAt = j.optLong("readyAt");
        o.collectedAt = j.optLong("collectedAt");
        o.cancelledAt = j.optLong("cancelledAt");
        o.paid = j.optBoolean("paid", false);
        o.subtotal = j.optInt("subtotal");
        o.campaignDiscount = j.optInt("campaignDiscount");
        o.voucherDiscount = j.optInt("voucherDiscount");
        o.manualDiscount = j.optInt("manualDiscount");
        o.tax = j.optInt("tax");
        o.total = j.optInt("total");
        o.refunded = j.optInt("refunded");
        JSONArray la = j.optJSONArray("lines");
        for (int i = 0; la != null && i < la.length(); i++) {
            JSONObject x = la.optJSONObject(i);
            if (x == null) continue;
            Line l = new Line();
            l.id = x.optInt("id");
            l.productId = x.optInt("productId");
            l.name = x.optString("name", "");
            l.option = str(x, "option");
            l.picture = x.optString("picture", "");
            l.campaignName = str(x, "campaignName");
            l.unitPrice = x.optInt("unitPrice");
            l.qty = x.optInt("qty", 1);
            l.lineDiscount = x.optInt("lineDiscount");
            l.refundedQty = x.optInt("refundedQty");
            o.lines.add(l);
        }
        JSONArray pa = j.optJSONArray("payments");
        for (int i = 0; pa != null && i < pa.length(); i++) {
            JSONObject x = pa.optJSONObject(i);
            if (x == null) continue;
            Payment p = new Payment();
            p.method = x.optString("method", "");
            p.kind = x.optString("kind", "PAYMENT");
            p.ref = str(x, "ref");
            p.reason = str(x, "reason");
            p.amount = x.optInt("amount");
            p.tendered = x.optInt("tendered");
            p.change = x.optInt("change");
            p.at = x.optLong("at");
            o.payments.add(p);
        }
        return o;
    }

    /** optString returns "null" for JSON null; this returns "" instead. */
    static String str(JSONObject j, String key) {
        return j.isNull(key) ? "" : j.optString(key, "");
    }

    public int itemCount() {
        int n = 0;
        for (Line l : lines) n += l.qty;
        return n;
    }

    public long kitchenSince() {
        return paidAt > 0 ? paidAt : createdAt;
    }

    /** Payment methods with money still on them (payments minus refunds), for refunds. */
    public List<String> refundableMethods() {
        List<String> r = new ArrayList<>();
        for (Payment p : payments) {
            if (p.isRefund() || r.contains(p.method)) continue;
            int net = 0;
            for (Payment q : payments) if (q.method.equals(p.method)) net += q.isRefund() ? -q.amount : q.amount;
            if (net > 0) r.add(p.method);
        }
        return r;
    }

    public String paidWith() {
        List<String> m = new ArrayList<>();
        for (Payment p : payments) if (!p.isRefund() && !m.contains(p.method)) m.add(p.method);
        return m.isEmpty() ? "Not paid" : android.text.TextUtils.join(" + ", m);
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
}
