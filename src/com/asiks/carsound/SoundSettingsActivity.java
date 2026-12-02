package com.asiks.carsound;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.graphics.Insets;
import android.media.AudioManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Sound settings: graphic equalizer, tone (bass/treble/loudness), speakers (motorhome view
 * with balance, fader, DAC channel mode, living area level) and volumes.
 */
public class SoundSettingsActivity extends Activity {

    private static final String VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION";

    private static final int TONE_STEPS = 40;     // -10..+10 dB in 0.5 dB steps
    private static final int LIVING_STEPS = 20;   // 0..100 % in 5 % steps
    private static final int[] CHANNEL_MODES = {2, 4, 8};
    private static final int[] CHANNEL_LABELS =
            {R.string.channels_2, R.string.channels_4, R.string.channels_8};

    /** Volume streams shown on the volume page: {stream, label}. */
    private static final int[][] STREAMS = {
            {AudioManager.STREAM_MUSIC, R.string.volume_media},
            {AudioManager.STREAM_VOICE_CALL, R.string.volume_call},
            {AudioManager.STREAM_RING, R.string.volume_ring},
            {AudioManager.STREAM_NOTIFICATION, R.string.volume_notification},
            {AudioManager.STREAM_ALARM, R.string.volume_alarm},
            {AudioManager.STREAM_SYSTEM, R.string.volume_system},
    };

    private SoundStore mStore;
    private AudioManager mAudioManager;
    private SoundConfig mConfig;
    private boolean mTracking;

    private ContentObserver mConfigObserver;
    private ContentObserver mStatusObserver;

    private View[] mPages;
    private TextView[] mNavItems;
    private Switch mEnableSwitch;
    private TextView mStatusText;
    private EqualizerView mEqualizer;
    private final List<TextView> mPresetButtons = new ArrayList<>();
    private SliderRow mBassRow;
    private SliderRow mTrebleRow;
    private CamperSpeakerView mCamper;
    private final List<TextView> mChannelButtons = new ArrayList<>();
    private TextView mChannelHint;
    private TextView mPositionValues;
    private SliderRow mLivingRow;
    private Switch mLoudnessSwitch;
    private final List<SliderRow> mVolumeRows = new ArrayList<>();

