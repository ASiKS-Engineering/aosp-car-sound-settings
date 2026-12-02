package com.asiks.carsound;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.Arrays;
import java.util.Locale;

/**
 * Touch-friendly graphic equalizer: one vertical slider per band plus the resulting curve.
 * A touch selects the nearest band; dragging up/down changes its gain in 0.5 dB steps.
 */
public class EqualizerView extends View {

    public interface Listener {
        void onBandChanged(int band, float gainDb);

        void onTrackingStopped();
    }

    private static final float STEP_DB = 0.5f;

    private final float mDensity;
    private final float[] mGains = new float[SoundConfig.BAND_COUNT];
    private final float mRange = SoundConfig.EQ_RANGE_DB;

    private final Paint mTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mActivePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mThumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mCurvePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mValuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();

    private final int mAccent;
    private Listener mListener;
    private int mDragBand = -1;
    private boolean mEnabledLook = true;

    // Layout, computed in onSizeChanged.
    private float mTop;
    private float mBottom;
    private float mLeft;
    private float mColumn;

    public EqualizerView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mDensity = getResources().getDisplayMetrics().density;

        TypedArray a = context.obtainStyledAttributes(new int[] {android.R.attr.colorAccent});
        mAccent = a.getColor(0, 0xFF4FC3F7);
        a.recycle();

        mTrackPaint.setColor(0x33FFFFFF);
        mTrackPaint.setStrokeWidth(6 * mDensity);
        mTrackPaint.setStrokeCap(Paint.Cap.ROUND);

        mGridPaint.setColor(0x22FFFFFF);
        mGridPaint.setStrokeWidth(1 * mDensity);

        mActivePaint.setColor(mAccent);
        mActivePaint.setStrokeWidth(6 * mDensity);
        mActivePaint.setStrokeCap(Paint.Cap.ROUND);

        mThumbPaint.setColor(0xFFFFFFFF);

        mCurvePaint.setColor(mAccent);
        mCurvePaint.setStyle(Paint.Style.STROKE);
        mCurvePaint.setStrokeWidth(3 * mDensity);

        mFillPaint.setStyle(Paint.Style.FILL);

        mLabelPaint.setColor(0xB3FFFFFF);
        mLabelPaint.setTextAlign(Paint.Align.CENTER);
        mLabelPaint.setTextSize(16 * mDensity);

