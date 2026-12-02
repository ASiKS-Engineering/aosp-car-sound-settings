package com.asiks.carsound;

import android.util.Log;

import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Passes the speaker zone settings to the primary audio HAL through system properties
 * (vendor_public_prop vendor_audio_zone_prop in the device sepolicy: platform_app sets it,
 * the audio HAL reads it). The HAL copies the stereo mix to the DAC8x channel pairs:
 *
 * <pre>
 *   DAC 1/2  cab front    fader        vendor.audio.asiks.fader   -1 rear .. +1 front
 *   DAC 3/4  cab rear     fader
 *   DAC 5/6  living area  level        vendor.audio.asiks.living  0 .. 1
 *   DAC 7/8  living area  level
 *   channel count 2 / 4 / 8            persist.vendor.audio.asiks.channels (next stream start)
 * </pre>
 *
 * See device/brcm/rpi5/audio/alsa/StreamAlsaMonoPipe.cpp.
 */
final class ZoneControl {
    private static final String TAG = "CarSound";

    static final String PROP_CHANNELS = "persist.vendor.audio.asiks.channels";
    static final String PROP_FADER = "vendor.audio.asiks.fader";
    static final String PROP_LIVING = "vendor.audio.asiks.living";

    private final Method mGet;
    private final Method mSet;

    ZoneControl() {
        Method get = null;
        Method set = null;
        try {
            // Hidden API; allowed for platform-signed apps.
            Class<?> sp = Class.forName("android.os.SystemProperties");
            get = sp.getMethod("get", String.class);
            set = sp.getMethod("set", String.class, String.class);
        } catch (ReflectiveOperationException e) {
            Log.w(TAG, "SystemProperties not accessible, speaker zones unavailable", e);
        }
        mGet = get;
        mSet = set;
    }

    void apply(SoundConfig config) {
        if (mSet == null) {
            return;
        }
        set(PROP_CHANNELS, Integer.toString(config.channels));
        set(PROP_FADER, String.format(Locale.ROOT, "%.3f", config.fader));
        set(PROP_LIVING, String.format(Locale.ROOT, "%.3f", config.living));
    }

    private void set(String key, String value) {
        try {
            if (!value.equals(mGet.invoke(null, key))) {
                mSet.invoke(null, key, value);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            // Side-loaded development builds are not allowed to set the property.
            Log.w(TAG, "Cannot set " + key + "=" + value + ": " + e);
        }
    }
}
