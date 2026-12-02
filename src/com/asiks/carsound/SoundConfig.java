package com.asiks.carsound;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;

/**
 * Complete sound configuration. Immutable value object; serialized as JSON into
 * Settings.Global by {@link SoundStore}.
 */
public final class SoundConfig {

    /** Center frequencies of the graphic equalizer bands in Hz. */
    public static final int[] BAND_CENTERS = {31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000};
    /** Upper cutoff of each DynamicsProcessing EQ band (geometric mean to the next center). */
    public static final float[] BAND_CUTOFFS =
            {44f, 88f, 177f, 354f, 707f, 1414f, 2828f, 5657f, 11314f, 20000f};
    public static final int BAND_COUNT = BAND_CENTERS.length;

    public static final float EQ_RANGE_DB = 12f;
    public static final float TONE_RANGE_DB = 10f;
    /** Total gain per band after adding EQ, bass/treble and loudness is clamped to this. */
    public static final float MAX_TOTAL_DB = 18f;

    private static final float[] BASS_WEIGHTS = {1f, 1f, 0.8f, 0.45f, 0.15f, 0f, 0f, 0f, 0f, 0f};
    private static final float[] TREBLE_WEIGHTS = {0f, 0f, 0f, 0f, 0f, 0f, 0.15f, 0.45f, 0.85f, 1f};
    /** Loudness contour at the lowest volume (dB); scaled down towards full volume. */
    private static final float[] LOUDNESS_CURVE = {8f, 7f, 5f, 2.5f, 0.5f, 0f, 0f, 1f, 2.5f, 3.5f};

    public final boolean enabled;
    public final String preset;      // preset id, or Presets.CUSTOM
    public final float[] eq;         // BAND_COUNT gains in dB, +-EQ_RANGE_DB
    public final float bass;         // dB, +-TONE_RANGE_DB
    public final float treble;       // dB, +-TONE_RANGE_DB
    public final boolean loudness;
    public final float balance;      // -1 = left only, 0 = center, +1 = right only
    public final float fader;        // -1 = cab rear only, 0 = center, +1 = cab front only
    public final int channels;       // DAC output channels: 2, 4 (cab front/rear) or 8 (+ living)
    public final float living;       // living area level (DAC pairs 5/6, 7/8), 0..1

    public SoundConfig(boolean enabled, String preset, float[] eq, float bass, float treble,
            boolean loudness, float balance, float fader, int channels, float living) {
        this.enabled = enabled;
        this.preset = preset;
        this.eq = Arrays.copyOf(eq, BAND_COUNT);
        this.bass = clamp(bass, -TONE_RANGE_DB, TONE_RANGE_DB);
        this.treble = clamp(treble, -TONE_RANGE_DB, TONE_RANGE_DB);
        this.loudness = loudness;
        this.balance = clamp(balance, -1f, 1f);
        this.fader = clamp(fader, -1f, 1f);
        this.channels = (channels == 4 || channels == 8) ? channels : 2;
        this.living = clamp(living, 0f, 1f);
        for (int i = 0; i < BAND_COUNT; i++) {
            this.eq[i] = clamp(this.eq[i], -EQ_RANGE_DB, EQ_RANGE_DB);
        }
    }

    public static SoundConfig defaults() {
        return new SoundConfig(true, Presets.FLAT, new float[BAND_COUNT], 0f, 0f, false, 0f, 0f, 2, 1f);
    }

    public SoundConfig withEnabled(boolean v) {
        return new SoundConfig(v, preset, eq, bass, treble, loudness, balance, fader, channels, living);
    }

    public SoundConfig withEq(String presetId, float[] gains) {
        return new SoundConfig(enabled, presetId, gains, bass, treble, loudness, balance, fader, channels, living);
    }

    public SoundConfig withBand(int band, float gain) {
        float[] g = Arrays.copyOf(eq, BAND_COUNT);
        g[band] = gain;
        return new SoundConfig(enabled, Presets.CUSTOM, g, bass, treble, loudness, balance, fader, channels, living);
    }

    public SoundConfig withBass(float v) {
        return new SoundConfig(enabled, preset, eq, v, treble, loudness, balance, fader, channels, living);
    }

    public SoundConfig withTreble(float v) {
        return new SoundConfig(enabled, preset, eq, bass, v, loudness, balance, fader, channels, living);
    }

    public SoundConfig withLoudness(boolean v) {
        return new SoundConfig(enabled, preset, eq, bass, treble, v, balance, fader, channels, living);
    }

    public SoundConfig withBalance(float v) {
        return new SoundConfig(enabled, preset, eq, bass, treble, loudness, v, fader, channels, living);
    }

    public SoundConfig withFader(float v) {
        return new SoundConfig(enabled, preset, eq, bass, treble, loudness, balance, v, channels, living);
    }

