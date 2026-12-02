package com.asiks.carsound;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

/**
 * Stores the sound configuration in Settings.Global.
 *
 * <p>Global settings are shared by all Android users, so the settings UI (foreground user)
 * and the effect engine (persistent process in the system user) see the same values and get
 * change notifications without a cross-user binder connection.
 */
public final class SoundStore {
    private static final String TAG = "CarSound";

    public static final String KEY_CONFIG = "asiks_car_sound_config";
    /** Written by the engine: "active", "disabled" or "error: ...". */
    public static final String KEY_STATUS = "asiks_car_sound_status";

    private static final long WRITE_DELAY_MS = 40;

    private final ContentResolver mResolver;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private SoundConfig mPending;
    private final Runnable mFlush = this::flush;

    public SoundStore(Context context) {
        mResolver = context.getContentResolver();
    }

    public SoundConfig load() {
        return SoundConfig.fromJson(Settings.Global.getString(mResolver, KEY_CONFIG));
    }

    /** Saves immediately. */
    public void save(SoundConfig config) {
        mHandler.removeCallbacks(mFlush);
        mPending = null;
        write(config);
    }

    /** Saves at most every {@link #WRITE_DELAY_MS}; used while a slider is dragged. */
    public void saveThrottled(SoundConfig config) {
        boolean scheduled = mPending != null;
        mPending = config;
        if (!scheduled) {
            mHandler.postDelayed(mFlush, WRITE_DELAY_MS);
        }
    }

    private void flush() {
        SoundConfig c = mPending;
        mPending = null;
        if (c != null) {
            write(c);
        }
    }

    private void write(SoundConfig config) {
        try {
            Settings.Global.putString(mResolver, KEY_CONFIG, config.toJson());
        } catch (SecurityException e) {
            Log.e(TAG, "Cannot write " + KEY_CONFIG + " (WRITE_SECURE_SETTINGS missing?)", e);
        }
    }

    public String loadStatus() {
        return Settings.Global.getString(mResolver, KEY_STATUS);
    }

    public void saveStatus(String status) {
        try {
            if (!status.equals(loadStatus())) {
                Settings.Global.putString(mResolver, KEY_STATUS, status);
            }
        } catch (SecurityException e) {
            Log.w(TAG, "Cannot write " + KEY_STATUS, e);
        }
    }

    public ContentObserver observe(String key, Runnable onChange) {
        ContentObserver observer = new ContentObserver(mHandler) {
            @Override
            public void onChange(boolean selfChange, Uri uri) {
                onChange.run();
            }
        };
        mResolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer);
        return observer;
    }

    public void unobserve(ContentObserver observer) {
        mResolver.unregisterContentObserver(observer);
    }
}
