package com.demo.kiosk;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** HTTP calls to the store server, plus the pairing and staff sign-in saved on this device. Never call on the main thread. */
public final class Api {

    public static final int DEFAULT_PORT = 8080;

    private Api() {
    }

    public static class ApiException extends Exception {
        public final int status;
        public final String code;
        public final JSONObject body;

        ApiException(int status, String code, String message, JSONObject body) {
            super(message);
            this.status = status;
            this.code = code;
            this.body = body;
        }
    }

    // ---------------------------------------------------------------- saved state
    private static SharedPreferences prefs() {
        return App.get().getSharedPreferences("device", Context.MODE_PRIVATE);
    }

    public static String server() {
        return prefs().getString("server", "");
    }

    public static String deviceToken() {
        return prefs().getString("deviceToken", "");
    }

    public static String role() {
        return prefs().getString("role", "");
    }

    public static String deviceName() {
        return prefs().getString("deviceName", "");
    }

    public static boolean paired() {
        return !server().isEmpty() && !deviceToken().isEmpty();
    }

    public static void savePairing(String server, String token, String role, String name) {
        prefs().edit().putString("server", server).putString("deviceToken", token)
                .putString("role", role).putString("deviceName", name).apply();
    }

    public static void clearPairing() {
        prefs().edit().remove("deviceToken").remove("role").remove("deviceName")
                .remove("staffToken").remove("staffName").remove("staffRole").apply();
    }

    public static String staffToken() {
        return prefs().getString("staffToken", "");
    }

    public static String staffName() {
        return prefs().getString("staffName", "");
    }

    public static String staffRole() {
        return prefs().getString("staffRole", "");
    }

    public static void saveStaff(String token, String name, String role) {
        prefs().edit().putString("staffToken", token).putString("staffName", name).putString("staffRole", role).apply();
    }

    public static void clearStaff() {
        prefs().edit().remove("staffToken").remove("staffName").remove("staffRole").apply();
    }

    /** "192.168.1.20" → "192.168.1.20:8080" */
    public static String normalize(String address) {
        String a = address == null ? "" : address.trim();
        if (a.startsWith("http://")) a = a.substring(7);
        while (a.endsWith("/")) a = a.substring(0, a.length() - 1);
        if (!a.isEmpty() && !a.contains(":")) a = a + ":" + DEFAULT_PORT;
        return a;
    }

    // ---------------------------------------------------------------- requests
    public static JSONObject get(String path) throws IOException, ApiException {
        return request(server(), "GET", path, null);
    }

    public static JSONObject post(String path, JSONObject body) throws IOException, ApiException {
        return request(server(), "POST", path, body == null ? new JSONObject() : body);
    }

    public static JSONObject request(String server, String method, String path, JSONObject body) throws IOException, ApiException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://" + server + path).openConnection();
        try {
            c.setConnectTimeout(3000);
            c.setReadTimeout(8000);
            c.setRequestMethod(method);
            c.setUseCaches(false);
            String token = deviceToken();
            if (!token.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + token);
            String staff = staffToken();
            if (!staff.isEmpty()) c.setRequestProperty("X-Staff-Token", staff);
            if (body != null) {
                byte[] b = body.toString().getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setFixedLengthStreamingMode(b.length);
                OutputStream os = c.getOutputStream();
                os.write(b);
                os.close();
            }
            int status = c.getResponseCode();
            InputStream is = status < 400 ? c.getInputStream() : c.getErrorStream();
            String text = is == null ? "" : readAll(is);
            JSONObject json;
            try {
                json = text.isEmpty() ? new JSONObject() : new JSONObject(text);
            } catch (JSONException e) {
                throw new IOException("The store server sent an unexpected reply.");
            }
            if (status >= 400) {
                throw new ApiException(status, json.optString("error", "HTTP_" + status),
                        json.optString("message", "The store server refused the request (" + status + ")."), json);
            }
            return json;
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
