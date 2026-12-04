package com.demo.kiosk;

import android.app.Application;

/** Holds the one Sync instance shared by every screen. */
public class App extends Application {

    private static App instance;
    private Sync sync;

    public static App get() {
        return instance;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        sync = new Sync();
    }

    public Sync sync() {
        return sync;
    }
}
