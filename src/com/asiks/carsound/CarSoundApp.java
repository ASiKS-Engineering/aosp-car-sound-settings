package com.asiks.carsound;

import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.os.Process;
import android.os.UserManager;
import android.util.Log;

/**
 * Starts the {@link SoundEngine} in exactly one process.
 *
 * <p>As a system app the process is persistent in the system user (user 0), which also runs
 * headless on Android Automotive; settings UI processes of other users must not create a
 * second effect instance. A side-loaded development build (not a system app) is never
 * persistent and runs only in the foreground user, so it starts the engine there.
 */
public class CarSoundApp extends Application {
    private static final String TAG = "CarSound";

    private SoundEngine mEngine;

    @Override
    public void onCreate() {
        super.onCreate();
        boolean systemApp = (getApplicationInfo().flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        boolean systemUser = getSystemService(UserManager.class).isSystemUser();
        if (systemApp && !systemUser) {
            Log.i(TAG, "UI process of user " + Process.myUserHandle() + ", engine runs in user 0");
            return;
        }
        mEngine = new SoundEngine(this);
        mEngine.start();
    }
}
