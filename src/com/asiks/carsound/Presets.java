package com.asiks.carsound;

import java.util.Arrays;

/** Built-in equalizer presets (10 bands, 31 Hz .. 16 kHz, dB). */
public final class Presets {

    public static final String CUSTOM = "custom";
    public static final String FLAT = "flat";

    public static final class Preset {
        public final String id;
        public final int labelRes;
        public final float[] gains;

        Preset(String id, int labelRes, float... gains) {
            this.id = id;
            this.labelRes = labelRes;
            this.gains = gains;
        }
    }

    public static final Preset[] ALL = {
            new Preset(FLAT, R.string.preset_flat, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
            new Preset("rock", R.string.preset_rock, 5, 4, 3, 1, -1, -1, 1, 3, 4, 5),
            new Preset("pop", R.string.preset_pop, -1, 1, 3, 4, 3, 1, -1, -1, 1, 2),
            new Preset("jazz", R.string.preset_jazz, 3, 2, 1, 2, -1, -1, 0, 1, 2, 3),
            new Preset("classical", R.string.preset_classical, 4, 3, 2, 1, -1, -1, 0, 2, 3, 4),
            new Preset("vocal", R.string.preset_vocal, -2, -2, -1, 1, 3, 4, 4, 2, 0, -1),
            new Preset("bass", R.string.preset_bass, 7, 6, 5, 3, 1, 0, 0, 0, 0, 0),
            new Preset("treble", R.string.preset_treble, 0, 0, 0, 0, 0, 1, 2, 4, 5, 6),
            new Preset("speech", R.string.preset_speech, -4, -3, -1, 0, 2, 4, 4, 3, 1, -2),
    };

    private Presets() {}

    public static Preset find(String id) {
        for (Preset p : ALL) {
            if (p.id.equals(id)) {
                return p;
            }
        }
        return null;
    }

    /** Returns the id of the preset matching the gains exactly, or {@link #CUSTOM}. */
    public static String match(float[] gains) {
        for (Preset p : ALL) {
            if (Arrays.equals(p.gains, gains)) {
                return p.id;
            }
        }
        return CUSTOM;
    }
}
