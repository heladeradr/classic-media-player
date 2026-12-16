package com.heladeradragon.hdsclassicmediaplayer;

import android.app.AndroidAppHelper;
import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

/** Keeps the module settings current inside System UI. Until the first read everything is on. */
final class ConfigWatcher {
    static volatile Config.Snapshot current = Config.DEFAULT;
    private static int tries;
    // Only changed and invoked on the main thread, after settings have been read.
    static volatile Runnable onNoiseModeChanged;

    static void start() {
        Handler main = new Handler(Looper.getMainLooper());
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    Context context = AndroidAppHelper.currentApplication();
                    if (context == null) {
                        if (++tries < 60) main.postDelayed(this, 500);
                        return;
                    }
                    ContentObserver observer = new ContentObserver(main) {
                        @Override
                        public void onChange(boolean self) {
                            read(context);
                        }
                    };
                    for (String key : Config.ALL_KEYS) {
                        context.getContentResolver().registerContentObserver(
                                Settings.Secure.getUriFor(key), false, observer);
                    }
                    read(context);
                } catch (Throwable t) {
                    MainHook.log("settings unavailable, everything stays on: " + t);
                }
            }
        });
    }

    private static volatile String pendingStatus;
    private static int statusTries;

    /** Publishes the module status (for the Settings page). Retries until an app context exists. */
    static void publish(String status) {
        pendingStatus = status;
        Handler main = new Handler(Looper.getMainLooper());
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    Context context = AndroidAppHelper.currentApplication();
                    if (context == null) {
                        if (++statusTries < 60) main.postDelayed(this, 500);
                        return;
                    }
                    Settings.Secure.putString(context.getContentResolver(), Config.K_STATUS, pendingStatus);
                } catch (Throwable t) {
                    MainHook.log("status not published: " + t);
                }
            }
        });
    }
    private static void read(Context context) {
        try {
            Config.Snapshot old = current;
            current = Config.parse(k -> Settings.Secure.getString(context.getContentResolver(), k));
            Runnable redraw = onNoiseModeChanged;
            if (redraw != null && (old.noise != current.noise || old.noiseAlways != current.noiseAlways
                    || old.balanced != current.balanced)) redraw.run();
            MainHook.log("settings: " + current);
        } catch (Throwable t) {
            MainHook.log("settings read failed: " + t);
        }
    }
}
