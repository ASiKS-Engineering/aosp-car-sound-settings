package com.asiks.carsound;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * Top view of the motorhome (front at the top) with the speakers of the DAC8x channel pairs:
 * cab front (1/2), cab rear (3/4) and living area (5/6, 7/8). Each speaker shows its level.
 * Dragging the listening point inside the cab sets balance (x) and fader (y).
 */
public class CamperSpeakerView extends View {

    public interface Listener {
        void onPositionChanged(float balance, float fader);

        void onTrackingStopped();
    }

    private static final float SNAP = 0.05f;

    private final float mDensity;
    private final int mAccent;
    private final Paint mBodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mOutlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mDetailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mGlassPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mWheelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mSpeakerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mWavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mInactivePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mCrossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mPointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mSmallLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final RectF mRect = new RectF();

    private SoundConfig mConfig = SoundConfig.defaults();
    private Listener mListener;
    private boolean mDragging;

    // Geometry, computed in onSizeChanged.
    private final RectF mBody = new RectF();
    private final RectF mDragArea = new RectF();
    private float mCabEnd;

    public CamperSpeakerView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mDensity = getResources().getDisplayMetrics().density;
        TypedArray a = context.obtainStyledAttributes(new int[] {android.R.attr.colorAccent});
        mAccent = a.getColor(0, 0xFF4FC3F7);
        a.recycle();

        mBodyPaint.setColor(0xFF22262C);
        mOutlinePaint.setColor(0xFF4A515B);
        mOutlinePaint.setStyle(Paint.Style.STROKE);
        mOutlinePaint.setStrokeWidth(2 * mDensity);
        mDetailPaint.setColor(0xFF353B43);
        mGlassPaint.setColor(0xFF1E3542);
        mWheelPaint.setColor(0xFF0A0B0D);

        mSpeakerPaint.setColor(mAccent);
        mWavePaint.setColor(mAccent);
        mWavePaint.setStyle(Paint.Style.STROKE);
        mWavePaint.setStrokeWidth(2.5f * mDensity);
        mWavePaint.setStrokeCap(Paint.Cap.ROUND);
        mInactivePaint.setColor(0x66FFFFFF);
        mInactivePaint.setStyle(Paint.Style.STROKE);
        mInactivePaint.setStrokeWidth(1.5f * mDensity);
        mInactivePaint.setPathEffect(new DashPathEffect(new float[] {4 * mDensity, 3 * mDensity}, 0));

        mCrossPaint.setColor(0x55FFFFFF);
        mCrossPaint.setStrokeWidth(1 * mDensity);
        mCrossPaint.setPathEffect(new DashPathEffect(new float[] {5 * mDensity, 4 * mDensity}, 0));
        mPointPaint.setColor(0xFFFFFFFF);

