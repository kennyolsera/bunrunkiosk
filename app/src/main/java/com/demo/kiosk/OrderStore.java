package com.demo.kiosk;

import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Where orders live. {@link LocalStore} keeps them in this app (standalone or hub mode);
 * {@link RemoteStore} talks to a hub device over Wi-Fi. Listeners and callbacks always run on the main thread.
 */
public abstract class OrderStore {

    public interface Listener {
        void onOrdersChanged();
    }

    public interface Callback<T> {
        /** Exactly one of result / error is non-null. */
        void done(T result, String error);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    public void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    protected void notifyChanged() {
        main.post(new Runnable() {
            @Override
            public void run() {
                for (Listener l : listeners) l.onOrdersChanged();
            }
        });
    }

    protected void postMain(Runnable r) {
        main.post(r);
    }

    public void start() {
    }

    public void stop() {
    }

    /** Copies of all orders, oldest first. */
    public abstract List<Order> snapshot();

    /** Creates an order. The store assigns id, number, timestamps and status (PREPARING if paid). */
    public abstract void create(Order order, Callback<Order> cb);

    /**
     * Updates an order. Any null argument is left unchanged.
     * A non-empty paymentMethod marks the order as paid.
     */
    public abstract void update(String id, String status, String paymentMethod, String paymentRef, Callback<Order> cb);
}
