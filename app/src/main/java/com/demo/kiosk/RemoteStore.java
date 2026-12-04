package com.demo.kiosk;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Order store backed by a hub device on the local network. Polls the hub every 1.5 s. */
public class RemoteStore extends OrderStore {

    private interface Call {
        Order call() throws Exception;
    }

    private final String host;
    private final String base;
    private volatile List<Order> cache = new ArrayList<>();
    private volatile long version = -1;
    private volatile boolean online = false;
    private volatile String lastError = "Connecting…";
    private ScheduledExecutorService exec;

    public RemoteStore(String host) {
        this.host = normalize(host);
        this.base = "http://" + this.host;
    }

    /** "192.168.1.20" -> "192.168.1.20:8686" */
    public static String normalize(String h) {
        h = h == null ? "" : h.trim();
        if (h.startsWith("http://")) h = h.substring(7);
        while (h.endsWith("/")) h = h.substring(0, h.length() - 1);
        if (!h.isEmpty() && !h.contains(":")) h = h + ":" + HubServer.PORT;
        return h;
    }

    public String host() {
        return host;
    }

    public boolean isOnline() {
        return online;
    }

    public String lastError() {
        return lastError;
    }

    @Override
    public void start() {
        exec = Executors.newSingleThreadScheduledExecutor();
        exec.scheduleWithFixedDelay(this::poll, 0, 1500, TimeUnit.MILLISECONDS);
    }

    @Override
    public void stop() {
        if (exec != null) exec.shutdownNow();
    }

    @Override
    public List<Order> snapshot() {
        List<Order> r = new ArrayList<>();
        for (Order o : cache) r.add(o.copy());
        return r;
    }

    private void poll() {
        try {
            JSONObject j = new JSONObject(http(base, "GET", "/api/orders", null));
            long v = j.optLong("version", 0);
            boolean changed = v != version || !online;
            online = true;
            lastError = null;
            if (changed) {
                List<Order> list = new ArrayList<>();
                JSONArray a = j.optJSONArray("orders");
                if (a != null) {
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.optJSONObject(i);
                        if (o != null) list.add(Order.fromJson(o));
                    }
                }
                cache = list;
                version = v;
                notifyChanged();
            }
        } catch (Exception e) {
            lastError = e.getMessage() == null ? e.toString() : e.getMessage();
            if (online) {
                online = false;
                notifyChanged();
            }
        }
    }

    @Override
    public void create(final Order order, Callback<Order> cb) {
        run(() -> Order.fromJson(new JSONObject(http(base, "POST", "/api/orders", order.toJson().toString()))), cb);
    }

    @Override
    public void update(final String id, String status, String paymentMethod, String paymentRef, Callback<Order> cb) {
        final JSONObject b = new JSONObject();
        try {
            if (status != null) b.put("status", status);
            if (paymentMethod != null) b.put("paymentMethod", paymentMethod);
            if (paymentRef != null) b.put("paymentRef", paymentRef);
        } catch (JSONException ignored) {
        }
        run(() -> Order.fromJson(new JSONObject(http(base, "POST", "/api/orders/" + id, b.toString()))), cb);
    }

    private void run(final Call call, final Callback<Order> cb) {
        if (exec == null || exec.isShutdown()) {
            postMain(() -> {
                if (cb != null) cb.done(null, "Not connected to the hub");
            });
            return;
        }
        exec.execute(() -> {
            try {
                final Order r = call.call();
                poll();
                postMain(() -> {
                    if (cb != null) cb.done(r, null);
                });
            } catch (Exception e) {
                final String msg = "Hub unreachable (" + (e.getMessage() == null ? e.toString() : e.getMessage()) + ")";
                postMain(() -> {
                    if (cb != null) cb.done(null, msg);
                });
            }
        });
    }

    /** Blocking HTTP call. Never call on the main thread. */
    public static String http(String base, String method, String path, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
        try {
            c.setConnectTimeout(3000);
            c.setReadTimeout(5000);
            c.setRequestMethod(method);
            c.setUseCaches(false);
            if (body != null) {
                byte[] b = body.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setFixedLengthStreamingMode(b.length);
                OutputStream os = c.getOutputStream();
                os.write(b);
                os.close();
            }
            int code = c.getResponseCode();
            InputStream is = code < 400 ? c.getInputStream() : c.getErrorStream();
            String text = is == null ? "" : readAll(is);
            if (code >= 400) throw new IOException("HTTP " + code + " " + text);
            return text;
        } finally {
            c.disconnect();
        }
    }

    private static String readAll(InputStream is) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) b.write(buf, 0, n);
        is.close();
        return b.toString("UTF-8");
    }
}
