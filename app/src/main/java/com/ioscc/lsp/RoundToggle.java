package com.ioscc.lsp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

/** iOS style toggle: round (connectivity), squircle (1x1 tile) or wide pill (icon + label). */
final class RoundToggle extends View {
    static final int CIRCLE = 0, SQUIRCLE = 1, PILL = 2;

    private final int icon, shape, activeBg, activeFg;
    private final String label;
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private boolean active;
    private float t;
    private ValueAnimator anim;

    RoundToggle(Context c, int icon, int shape, int activeBg, int activeFg, String label) {
        super(c);
        this.icon = icon;
        this.shape = shape;
        this.activeBg = activeBg;
        this.activeFg = activeFg;
        this.label = label == null ? "" : label;
        tp.setColor(Ui.WHITE);
        tp.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setClickable(true);
    }

    boolean isActive() { return active; }

    void setActive(boolean a, boolean animate) {
        if (a == active && anim == null) return;
        active = a;
        if (anim != null) anim.cancel();
        if (!animate) {
            t = a ? 1f : 0f;
            anim = null;
            invalidate();
            return;
        }
        ValueAnimator va = ValueAnimator.ofFloat(t, a ? 1f : 0f);
        va.setDuration(160);
        va.addUpdateListener(v -> {
            t = (Float) v.getAnimatedValue();
            invalidate();
        });
        va.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (anim == va) anim = null;
            }
        });
        anim = va;
        va.start();
    }

    /** Draws a one or two line label vertically centred on cy. Shared with the tile editor. */
    static void drawLabel(Canvas c, Paint p, String label, float x, float cy, float avail, float h) {
        p.setTextAlign(Paint.Align.LEFT);
        p.setTextSize(h * 0.23f);
        String l1 = label, l2 = null;
        if (p.measureText(label) > avail) {
            int best = -1;
            for (int i = 0; i < label.length(); i++) {
                if (label.charAt(i) == ' ' && (best < 0 || Math.abs(i - label.length() / 2) < Math.abs(best - label.length() / 2))) {
                    best = i;
                }
            }
            if (best > 0) {
                l1 = label.substring(0, best);
                l2 = label.substring(best + 1);
            }
        }
        Paint.FontMetrics fm = p.getFontMetrics();
        float off = (fm.ascent + fm.descent) / 2f;
        float lh = fm.descent - fm.ascent;
        CharSequence a = TextUtils.ellipsize(l1, new android.text.TextPaint(p), avail, TextUtils.TruncateAt.END);
        if (l2 == null) {
            c.drawText(a, 0, a.length(), x, cy - off, p);
        } else {
            CharSequence b = TextUtils.ellipsize(l2, new android.text.TextPaint(p), avail, TextUtils.TruncateAt.END);
            c.drawText(a, 0, a.length(), x, cy - lh / 2f - off, p);
            c.drawText(b, 0, b.length(), x, cy + lh / 2f - off, p);
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (shape == PILL) {
            r.set(0, 0, w, h);
            bg.setColor(Ui.TILE_BG);
            canvas.drawRoundRect(r, h * 0.42f, h * 0.42f, bg);
            float d = h * 0.56f, cx = h * 0.5f, cy = h / 2f;
            bg.setColor(Ui.blend(Ui.CIRCLE_OFF, activeBg, t));
            canvas.drawCircle(cx, cy, d / 2f, bg);
            Icons.draw(canvas, icon, cx, cy, d * 0.62f, Ui.blend(Ui.WHITE, activeFg, t));
            float tx = cx + d / 2f + h * 0.16f;
            drawLabel(canvas, tp, label, tx, cy, w - tx - h * 0.16f, h);
            return;
        }
        if (shape == SQUIRCLE) {
            bg.setColor(Ui.blend(Ui.TILE_BG, activeBg, t));
            r.set(0, 0, w, h);
            canvas.drawRoundRect(r, Math.min(w, h) * 0.42f, Math.min(w, h) * 0.42f, bg);
        } else {
            bg.setColor(Ui.blend(Ui.CIRCLE_OFF, activeBg, t));
            canvas.drawCircle(w / 2f, h / 2f, Math.min(w, h) / 2f, bg);
        }
        Icons.draw(canvas, icon, w / 2f, h / 2f, Math.min(w, h) * 0.46f, Ui.blend(Ui.WHITE, activeFg, t));
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                animate().scaleX(0.94f).scaleY(0.94f).setDuration(90).start();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                break;
            default:
                break;
        }
        return super.onTouchEvent(e);
    }
}
