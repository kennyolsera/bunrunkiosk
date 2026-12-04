package com.demo.kiosk;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Keeps this device in step with the store server: polls /api/sync every 1.5 s, refetches the
 * catalog when its version changes, and runs other API calls in the background.
 * Listeners and callbacks run on the main thread.
 */
public final class Sync {

    public interface Listener {
        void onSyncChanged();
    }

    public interface Task {
        JSONObject run() throws Exception;
    }

    public interface Callback {
        /** error is null on success. On an API error, result holds the server's error body. */
        void done(JSONObject result, String error, String code);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private ScheduledExecutorService poller;

    private volatile Catalog catalog;
    private volatile List<Order> orders = Collections.emptyList();
    private volatile boolean online;
    private volatile boolean unpaired;
    private volatile long version = -1;
    private volatile String catalogVersion = "";
    private volatile long serverOffset;

    public Catalog catalog() {
        return catalog;
    }

    public List<Order> orders() {
        return orders;
    }

    public boolean online() {
        return online;
    }

    public boolean unpaired() {
        return unpaired;
    }

    /** Server clock in ms, for timers based on server timestamps. */
    public long now() {
        return System.currentTimeMillis() + serverOffset;
    }

    public void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    public synchronized void start() {
        if (poller != null || !Api.paired()) return;
        poller = Executors.newSingleThreadScheduledExecutor();
        poller.scheduleWithFixedDelay(this::poll, 0, 1500, TimeUnit.MILLISECONDS);
    }

    public synchronized void reset() {
        if (poller != null) poller.shutdownNow();
        poller = null;
        catalog = null;
        orders = Collections.emptyList();
        online = false;
        unpaired = false;
        version = -1;
        catalogVersion = "";
    }

    public synchronized void pollNow() {
        if (poller != null && !poller.isShutdown()) poller.execute(this::poll);
    }

    private void poll() {
        if (!Api.paired()) return;
        boolean changed = false;
        try {
            JSONObject s = Api.get("/api/sync" + (version >= 0 ? "?since=" + version : ""));
            serverOffset = s.optLong("serverTime", System.currentTimeMillis()) - System.currentTimeMillis();
            if (!online) {
                online = true;
                changed = true;
            }
            String cv = s.optString("catalogVersion", "");
            if (catalog == null || !cv.equals(catalogVersion)) {
                catalog = Catalog.parse(Api.get("/api/catalog"));
                catalogVersion = cv;
                changed = true;
            }
            if (!s.optBoolean("unchanged", false)) {
                List<Order> list = new ArrayList<>();
                JSONArray a = s.optJSONArray("orders");
                if (a != null) {
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.optJSONObject(i);
                        if (o != null) list.add(Order.parse(o));
                    }
                }
                orders = Collections.unmodifiableList(list);
                version = s.optLong("version", -1);
                changed = true;
            }
        } catch (Api.ApiException e) {
            if (e.status == 401) {
                unpaired = true;
                changed = true;
            }
        } catch (Exception e) {
            if (online) {
                online = false;
                changed = true;
            }
        }
        if (changed) notifyListeners();
    }

    private void notifyListeners() {
        main.post(() -> {
            for (Listener l : listeners) l.onSyncChanged();
        });
    }

    /** Runs an API call off the main thread and refreshes the sync state after a success. */
    public void call(final Task task, final Callback cb) {
        pool.execute(() -> {
            try {
                final JSONObject r = task.run();
                main.post(() -> cb.done(r, null, null));
                pollNow();
            } catch (Api.ApiException e) {
                if (e.status == 401 && "UNPAIRED".equals(e.code)) {
                    unpaired = true;
                    notifyListeners();
                }
                main.post(() -> cb.done(e.body, e.getMessage(), e.code));
            } catch (Exception e) {
                main.post(() -> cb.done(null, "Can't reach the store server. Check the Wi-Fi and that the server laptop is on.", "OFFLINE"));
            }
        });
    }
}
