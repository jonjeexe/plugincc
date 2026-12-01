package com.ioscc.lsp;

import android.content.Context;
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
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                dragging = true;
                downY = e.getY();
                downValue = value;
                return true;
            case MotionEvent.ACTION_MOVE:
                value = Ui.clamp(downValue + (downY - e.getY()) / Math.max(1, getHeight()), 0f, 1f);
                invalidate();
                if (listener != null) listener.onChange(value);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                if (listener != null) listener.onDone(value);
                return true;
            default:
                return true;
        }
    }
}
