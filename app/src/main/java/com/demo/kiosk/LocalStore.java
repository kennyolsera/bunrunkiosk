package com.demo.kiosk;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** In-memory order store. Used directly in standalone mode and served to other devices in hub mode. */
public class LocalStore extends OrderStore {

    private static final int MAX_KEEP = 500;

    private final List<Order> orders = new ArrayList<>();
    private long version = 1;
    private int counter = 100;

    @Override
    public synchronized List<Order> snapshot() {
        List<Order> r = new ArrayList<>();
        for (Order o : orders) r.add(o.copy());
        return r;
    }

    public synchronized long version() {
        return version;
    }

    public synchronized JSONObject toJson() {
        try {
            JSONObject j = new JSONObject();
            JSONArray a = new JSONArray();
            int from = Math.max(0, orders.size() - 300);
            for (int i = from; i < orders.size(); i++) a.put(orders.get(i).toJson());
            j.put("version", version);
            j.put("serverTime", System.currentTimeMillis());
            j.put("orders", a);
            return j;
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
    }

    public synchronized Order createSync(Order in) {
        Order o = in.copy();
        o.id = UUID.randomUUID().toString();
        counter = counter >= 999 ? 101 : counter + 1;
        o.number = String.valueOf(counter);
        long now = System.currentTimeMillis();
        o.createdAt = now;
        o.readyAt = 0;
        o.collectedAt = 0;
        if (o.paid) {
            o.paidAt = now;
            o.status = Order.PREPARING;
        } else {
            o.paidAt = 0;
            o.status = Order.AWAITING_PAYMENT;
        }
        orders.add(o);
        while (orders.size() > MAX_KEEP) orders.remove(0);
        version++;
        notifyChanged();
        return o.copy();
    }

    public synchronized Order updateSync(String id, String status, String paymentMethod, String paymentRef) {
        Order o = null;
        for (Order x : orders) {
            if (x.id.equals(id)) {
                o = x;
                break;
            }
        }
        if (o == null) return null;
        long now = System.currentTimeMillis();
        if (paymentMethod != null && !paymentMethod.isEmpty()) {
            o.paid = true;
            o.paidAt = now;
            o.paymentMethod = paymentMethod;
            o.paymentRef = paymentRef == null ? "" : paymentRef;
        }
        if (status != null && !status.isEmpty()) {
            o.status = status;
            if (Order.READY.equals(status)) o.readyAt = now;
            if (Order.COLLECTED.equals(status)) o.collectedAt = now;
            if (Order.PREPARING.equals(status)) o.readyAt = 0; // kitchen "recall"
        }
        version++;
        notifyChanged();
        return o.copy();
    }

    public synchronized void clearAll() {
        orders.clear();
        counter = 100;
        version++;
        notifyChanged();
    }

    @Override
    public void create(Order order, final Callback<Order> cb) {
        final Order r = createSync(order);
        postMain(() -> {
            if (cb != null) cb.done(r, null);
        });
    }

    @Override
    public void update(String id, String status, String paymentMethod, String paymentRef, final Callback<Order> cb) {
        final Order r = updateSync(id, status, paymentMethod, paymentRef);
        postMain(() -> {
            if (cb != null) cb.done(r, r == null ? "Order not found" : null);
        });
    }
}
