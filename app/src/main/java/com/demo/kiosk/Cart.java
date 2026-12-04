package com.demo.kiosk;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * A basket being built on the kiosk or the till, plus the server's latest price quote for it.
 * Prices shown before a quote arrives are list prices only; totals always come from the quote.
 */
public final class Cart {

    public static final class Line {
        public final int productId;
        public final int optionId; // -1 when the product has no options
        public final String name, optionLabel, picture;
        public final int listUnitPrice;
        public int qty;

        public Line(Catalog.Product p, Catalog.Option o, int qty) {
            productId = p.id;
            optionId = o == null ? -1 : o.id;
            name = p.name;
            optionLabel = o == null ? "" : o.label;
            picture = p.picture;
            listUnitPrice = p.price + (o == null ? 0 : o.extra);
            this.qty = qty;
        }

        boolean same(Line other) {
            return productId == other.productId && optionId == other.optionId;
        }
    }

    /** Server price quote (POST /api/quote). */
    public static final class Quote {
        public final List<QLine> lines = new ArrayList<>();
        public int subtotal, campaignDiscount, orderDiscount, tax, taxPct, total;
        public boolean voucherApplied;
        public String voucherMessage = "";
        public int voucherDiscount;
        public boolean hasManual, manualNeedsApproval;
        public int manualDiscount;
        public double manualPct;
        public final List<String> errors = new ArrayList<>();

        public static Quote parse(JSONObject j) {
            Quote q = new Quote();
            JSONArray la = j.optJSONArray("lines");
            for (int i = 0; la != null && i < la.length(); i++) {
                JSONObject x = la.optJSONObject(i);
                if (x == null) continue;
                QLine l = new QLine();
                l.productId = x.optInt("productId");
                l.optionId = x.isNull("optionId") ? -1 : x.optInt("optionId", -1);
                l.unitPrice = x.optInt("unitPrice");
                l.qty = x.optInt("qty");
                l.lineDiscount = x.optInt("lineDiscount");
                l.campaignName = Order.str(x, "campaignName");
                q.lines.add(l);
            }
            q.subtotal = j.optInt("subtotal");
            q.campaignDiscount = j.optInt("campaignDiscount");
            q.orderDiscount = j.optInt("orderDiscount");
            q.tax = j.optInt("tax");
            q.taxPct = j.optInt("taxPct");
            q.total = j.optInt("total");
            JSONObject v = j.optJSONObject("voucher");
            if (v != null) {
                q.voucherApplied = v.optBoolean("applied", false);
                q.voucherMessage = Order.str(v, "message");
                q.voucherDiscount = v.optInt("discount");
            }
            JSONObject m = j.optJSONObject("manual");
            if (m != null) {
                q.hasManual = true;
                q.manualDiscount = m.optInt("discount");
                q.manualNeedsApproval = m.optBoolean("needsApproval", false);
                q.manualPct = m.optDouble("pct", 0);
            }
            JSONArray errs = j.optJSONArray("errors");
            for (int i = 0; errs != null && i < errs.length(); i++) q.errors.add(errs.optString(i));
            return q;
        }

        /** Campaign discount and name for a cart line, matched by product and option. */
        public QLine find(Line l) {
            for (QLine q : lines) if (q.productId == l.productId && q.optionId == l.optionId) return q;
            return null;
        }
    }

    public static final class QLine {
        public int productId, optionId, unitPrice, qty, lineDiscount;
        public String campaignName;
    }

    public final List<Line> lines = new ArrayList<>();
    public String orderType = "Eat In";
    public String voucherCode = "";
    public String manualType = "";   // "PCT" or "AMOUNT", empty for none
    public int manualValue;
    public String manualReason = "";
    public String approvalPin = "";
    public Quote quote;
    /** Bumped on every change so late quote replies can be ignored. */
    public int revision;
    public int quotedRevision = -1;

    public boolean isEmpty() {
        return lines.isEmpty();
    }

    public boolean quoteFresh() {
        return quote != null && quotedRevision == revision && quote.errors.isEmpty();
    }

    public void changed() {
        revision++;
    }

    public void add(Catalog.Product p, Catalog.Option o, int qty) {
        Line n = new Line(p, o, qty);
        for (Line l : lines) {
            if (l.same(n)) {
                l.qty = Math.min(99, l.qty + qty);
                changed();
                return;
            }
        }
        lines.add(n);
        changed();
    }

    public void setQty(Line l, int qty) {
        if (qty <= 0) lines.remove(l);
        else l.qty = Math.min(99, qty);
        changed();
    }

    public int count() {
        int n = 0;
        for (Line l : lines) n += l.qty;
        return n;
    }

    public int listSubtotal() {
        int s = 0;
        for (Line l : lines) s += l.listUnitPrice * l.qty;
        return s;
    }

    public void clear() {
        lines.clear();
        voucherCode = "";
        clearManual();
        orderType = "Eat In";
        quote = null;
        changed();
    }

    public void clearManual() {
        manualType = "";
        manualValue = 0;
        manualReason = "";
        approvalPin = "";
    }

    public JSONArray linesJson() {
        JSONArray a = new JSONArray();
        try {
            for (Line l : lines) {
                JSONObject o = new JSONObject();
                o.put("productId", l.productId);
                if (l.optionId >= 0) o.put("optionId", l.optionId);
                o.put("qty", l.qty);
                a.put(o);
            }
        } catch (JSONException ignored) {
        }
        return a;
    }

    /** Body for /api/quote and the base of /api/orders. */
    public JSONObject toJson() {
        JSONObject b = new JSONObject();
        try {
            b.put("orderType", orderType);
            b.put("lines", linesJson());
            if (!voucherCode.isEmpty()) b.put("voucherCode", voucherCode);
            if (!manualType.isEmpty()) {
                JSONObject m = new JSONObject();
                m.put("type", manualType);
                m.put("value", manualValue);
                m.put("reason", manualReason);
                b.put("manual", m);
                if (!approvalPin.isEmpty()) b.put("approvalPin", approvalPin);
            }
        } catch (JSONException ignored) {
        }
        return b;
    }
}
