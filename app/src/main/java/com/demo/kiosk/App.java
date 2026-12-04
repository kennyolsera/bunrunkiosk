package com.demo.kiosk;

import android.app.Application;
import android.content.SharedPreferences;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

/** Holds the active order store and the store-network settings. */
public class App extends Application {

    public static final String MODE_STANDALONE = "standalone";
    public static final String MODE_HUB = "hub";
    public static final String MODE_CLIENT = "client";

    private static App instance;

    private SharedPreferences prefs;
    private final LocalStore local = new LocalStore();
    private OrderStore store;
    private HubServer hub;

    public static App get() {
        return instance;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        prefs = getSharedPreferences("bunrun", MODE_PRIVATE);
        applyNetwork();
    }

    public SharedPreferences prefs() {
        return prefs;
    }

    public String mode() {
        return prefs.getString("mode", MODE_STANDALONE);
    }

    public String hubHost() {
        return prefs.getString("hubHost", "");
    }

    public void setNetwork(String mode, String host) {
        prefs.edit().putString("mode", mode).putString("hubHost", host == null ? "" : host.trim()).apply();
        applyNetwork();
    }

    public synchronized void applyNetwork() {
        if (hub != null) {
            hub.stop();
            hub = null;
        }
        if (store != null && store != local) store.stop();
        if (MODE_CLIENT.equals(mode()) && !hubHost().isEmpty()) {
            store = new RemoteStore(hubHost());
            store.start();
        } else {
            store = local;
            if (MODE_HUB.equals(mode())) {
                hub = new HubServer(local);
                hub.start();
            }
        }
    }

    public OrderStore store() {
        return store;
    }

    public LocalStore localStore() {
        return local;
    }

    public boolean isLocal() {
        return store == local;
    }

    public String networkLabel() {
        if (store instanceof RemoteStore) {
            RemoteStore r = (RemoteStore) store;
            return r.isOnline() ? "● Connected to hub " + r.host() : "● OFFLINE · hub " + r.host();
        }
        if (hub != null) {
            String err = hub.error();
            return err != null ? "● " + err : "● Hub · " + localIp() + ":" + HubServer.PORT;
        }
        return "● This device only";
    }

    public boolean networkOk() {
        if (store instanceof RemoteStore) return ((RemoteStore) store).isOnline();
        return hub == null || hub.error() == null;
    }

    /** First private IPv4 address of this device (Wi-Fi / Ethernet). */
    public static String localIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress() && a.isSiteLocalAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "no-wifi-ip";
    }
}