        mValuePaint.setColor(0xFFFFFFFF);
        mValuePaint.setTextAlign(Paint.Align.CENTER);
        mValuePaint.setTextSize(15 * mDensity);
    }

    public void setListener(Listener listener) {
        mListener = listener;
    }

    public void setGains(float[] gains) {
        if (mDragBand >= 0) {
            return;  // do not fight the finger with echoed values
        }
        if (!Arrays.equals(mGains, gains)) {
            System.arraycopy(gains, 0, mGains, 0, SoundConfig.BAND_COUNT);
            invalidate();
        }
    }

    /** Dims the view when the sound processing is switched off. */
    public void setEnabledLook(boolean enabled) {
        mEnabledLook = enabled;
        setAlpha(enabled ? 1f : 0.45f);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        float pad = 8 * mDensity;
        mTop = pad + 26 * mDensity;          // room for the value labels
        mBottom = h - pad - 28 * mDensity;   // room for the frequency labels
        mLeft = getPaddingLeft() + pad;
        float right = w - getPaddingRight() - pad;
        mColumn = (right - mLeft) / SoundConfig.BAND_COUNT;
        mFillPaint.setShader(new LinearGradient(0, mTop, 0, mBottom,
                (mAccent & 0x00FFFFFF) | 0x55000000, (mAccent & 0x00FFFFFF), Shader.TileMode.CLAMP));
    }

    private float bandX(int band) {
        return mLeft + mColumn * (band + 0.5f);
    }

    private float gainY(float gain) {
        float t = (mRange - gain) / (2 * mRange);
        return mTop + t * (mBottom - mTop);
    }

    private float yToGain(float y) {
        float t = (y - mTop) / (mBottom - mTop);
        float g = mRange - t * 2 * mRange;
        g = Math.round(g / STEP_DB) * STEP_DB;
        return SoundConfig.clamp(g, -mRange, mRange);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float zeroY = gainY(0);
        // Grid lines at +range, +range/2, 0, -range/2, -range.
        for (int i = 0; i <= 4; i++) {
            float y = mTop + i * (mBottom - mTop) / 4f;
            mGridPaint.setAlpha(i == 2 ? 0x55 : 0x22);
            canvas.drawLine(mLeft, y, mLeft + mColumn * SoundConfig.BAND_COUNT, y, mGridPaint);
        }

        // Curve through the band points (Catmull-Rom converted to cubic Beziers).
        int n = SoundConfig.BAND_COUNT;
        mPath.reset();
        mPath.moveTo(bandX(0), gainY(mGains[0]));
        for (int i = 0; i < n - 1; i++) {
            float x0 = bandX(Math.max(i - 1, 0));
            float y0 = gainY(mGains[Math.max(i - 1, 0)]);
            float x1 = bandX(i);
            float y1 = gainY(mGains[i]);
            float x2 = bandX(i + 1);
            float y2 = gainY(mGains[i + 1]);
            float x3 = bandX(Math.min(i + 2, n - 1));
            float y3 = gainY(mGains[Math.min(i + 2, n - 1)]);
            mPath.cubicTo(x1 + (x2 - x0) / 6f, y1 + (y2 - y0) / 6f,
                    x2 - (x3 - x1) / 6f, y2 - (y3 - y1) / 6f, x2, y2);
        }
        Path fill = new Path(mPath);
        fill.lineTo(bandX(n - 1), mBottom);
        fill.lineTo(bandX(0), mBottom);
        fill.close();
        canvas.drawPath(fill, mFillPaint);

        for (int i = 0; i < n; i++) {
            float x = bandX(i);
            float y = gainY(mGains[i]);
            canvas.drawLine(x, mTop, x, mBottom, mTrackPaint);
            canvas.drawLine(x, zeroY, x, y, mActivePaint);
        }
        canvas.drawPath(mPath, mCurvePaint);

        for (int i = 0; i < n; i++) {
            float x = bandX(i);
            float y = gainY(mGains[i]);
            float r = (i == mDragBand ? 17 : 13) * mDensity;
            canvas.drawCircle(x, y, r, mThumbPaint);
            canvas.drawCircle(x, y, r - 4 * mDensity, mActivePaint);

            canvas.drawText(formatGain(mGains[i]), x, mTop - 12 * mDensity, mValuePaint);
            canvas.drawText(formatFreq(SoundConfig.BAND_CENTERS[i]), x,
                    mBottom + 24 * mDensity, mLabelPaint);
        }
    }

    static String formatGain(float g) {
        if (Math.abs(g) < 0.05f) {
            return "0";
        }
        return String.format(Locale.ROOT, g == Math.rint(g) ? "%+.0f" : "%+.1f", g);
    }

    private static String formatFreq(int hz) {
        return hz >= 1000 ? (hz / 1000) + "k" : String.valueOf(hz);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) {
            return false;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                int band = (int) ((e.getX() - mLeft) / mColumn);
                if (band < 0 || band >= SoundConfig.BAND_COUNT) {
                    return false;
                }
                mDragBand = band;
                getParent().requestDisallowInterceptTouchEvent(true);
                updateDrag(e.getY());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (mDragBand >= 0) {
                    updateDrag(e.getY());
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (mDragBand >= 0) {
                    mDragBand = -1;
                    invalidate();
                    if (mListener != null) {
                        mListener.onTrackingStopped();
                    }
                }
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    private void updateDrag(float y) {
        float g = yToGain(y);
        if (g != mGains[mDragBand]) {
            mGains[mDragBand] = g;
            if (mListener != null) {
                mListener.onBandChanged(mDragBand, g);
            }
        }
        invalidate();
    }
}
