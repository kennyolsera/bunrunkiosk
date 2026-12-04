package com.demo.kiosk;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tiny HTTP server that shares a {@link LocalStore} with other devices on the same Wi-Fi.
 *
 * GET  /api/ping          health check
 * GET  /api/orders        {"version":n,"orders":[...]}
 * POST /api/orders        create order (JSON body) -> created order
 * POST /api/orders/{id}   {"status","paymentMethod","paymentRef"} -> updated order
 * GET  /                  order-ready board web page for a TV browser
 */
public class HubServer {

    public static final int PORT = 8686;
    private static final String JSON = "application/json; charset=utf-8";

    private final LocalStore store;
    private volatile boolean running;
    private volatile String error;
    private ServerSocket server;
    private ExecutorService pool;

    public HubServer(LocalStore store) {
        this.store = store;
    }

    public void start() {
        running = true;
        pool = Executors.newCachedThreadPool();
        Thread t = new Thread(this::acceptLoop, "hub-accept");
        t.setDaemon(true);
        t.start();
    }

    public void stop() {
        running = false;
        try {
            if (server != null) server.close();
        } catch (IOException ignored) {
        }
        if (pool != null) pool.shutdownNow();
    }

    /** Non-null if the server could not start (for example, the port is in use). */
    public String error() {
        return error;
    }

    private void acceptLoop() {
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(PORT));
            error = null;
            while (running) {
                final Socket s = server.accept();
                pool.execute(() -> handle(s));
            }
        } catch (IOException e) {
            if (running) error = "Hub could not start: " + e.getMessage();
        }
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(10000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            String method = parts[0];
            String path = parts.length > 1 ? parts[1] : "/";
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);

            int length = 0;
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int c = line.indexOf(':');
                if (c > 0 && line.substring(0, c).trim().equalsIgnoreCase("Content-Length")) {
                    length = Math.min(Integer.parseInt(line.substring(c + 1).trim()), 1_000_000);
                }
            }
            byte[] body = new byte[length];
            int read = 0;
            while (read < length) {
                int n = in.read(body, read, length - read);
                if (n < 0) break;
                read += n;
            }
            route(s.getOutputStream(), method, path, new String(body, 0, read, StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            // broken or malformed connection: nothing to do
        } finally {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void route(OutputStream out, String method, String path, String body) throws IOException {
        try {
            if (method.equals("OPTIONS")) {
                send(out, 204, "text/plain", "");
            } else if (method.equals("GET") && path.equals("/api/ping")) {
                send(out, 200, JSON, "{\"ok\":true,\"app\":\"bunrun-hub\"}");
            } else if (method.equals("GET") && path.equals("/api/orders")) {
                send(out, 200, JSON, store.toJson().toString());
            } else if (method.equals("POST") && path.equals("/api/orders")) {
                Order created = store.createSync(Order.fromJson(new JSONObject(body)));
                send(out, 200, JSON, created.toJson().toString());
            } else if (method.equals("POST") && path.startsWith("/api/orders/")) {
                String id = path.substring("/api/orders/".length());
                JSONObject b = new JSONObject(body);
                Order u = store.updateSync(id, str(b, "status"), str(b, "paymentMethod"), str(b, "paymentRef"));
                if (u == null) send(out, 404, JSON, "{\"error\":\"order not found\"}");
                else send(out, 200, JSON, u.toJson().toString());
            } else if (method.equals("GET") && (path.equals("/") || path.equals("/board"))) {
                send(out, 200, "text/html; charset=utf-8", BOARD_HTML);
            } else {
                send(out, 404, JSON, "{\"error\":\"not found\"}");
            }
        } catch (JSONException e) {
            send(out, 400, JSON, "{\"error\":\"bad json\"}");
        }
    }

    private static String str(JSONObject j, String key) {
        return j.has(key) && !j.isNull(key) ? j.optString(key) : null;
    }

    private static void send(OutputStream out, int code, String type, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        String reason = code == 200 ? "OK" : code == 204 ? "No Content" : code == 404 ? "Not Found" : "Bad Request";
        String head = "HTTP/1.1 " + code + " " + reason + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + b.length + "\r\n"
                + "Access-Control-Allow-Origin: *\r\n"
                + "Access-Control-Allow-Headers: Content-Type\r\n"
                + "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        out.write(b);
        out.flush();
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int c = -1;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') buf.write(c);
            if (buf.size() > 8192) break;
        }
        if (c == -1 && buf.size() == 0) return null;
        return buf.toString("UTF-8");
    }

    /** Order-ready board for any browser (smart TV, laptop): http://HUB-IP:8686/ */
    static final String BOARD_HTML = "<!doctype html><html><head><meta charset=utf-8>"
            + "<meta name=viewport content='width=device-width,initial-scale=1'><title>Order Status</title><style>"
            + "body{margin:0;font-family:system-ui,sans-serif;background:#14171c;color:#e8eaed}"
            + "header{background:#d32f2f;color:#fff;padding:16px 28px;font-size:28px;font-weight:800;display:flex;justify-content:space-between}"
            + "main{display:grid;grid-template-columns:1fr 1.4fr;min-height:calc(100vh - 72px)}"
            + "section{padding:24px 28px}h2{margin:0 0 18px;font-size:30px}"
            + ".prep h2{color:#9aa0a6}.ready{background:#16261a}.ready h2{color:#81c784}"
            + ".nums{display:flex;flex-wrap:wrap;gap:14px}"
            + ".n,.nn{font-size:44px;font-weight:800;padding:10px 22px;border-radius:14px;background:#1f242c}"
            + ".ready .n,.ready .nn{background:#2e7d32;color:#fff;font-size:64px}"
            + ".nn{animation:p .8s ease-in-out infinite alternate}@keyframes p{to{transform:scale(1.1)}}"
            + "footer{position:fixed;bottom:0;width:100%;text-align:center;padding:10px;color:#9aa0a6}"
            + "</style></head><body><header><span>🍔 Bun &amp; Run · Order Status</span><span id=clk></span></header>"
            + "<main><section class=prep><h2>Preparing</h2><div class=nums id=p></div></section>"
            + "<section class=ready><h2>Ready, please collect</h2><div class=nums id=r></div></section></main>"
            + "<footer>Demo board. Your number turns green when your order is ready.</footer><script>"
            + "var seen={};"
            + "function tick(){fetch('/api/orders').then(function(x){return x.json()}).then(function(j){"
            + "var p='',r='',now=j.serverTime||Date.now();"
            + "j.orders.forEach(function(o){"
            + "if(o.status=='PREPARING'){p+='<div class=n>'+o.number+'</div>';}"
            + "else if(o.status=='READY'&&now-o.readyAt<600000){if(!seen[o.id])seen[o.id]=Date.now();"
            + "var c=(Date.now()-seen[o.id]<10000)?'nn':'n';r='<div class='+c+'>'+o.number+'</div>'+r;}});"
            + "document.getElementById('p').innerHTML=p;document.getElementById('r').innerHTML=r;}).catch(function(){});"
            + "document.getElementById('clk').textContent=new Date().toLocaleTimeString([],{hour:'2-digit',minute:'2-digit'});}"
            + "tick();setInterval(tick,2000);</script></body></html>";
}