    public SoundConfig withChannels(int v) {
        return new SoundConfig(enabled, preset, eq, bass, treble, loudness, balance, fader, v, living);
    }

    public SoundConfig withLiving(float v) {
        return new SoundConfig(enabled, preset, eq, bass, treble, loudness, balance, fader, channels, v);
    }

    /**
     * Final gain per DynamicsProcessing band.
     *
     * @param loudnessAmount 0..1, how much of the loudness contour to add (1 at low volume)
     */
    public float[] computeBandGains(float loudnessAmount) {
        float[] out = new float[BAND_COUNT];
        float l = loudness ? clamp(loudnessAmount, 0f, 1f) : 0f;
        for (int i = 0; i < BAND_COUNT; i++) {
            float g = eq[i] + bass * BASS_WEIGHTS[i] + treble * TREBLE_WEIGHTS[i]
                    + l * LOUDNESS_CURVE[i];
            out[i] = clamp(g, -MAX_TOTAL_DB, MAX_TOTAL_DB);
        }
        return out;
    }

    /** Linear gain of the left side (0..1) from the balance. */
    public float leftLevel() {
        return Math.min(1f, 1f - balance);
    }

    public float rightLevel() {
        return Math.min(1f, 1f + balance);
    }

    /** Linear gain of the front speakers (0..1) from the fader. */
    public float frontLevel() {
        return Math.min(1f, 1f + fader);
    }

    public float rearLevel() {
        return Math.min(1f, 1f - fader);
    }

    /** Effective level of the cab front pair (DAC 1/2); the audio HAL applies it. */
    public float frontZoneLevel() {
        return channels >= 4 ? frontLevel() : 1f;
    }

    public float rearZoneLevel() {
        return channels >= 4 ? rearLevel() : 0f;
    }

    public float livingZoneLevel() {
        return channels >= 8 ? living : 0f;
    }

    /**
     * Input gain in dB per channel of the effect (the stereo mix): balance only. Fader and
     * living area level are applied by the audio HAL after it copies the stereo mix to the
     * DAC channel pairs, so they are not part of the effect.
     */
    public float[] computeChannelGains(int channelCount) {
        float[] out = new float[channelCount];
        for (int ch = 0; ch < channelCount; ch++) {
            out[ch] = ch == 0 ? toDb(leftLevel()) : ch == 1 ? toDb(rightLevel()) : 0f;
        }
        return out;
    }

    private static float toDb(float linear) {
        if (linear <= 0.001f) {
            return -60f;
        }
        return (float) (20.0 * Math.log10(linear));
    }

    static float clamp(float v, float min, float max) {
        if (Float.isNaN(v)) {
            return 0f;
        }
        return Math.max(min, Math.min(max, v));
    }

    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("enabled", enabled);
            o.put("preset", preset);
            JSONArray a = new JSONArray();
            for (float g : eq) {
                a.put((double) g);
            }
            o.put("eq", a);
            o.put("bass", (double) bass);
            o.put("treble", (double) treble);
            o.put("loudness", loudness);
            o.put("balance", (double) balance);
            o.put("fader", (double) fader);
            o.put("channels", channels);
            o.put("living", (double) living);
            return o.toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Parses a stored config; returns defaults for null or malformed input. */
    public static SoundConfig fromJson(String json) {
        SoundConfig d = defaults();
        if (json == null || json.isEmpty()) {
            return d;
        }
        try {
            JSONObject o = new JSONObject(json);
            float[] g = new float[BAND_COUNT];
            JSONArray a = o.optJSONArray("eq");
            if (a != null) {
                for (int i = 0; i < BAND_COUNT && i < a.length(); i++) {
                    g[i] = (float) a.optDouble(i, 0.0);
                }
            }
            return new SoundConfig(
                    o.optBoolean("enabled", d.enabled),
                    o.optString("preset", Presets.CUSTOM),
                    g,
                    (float) o.optDouble("bass", 0.0),
                    (float) o.optDouble("treble", 0.0),
                    o.optBoolean("loudness", false),
                    (float) o.optDouble("balance", 0.0),
                    (float) o.optDouble("fader", 0.0),
                    o.optInt("channels", 2),
                    (float) o.optDouble("living", 1.0));
        } catch (JSONException e) {
            return d;
        }
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof SoundConfig)) {
            return false;
        }
        SoundConfig o = (SoundConfig) other;
        return enabled == o.enabled && preset.equals(o.preset) && Arrays.equals(eq, o.eq)
                && bass == o.bass && treble == o.treble && loudness == o.loudness
                && balance == o.balance && fader == o.fader && channels == o.channels
                && living == o.living;
    }

    @Override
    public int hashCode() {
        return toJson().hashCode();
    }
}
