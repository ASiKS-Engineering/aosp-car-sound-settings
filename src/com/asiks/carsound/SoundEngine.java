package com.asiks.carsound;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.media.AudioManager;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.DynamicsProcessing;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Owns one global {@link DynamicsProcessing} instance on the output mix (audio session 0)
 * and keeps it in sync with the stored {@link SoundConfig}.
 *
 * <p>Signal chain per channel: input gain (balance) -> 10 band pre-EQ (graphic EQ +
 * bass/treble + loudness) -> limiter (protects against clipping from EQ boosts).
 *
 * <p>Only one engine may exist on the device, otherwise the effect would be applied twice;
 * see {@link CarSoundApp} for where it is started.
 */
public final class SoundEngine {
    private static final String TAG = "CarSound";

    /** Channels the config is built for; the framework replicates it to the real count. */
    private static final int CONFIG_CHANNELS = 2;
    private static final int PRIORITY = 1000;
    private static final long RETRY_MS = 2000;
    private static final long HEALTH_CHECK_MS = 15000;

    private static final String VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION";

    private final Context mContext;
    private final SoundStore mStore;
    private final ZoneControl mZones = new ZoneControl();
    private final AudioManager mAudioManager;
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private DynamicsProcessing mEffect;
    private int mChannels;
    private SoundConfig mConfig;
    private ContentObserver mObserver;
    private int mFailures;

    private final Runnable mRetry = this::applyCurrent;
    private final Runnable mHealthCheck = this::healthCheck;

    private final BroadcastReceiver mVolumeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (mConfig != null && mConfig.loudness) {
                applyCurrent();
            }
        }
    };

    public SoundEngine(Context context) {
        mContext = context.getApplicationContext();
        mStore = new SoundStore(mContext);
        mAudioManager = mContext.getSystemService(AudioManager.class);
    }

    public void start() {
        Log.i(TAG, "Sound engine starting");
        mObserver = mStore.observe(SoundStore.KEY_CONFIG, this::applyCurrent);
        mContext.registerReceiver(mVolumeReceiver, new IntentFilter(VOLUME_CHANGED_ACTION),
                Context.RECEIVER_NOT_EXPORTED);  // only the system sends this broadcast
        applyCurrent();
        mHandler.postDelayed(mHealthCheck, HEALTH_CHECK_MS);
    }

    public void stop() {
        mHandler.removeCallbacksAndMessages(null);
        if (mObserver != null) {
            mStore.unobserve(mObserver);
            mObserver = null;
        }
        mContext.unregisterReceiver(mVolumeReceiver);
        release();
    }

    private void applyCurrent() {
        mHandler.removeCallbacks(mRetry);
        mConfig = mStore.load();
        // Speaker zones are routing, independent of the effect and of the master switch.
        mZones.apply(mConfig);
        try {
            if (mEffect == null) {
                mEffect = create();
            }
            apply(mEffect, mConfig);
            mFailures = 0;
            mStore.saveStatus(mConfig.enabled ? "active" : "disabled");
        } catch (RuntimeException e) {
            // Typical causes: audioserver not up yet during boot, audioserver restarted
            // (effect handle is dead), or the effect is not available in the effect HAL.
            mFailures++;
            Log.w(TAG, "Applying sound config failed (attempt " + mFailures + ")", e);
            mStore.saveStatus("error: " + e.getMessage());
            release();
            mHandler.postDelayed(mRetry, Math.min(RETRY_MS * mFailures, 30000));
        }
    }

    private DynamicsProcessing create() {
        DynamicsProcessing.Config.Builder builder = new DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, CONFIG_CHANNELS,
                /* preEqInUse */ true, SoundConfig.BAND_COUNT,
                /* mbcInUse */ false, 0,
                /* postEqInUse */ false, 0,
                /* limiterInUse */ true);
        DynamicsProcessing.Eq eq =
                new DynamicsProcessing.Eq(true, true, SoundConfig.BAND_COUNT);
        for (int i = 0; i < SoundConfig.BAND_COUNT; i++) {
            eq.setBand(i, new DynamicsProcessing.EqBand(true, SoundConfig.BAND_CUTOFFS[i], 0f));
        }
        builder.setPreEqAllChannelsTo(eq);
        builder.setLimiterAllChannelsTo(limiter());
        builder.setInputGainAllChannelsTo(0f);

        DynamicsProcessing effect =
                new DynamicsProcessing(PRIORITY, /* audioSession: output mix */ 0, builder.build());
        effect.setControlStatusListener(new AudioEffect.OnControlStatusChangeListener() {
            @Override
            public void onControlStatusChange(AudioEffect e, boolean controlGranted) {
                Log.i(TAG, "Effect control " + (controlGranted ? "granted" : "lost"));
                if (controlGranted) {
                    mHandler.post(SoundEngine.this::applyCurrent);
                }
            }
        });
        // The effect runs with the channel count of the output mix (2 = stereo, 4 = quad, ...).
        mChannels = effect.getChannelCount();
        Log.i(TAG, "DynamicsProcessing created on output mix, id " + effect.getId()
                + ", " + mChannels + " channels");
        return effect;
    }

    private static DynamicsProcessing.Limiter limiter() {
        return new DynamicsProcessing.Limiter(/* inUse */ true, /* enabled */ true,
                /* linkGroup */ 0, /* attackMs */ 1f, /* releaseMs */ 60f, /* ratio */ 10f,
                /* thresholdDb */ -1f, /* postGainDb */ 0f);
    }

    private void apply(DynamicsProcessing effect, SoundConfig config) {
        float[] bands = config.computeBandGains(loudnessAmount());
        for (int i = 0; i < SoundConfig.BAND_COUNT; i++) {
            effect.setPreEqBandAllChannelsTo(i,
                    new DynamicsProcessing.EqBand(true, SoundConfig.BAND_CUTOFFS[i], bands[i]));
        }
        float[] channels = config.computeChannelGains(mChannels);
        for (int ch = 0; ch < mChannels; ch++) {
            effect.setInputGainbyChannel(ch, channels[ch]);
        }
        int status = effect.setEnabled(config.enabled);
        if (status != AudioEffect.SUCCESS) {
            throw new IllegalStateException("setEnabled returned " + status);
        }
    }

    /** 1 at minimum media volume, 0 at maximum. */
    private float loudnessAmount() {
        int max = mAudioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int min = mAudioManager.getStreamMinVolume(AudioManager.STREAM_MUSIC);
        int cur = mAudioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (max <= min) {
            return 0f;
        }
        float pos = (cur - min) / (float) (max - min);
        return 1f - pos;
    }

    /** Detects a dead effect handle after an audioserver restart and rebuilds it. */
    private void healthCheck() {
        mHandler.postDelayed(mHealthCheck, HEALTH_CHECK_MS);
        if (mEffect == null) {
            return;
        }
        try {
            mEffect.getInputGainByChannelIndex(0);
            if (mEffect.getEnabled() != mConfig.enabled) {
                applyCurrent();
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Effect handle is dead, recreating", e);
            release();
            applyCurrent();
        }
    }

    private void release() {
        if (mEffect != null) {
            try {
                mEffect.release();
            } catch (RuntimeException ignored) {
                // Handle already dead.
            }
            mEffect = null;
        }
    }
}
