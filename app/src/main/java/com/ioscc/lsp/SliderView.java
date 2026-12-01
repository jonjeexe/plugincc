package com.ioscc.lsp;

import android.content.Context;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Tall iOS 16 style vertical slider: white fill rises from the bottom, icon flips colour. */
final class SliderView extends View {
    interface Listener {
        void onChange(float value);
        void onDone(float value);
    }

    private final int icon;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF rf = new RectF();
    private Listener listener;
    private float value;
    private float downY;
    private float downValue;
    private boolean dragging;
    // over-pull rubber band: stretch > 0 elongates along the pull direction and thins the pill
    private float stretch;
    private boolean pullUp;
    private ValueAnimator snap;
    private static final float MAX_STRETCH = 0.16f;

    SliderView(Context c, int icon) {
        super(c);
        this.icon = icon;
    }

    void setListener(Listener l) { listener = l; }
    boolean isDragging() { return dragging; }

    void setValue(float v) {
        if (dragging) return;
        value = Ui.clamp(v, 0f, 1f);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight(), r = w * 0.34f;
        int outer = canvas.save();
        if (stretch != 0f) {
            // anchored on the edge opposite to the pull; needs the parent to not clip its children
            canvas.scale(1f - stretch * 0.5f, 1f + stretch, w / 2f, pullUp ? h : 0f);
        }
        clip.reset();
        rf.set(0, 0, w, h);
        clip.addRoundRect(rf, r, r, Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(clip);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Ui.TILE_BG);
        canvas.drawRect(0, 0, w, h, paint);
        float top = h * (1f - value);
        Icons.draw(canvas, icon, w / 2f, h - w * 0.5f, w * 0.40f, Ui.WHITE);
        paint.setColor(0xF2FFFFFF);
        canvas.drawRect(0, top, w, h, paint);
        int save2 = canvas.save();
        canvas.clipRect(0, top, w, h);
        Icons.draw(canvas, icon, w / 2f, h - w * 0.5f, w * 0.40f, Ui.DARK_ICON);
        canvas.restoreToCount(save2);
        canvas.restoreToCount(save);
        canvas.restoreToCount(outer);
    }

    private void releaseStretch() {
        if (stretch == 0f) return;
        if (snap != null) snap.cancel();
        // spring back; the overshoot squashes the pill briefly (jelly)
        ValueAnimator a = ValueAnimator.ofFloat(stretch, 0f);
        a.setDuration(620);
        a.setInterpolator(new SpringCurve(0.42, 11.0));
        a.addUpdateListener(v -> {
            stretch = (Float) v.getAnimatedValue();
            invalidate();
        });
        snap = a;
        a.start();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                dragging = true;
                if (snap != null) snap.cancel();
                downY = e.getY();
                downValue = value;
                return true;
            case MotionEvent.ACTION_MOVE:
                float raw = downValue + (downY - e.getY()) / Math.max(1, getHeight());
                value = Ui.clamp(raw, 0f, 1f);
                float over = raw - value;
                if (over != 0f) {
                    pullUp = over > 0f;
                    // rubber resistance: grows fast at first, then flattens out
                    stretch = MAX_STRETCH * (1f - 1f / (1f + Math.abs(over) * 5f));
                } else {
                    stretch = 0f;
                }
                invalidate();
                if (listener != null) listener.onChange(value);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                releaseStretch();
                if (listener != null) listener.onDone(value);
                return true;
            default:
                return true;
        }
    }
}