    private final BroadcastReceiver mVolumeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateVolumes();
        }
    };

    /** label + value + SeekBar, inflated from row_slider.xml. */
    private static final class SliderRow {
        final View root;
        final TextView value;
        final SeekBar seekBar;
        int stream;

        SliderRow(LayoutInflater inflater, ViewGroup parent, int labelRes) {
            root = inflater.inflate(R.layout.row_slider, parent, false);
            ((TextView) root.findViewById(R.id.label)).setText(labelRes);
            value = root.findViewById(R.id.value);
            seekBar = root.findViewById(R.id.seekbar);
            parent.addView(root);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sound);
        mStore = new SoundStore(this);
        mAudioManager = getSystemService(AudioManager.class);
        mConfig = mStore.load();

        // Edge-to-edge is enforced for targetSdk 35+: keep content clear of the car system bars.
        findViewById(R.id.root).setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });

        findViewById(R.id.back).setOnClickListener(v -> finish());

        mPages = new View[] {
                findViewById(R.id.page_eq), findViewById(R.id.page_tone),
                findViewById(R.id.page_speakers), findViewById(R.id.page_volume)};
        mNavItems = new TextView[] {
                findViewById(R.id.nav_eq), findViewById(R.id.nav_tone),
                findViewById(R.id.nav_speakers), findViewById(R.id.nav_volume)};
        for (int i = 0; i < mNavItems.length; i++) {
            final int page = i;
            mNavItems[i].setOnClickListener(v -> showPage(page));
        }

        mEnableSwitch = findViewById(R.id.enable_switch);
        mEnableSwitch.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> {
            if (checked != mConfig.enabled) {
                commit(mConfig.withEnabled(checked));
            }
        });
        mStatusText = findViewById(R.id.status);

        setupEqualizerPage();
        setupTonePage();
        setupSpeakersPage();
        setupVolumePage();

        showPage(savedInstanceState != null ? savedInstanceState.getInt("page", 0) : 0);
        bindConfig();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        for (int i = 0; i < mPages.length; i++) {
            if (mPages[i].getVisibility() == View.VISIBLE) {
                out.putInt("page", i);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        mConfigObserver = mStore.observe(SoundStore.KEY_CONFIG, () -> {
            SoundConfig stored = mStore.load();
            if (!mTracking && !stored.equals(mConfig)) {
                mConfig = stored;
                bindConfig();
            }
        });
        mStatusObserver = mStore.observe(SoundStore.KEY_STATUS, this::updateStatus);
        registerReceiver(mVolumeReceiver, new IntentFilter(VOLUME_CHANGED_ACTION),
                Context.RECEIVER_NOT_EXPORTED);
        mConfig = mStore.load();
        bindConfig();
        updateVolumes();
    }

    @Override
    protected void onPause() {
        super.onPause();
        mStore.unobserve(mConfigObserver);
        mStore.unobserve(mStatusObserver);
        unregisterReceiver(mVolumeReceiver);
    }

    private void showPage(int page) {
        for (int i = 0; i < mPages.length; i++) {
            mPages[i].setVisibility(i == page ? View.VISIBLE : View.GONE);
            mNavItems[i].setSelected(i == page);
        }
    }

    // ---------------------------------------------------------------- equalizer page

    private void setupEqualizerPage() {
        LinearLayout presets = findViewById(R.id.preset_container);
        LayoutInflater inflater = getLayoutInflater();
        for (Presets.Preset p : Presets.ALL) {
            TextView chip = (TextView) inflater.inflate(R.layout.preset_chip, presets, false);
            chip.setText(p.labelRes);
            chip.setTag(p.id);
            chip.setOnClickListener(v -> commit(mConfig.withEq(p.id, p.gains)));
            presets.addView(chip);
            mPresetButtons.add(chip);
        }

        mEqualizer = findViewById(R.id.equalizer);
        mEqualizer.setListener(new EqualizerView.Listener() {
            @Override
            public void onBandChanged(int band, float gainDb) {
                mTracking = true;
                SoundConfig c = mConfig.withBand(band, gainDb);
                mConfig = c.withEq(Presets.match(c.eq), c.eq);
                mStore.saveThrottled(mConfig);
                updatePresetSelection();
            }

            @Override
            public void onTrackingStopped() {
                mTracking = false;
                mStore.save(mConfig);
            }
        });

        findViewById(R.id.eq_reset).setOnClickListener(v -> {
            Presets.Preset flat = Presets.find(Presets.FLAT);
            commit(mConfig.withEq(flat.id, flat.gains));
        });
    }

    private void updatePresetSelection() {
        for (TextView chip : mPresetButtons) {
            chip.setSelected(chip.getTag().equals(mConfig.preset));
        }
    }

    // ---------------------------------------------------------------- tone page

    private void setupTonePage() {
        LinearLayout container = findViewById(R.id.tone_sliders);
        LayoutInflater inflater = getLayoutInflater();

        mBassRow = new SliderRow(inflater, container, R.string.tone_bass);
        mBassRow.seekBar.setMax(TONE_STEPS);
        mBassRow.seekBar.setOnSeekBarChangeListener(new ConfigSeekListener() {
            @Override
            SoundConfig update(int progress) {
                return mConfig.withBass(toneFromProgress(progress));
            }
        });

        mTrebleRow = new SliderRow(inflater, container, R.string.tone_treble);
        mTrebleRow.seekBar.setMax(TONE_STEPS);
        mTrebleRow.seekBar.setOnSeekBarChangeListener(new ConfigSeekListener() {
            @Override
            SoundConfig update(int progress) {
                return mConfig.withTreble(toneFromProgress(progress));
            }
        });

        mLoudnessSwitch = findViewById(R.id.loudness_switch);
        mLoudnessSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (checked != mConfig.loudness) {
                commit(mConfig.withLoudness(checked));
            }
        });

        findViewById(R.id.tone_reset).setOnClickListener(v -> commit(
                mConfig.withBass(0f).withTreble(0f).withLoudness(false)));
    }

    private static float toneFromProgress(int p) {
        return (p - TONE_STEPS / 2) * (2 * SoundConfig.TONE_RANGE_DB / TONE_STEPS);
    }

    private static int toneToProgress(float db) {
        return Math.round(db / (2 * SoundConfig.TONE_RANGE_DB / TONE_STEPS)) + TONE_STEPS / 2;
    }

    private String formatBalance(float b) {
        int pct = Math.round(Math.abs(b) * 100);
        if (pct == 0) {
            return getString(R.string.balance_center);
        }
        return getString(b < 0 ? R.string.balance_left : R.string.balance_right, pct);
    }

    private String formatFader(float f) {
        int pct = Math.round(Math.abs(f) * 100);
        if (pct == 0) {
            return getString(R.string.fader_center);
        }
        return getString(f > 0 ? R.string.fader_front : R.string.fader_rear, pct);
    }

    // ---------------------------------------------------------------- speakers page

    private void setupSpeakersPage() {
        LayoutInflater inflater = getLayoutInflater();
        LinearLayout channels = findViewById(R.id.channel_container);
        for (int i = 0; i < CHANNEL_MODES.length; i++) {
            final int mode = CHANNEL_MODES[i];
            TextView chip = (TextView) inflater.inflate(R.layout.preset_chip, channels, false);
            chip.setText(CHANNEL_LABELS[i]);
            chip.setTag(mode);
            // Three equal buttons that always fit next to the vehicle view.
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.height = getResources().getDimensionPixelSize(R.dimen.compact_height);
            lp.setMarginEnd(i < CHANNEL_MODES.length - 1
                    ? Math.round(6 * getResources().getDisplayMetrics().density) : 0);
            chip.setLayoutParams(lp);
            chip.setMinWidth(0);
            chip.setPadding(0, 0, 0, 0);
            chip.setTextSize(15);
            chip.setOnClickListener(v -> {
                if (mode == mConfig.channels) {
                    return;
                }
                SoundConfig c = mConfig.withChannels(mode);
                commit(mode >= 4 ? c : c.withFader(0f));
                Toast.makeText(this, R.string.channel_apply_hint, Toast.LENGTH_LONG).show();
            });
            channels.addView(chip);
            mChannelButtons.add(chip);
        }
        mChannelHint = findViewById(R.id.channel_hint);
        mPositionValues = findViewById(R.id.position_values);

        mCamper = findViewById(R.id.camper);
        mCamper.setListener(new CamperSpeakerView.Listener() {
            @Override
            public void onPositionChanged(float balance, float fader) {
                mTracking = true;
                mConfig = mConfig.withBalance(balance).withFader(fader);
                mStore.saveThrottled(mConfig);
                bindSpeakerValues();
            }

            @Override
            public void onTrackingStopped() {
                mTracking = false;
                mStore.save(mConfig);
            }
        });

        mLivingRow = new SliderRow(inflater, findViewById(R.id.living_container),
                R.string.living_level);
        mLivingRow.seekBar.setMax(LIVING_STEPS);
        // Compact row: the speakers page shares its height with the vehicle view.
        mLivingRow.root.setPadding(0, 0, 0, 0);
        mLivingRow.seekBar.getLayoutParams().height =
                getResources().getDimensionPixelSize(R.dimen.compact_height);
        ((TextView) mLivingRow.root.findViewById(R.id.label)).setTextSize(18);
        mLivingRow.seekBar.setOnSeekBarChangeListener(new ConfigSeekListener() {
            @Override
            SoundConfig update(int progress) {
                return mConfig.withLiving(progress / (float) LIVING_STEPS);
            }
        });

        findViewById(R.id.position_center).setOnClickListener(
                v -> commit(mConfig.withBalance(0f).withFader(0f)));
        // Left-hand drive: shift the sound towards the driver's seat.
        findViewById(R.id.position_driver).setOnClickListener(v -> commit(
                mConfig.withBalance(-0.3f).withFader(mConfig.channels >= 4 ? 0.3f : 0f)));
    }

    private void bindSpeakerValues() {
        mCamper.setConfig(mConfig);
        for (TextView chip : mChannelButtons) {
            chip.setSelected((Integer) chip.getTag() == mConfig.channels);
        }
        int hint = mConfig.channels == 8 ? R.string.channel_hint_8
                : mConfig.channels == 4 ? R.string.channel_hint_4 : R.string.channel_hint_2;
        mChannelHint.setText(hint);
        mPositionValues.setText(getString(R.string.position_values,
                formatBalance(mConfig.balance),
                mConfig.channels >= 4 ? formatFader(mConfig.fader) : "–"));
        boolean living = mConfig.channels >= 8;
        mLivingRow.seekBar.setEnabled(living);
        mLivingRow.root.setAlpha(living ? 1f : 0.4f);
        mLivingRow.value.setText(living
                ? Math.round(mConfig.living * 100) + " %" : getString(R.string.living_off));
    }

    /** Seek listener that writes the config while dragging (throttled) and on release. */
    private abstract class ConfigSeekListener implements SeekBar.OnSeekBarChangeListener {
        abstract SoundConfig update(int progress);

        @Override
        public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
            if (fromUser) {
                mConfig = update(progress);
                mStore.saveThrottled(mConfig);
                bindToneValues();
                bindSpeakerValues();
            }
        }

        @Override
        public void onStartTrackingTouch(SeekBar seekBar) {
            mTracking = true;
        }

        @Override
        public void onStopTrackingTouch(SeekBar seekBar) {
            mTracking = false;
            mStore.save(mConfig);
        }
    }

    // ---------------------------------------------------------------- volume page

    private void setupVolumePage() {
        LinearLayout container = findViewById(R.id.volume_container);
        LayoutInflater inflater = getLayoutInflater();
        for (int[] s : STREAMS) {
            SliderRow row = new SliderRow(inflater, container, s[1]);
            row.stream = s[0];
            row.seekBar.setMin(mAudioManager.getStreamMinVolume(row.stream));
            row.seekBar.setMax(mAudioManager.getStreamMaxVolume(row.stream));
            row.seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    if (fromUser) {
                        mAudioManager.setStreamVolume(row.stream, progress, 0);
                        row.value.setText(String.valueOf(progress));
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar sb) {}

                @Override
                public void onStopTrackingTouch(SeekBar sb) {
                    // Audible feedback for non-media streams at the new level.
                    if (row.stream != AudioManager.STREAM_MUSIC) {
                        mAudioManager.playSoundEffect(AudioManager.FX_KEY_CLICK, 1f);
                    }
                }
            });
            mVolumeRows.add(row);
        }
    }

    private void updateVolumes() {
        for (SliderRow row : mVolumeRows) {
            int v = mAudioManager.getStreamVolume(row.stream);
            if (!row.seekBar.isPressed()) {
                row.seekBar.setProgress(v);
            }
            row.value.setText(String.valueOf(v));
            row.seekBar.setEnabled(!mAudioManager.isVolumeFixed());
        }
    }

    // ---------------------------------------------------------------- binding

    private void commit(SoundConfig config) {
        mConfig = config;
        mStore.save(config);
        bindConfig();
    }

    private void bindConfig() {
        mEnableSwitch.setChecked(mConfig.enabled);
        mEqualizer.setGains(mConfig.eq);
        mEqualizer.setEnabledLook(mConfig.enabled);
        updatePresetSelection();
        mBassRow.seekBar.setProgress(toneToProgress(mConfig.bass));
        mTrebleRow.seekBar.setProgress(toneToProgress(mConfig.treble));
        mLivingRow.seekBar.setProgress(Math.round(mConfig.living * LIVING_STEPS));
        mLoudnessSwitch.setChecked(mConfig.loudness);
        bindToneValues();
        bindSpeakerValues();
        updateStatus();
    }

    private void bindToneValues() {
        mBassRow.value.setText(
                getString(R.string.value_db, EqualizerView.formatGain(mConfig.bass)));
        mTrebleRow.value.setText(
                getString(R.string.value_db, EqualizerView.formatGain(mConfig.treble)));
    }

    private void updateStatus() {
        String status = mStore.loadStatus();
        if (status == null) {
            mStatusText.setText(R.string.status_no_engine);
        } else if (status.startsWith("error")) {
            mStatusText.setText(getString(R.string.status_error,
                    status.substring(Math.min(status.length(), 7)).trim()));
        } else if (!mConfig.enabled) {
            mStatusText.setText(R.string.status_disabled);
        } else {
            mStatusText.setText(R.string.status_active);
        }
        mStatusText.setTextColor(status != null && status.startsWith("error")
                ? 0xFFFF8A80 : 0x99FFFFFF);
    }
}