        mLabelPaint.setColor(0xB3FFFFFF);
        mLabelPaint.setTextAlign(Paint.Align.CENTER);
        mLabelPaint.setTextSize(15 * mDensity);
        mSmallLabelPaint.setColor(0x80FFFFFF);
        mSmallLabelPaint.setTextAlign(Paint.Align.CENTER);
        mSmallLabelPaint.setTextSize(12 * mDensity);
    }

    public void setListener(Listener listener) {
        mListener = listener;
    }

    public void setConfig(SoundConfig config) {
        mConfig = config;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        float labelSpace = 22 * mDensity;
        float sideSpace = 26 * mDensity;
        float bodyH = h - 2 * labelSpace;
        float bodyW = Math.min(bodyH / 2.3f, w - 2 * sideSpace);
        float left = (w - bodyW) / 2f;
        mBody.set(left, labelSpace, left + bodyW, labelSpace + bodyH);
        mCabEnd = mBody.top + 0.40f * bodyH;
        float pad = 0.16f * bodyW;
        mDragArea.set(mBody.left + pad, mBody.top + 0.10f * bodyH,
                mBody.right - pad, mCabEnd - 0.03f * bodyH);
    }

    private float y(float fraction) {
        return mBody.top + fraction * mBody.height();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = mBody.width();

        // Wheels.
        float wheelW = 0.09f * w;
        float wheelH = 0.10f * mBody.height();
        for (float fy : new float[] {0.12f, 0.80f}) {
            mRect.set(mBody.left - wheelW * 0.6f, y(fy), mBody.left + wheelW * 0.4f, y(fy) + wheelH);
            canvas.drawRoundRect(mRect, 4 * mDensity, 4 * mDensity, mWheelPaint);
            mRect.set(mBody.right - wheelW * 0.4f, y(fy), mBody.right + wheelW * 0.6f, y(fy) + wheelH);
            canvas.drawRoundRect(mRect, 4 * mDensity, 4 * mDensity, mWheelPaint);
        }

        // Body with a rounded nose.
        canvas.drawRoundRect(mBody, 0.22f * w, 0.22f * w, mBodyPaint);
        mRect.set(mBody.left, mBody.top + 0.3f * w, mBody.right, mBody.bottom);
        canvas.drawRoundRect(mRect, 0.08f * w, 0.08f * w, mBodyPaint);
        canvas.drawRoundRect(mBody, 0.22f * w, 0.22f * w, mOutlinePaint);

        // Windshield.
        mPath.reset();
        mPath.moveTo(mBody.left + 0.14f * w, y(0.075f));
        mPath.lineTo(mBody.right - 0.14f * w, y(0.075f));
        mPath.lineTo(mBody.right - 0.08f * w, y(0.13f));
        mPath.lineTo(mBody.left + 0.08f * w, y(0.13f));
        mPath.close();
        canvas.drawPath(mPath, mGlassPaint);

        // Front seats.
        float seatW = 0.30f * w;
        float seatTop = y(0.17f);
        float seatBottom = y(0.27f);
        mRect.set(mBody.left + 0.12f * w, seatTop, mBody.left + 0.12f * w + seatW, seatBottom);
        canvas.drawRoundRect(mRect, 8 * mDensity, 8 * mDensity, mDetailPaint);
        mRect.offsetTo(mBody.right - 0.12f * w - seatW, seatTop);
        canvas.drawRoundRect(mRect, 8 * mDensity, 8 * mDensity, mDetailPaint);

        // Cab / living area divider.
        canvas.drawLine(mBody.left + 0.06f * w, mCabEnd, mBody.right - 0.06f * w, mCabEnd,
                mOutlinePaint);

        // Living area: table with benches and a rear bed.
        mRect.set(mBody.left + 0.30f * w, y(0.50f), mBody.right - 0.30f * w, y(0.60f));
        canvas.drawRoundRect(mRect, 6 * mDensity, 6 * mDensity, mDetailPaint);
        mRect.set(mBody.left + 0.10f * w, y(0.80f), mBody.right - 0.10f * w, y(0.96f));
        canvas.drawRoundRect(mRect, 10 * mDensity, 10 * mDensity, mDetailPaint);

        // Zone labels.
        canvas.drawText(getContext().getString(R.string.zone_front), mBody.centerX(),
                mBody.top - 6 * mDensity, mLabelPaint);
        canvas.drawText(getContext().getString(R.string.zone_living), mBody.centerX(),
                y(0.70f), mSmallLabelPaint);
        canvas.drawText(getContext().getString(R.string.zone_rear_end), mBody.centerX(),
                mBody.bottom + 17 * mDensity, mLabelPaint);
        canvas.drawText("L", mBody.left - 16 * mDensity, y(0.24f), mLabelPaint);
        canvas.drawText("R", mBody.right + 16 * mDensity, y(0.24f), mLabelPaint);

        // Speakers: cab front (1/2), cab rear (3/4), living area (5/6, 7/8).
        SoundConfig c = mConfig;
        float l = c.leftLevel();
        float r = c.rightLevel();
        float front = c.frontZoneLevel();
        float rear = c.rearZoneLevel();
        float living = c.livingZoneLevel();
        drawSpeakerPair(canvas, y(0.15f), l * front, r * front, true, "1", "2");
        drawSpeakerPair(canvas, y(0.33f), l * rear, r * rear, c.channels >= 4, "3", "4");
        drawSpeakerPair(canvas, y(0.53f), l * living, r * living, c.channels >= 8, "5", "6");
        drawSpeakerPair(canvas, y(0.86f), l * living, r * living, c.channels >= 8, "7", "8");

        // Listening point.
        float px = mDragArea.centerX() + c.balance * mDragArea.width() / 2f;
        float fader = c.channels >= 4 ? c.fader : 0f;
        float py = mDragArea.centerY() - fader * mDragArea.height() / 2f;
        canvas.drawLine(mDragArea.left, py, mDragArea.right, py, mCrossPaint);
        canvas.drawLine(px, mDragArea.top, px, mDragArea.bottom, mCrossPaint);
        canvas.drawCircle(px, py, (mDragging ? 15 : 12) * mDensity, mPointPaint);
        canvas.drawCircle(px, py, (mDragging ? 10 : 8) * mDensity, mSpeakerPaint);
    }

    private void drawSpeakerPair(Canvas canvas, float cy, float levelL, float levelR,
            boolean active, String labelL, String labelR) {
        float inset = 0.10f * mBody.width();
        drawSpeaker(canvas, mBody.left + inset, cy, levelL, active, 1, labelL);
        drawSpeaker(canvas, mBody.right - inset, cy, levelR, active, -1, labelR);
    }

    /** @param direction +1 = waves towards the right (left wall speaker), -1 = to the left */
    private void drawSpeaker(Canvas canvas, float cx, float cy, float level, boolean active,
            int direction, String label) {
        float radius = 0.055f * mBody.width() + 3 * mDensity;
        if (!active) {
            canvas.drawCircle(cx, cy, radius, mInactivePaint);
            canvas.drawText(label, cx, cy + 4 * mDensity, mSmallLabelPaint);
            return;
        }
        mSpeakerPaint.setAlpha((int) (70 + 185 * level));
        canvas.drawCircle(cx, cy, radius, mSpeakerPaint);
        mSpeakerPaint.setAlpha(255);
        int waves = level <= 0.01f ? 0 : (int) Math.ceil(level * 3);
        for (int i = 1; i <= waves; i++) {
            float wr = radius + i * 6 * mDensity;
            mRect.set(cx - wr, cy - wr, cx + wr, cy + wr);
            mWavePaint.setAlpha((int) (230 - i * 50));
            canvas.drawArc(mRect, direction > 0 ? -40 : 140, 80, false, mWavePaint);
        }
        canvas.drawText(label, cx, cy + 4 * mDensity, mSmallLabelPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) {
            return false;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (e.getY() > mCabEnd + 24 * mDensity) {
                    return false;  // only the cab is the listening area
                }
                mDragging = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                updatePosition(e.getX(), e.getY());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (mDragging) {
                    updatePosition(e.getX(), e.getY());
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (mDragging) {
                    mDragging = false;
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

    private void updatePosition(float x, float y) {
        float balance = snap((x - mDragArea.centerX()) / (mDragArea.width() / 2f));
        float fader = mConfig.channels >= 4
                ? snap((mDragArea.centerY() - y) / (mDragArea.height() / 2f)) : 0f;
        mConfig = mConfig.withBalance(balance).withFader(fader);
        invalidate();
        if (mListener != null) {
            mListener.onPositionChanged(mConfig.balance, mConfig.fader);
        }
    }

    private static float snap(float v) {
        v = SoundConfig.clamp(v, -1f, 1f);
        v = Math.round(v * 20f) / 20f;  // 5 % steps
        return Math.abs(v) < SNAP ? 0f : v;
    }
}
