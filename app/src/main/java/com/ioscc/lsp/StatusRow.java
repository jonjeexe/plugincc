package com.ioscc.lsp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** Minimal white status icons, top right: cellular bars, Wi-Fi, battery percentage + glyph. */
final class StatusRow extends View {
    private int cell, pct = -1;
    private boolean wifiOn, wifiUp, charging;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    StatusRow(Context c) {
        super(c);
        setClickable(false);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    }

    void set(int cell, boolean wifiOn, boolean wifiUp, int pct, boolean charging) {
        if (cell == this.cell && wifiOn == this.wifiOn && wifiUp == this.wifiUp
                && pct == this.pct && charging == this.charging) return;
        this.cell = cell;
        this.wifiOn = wifiOn;
        this.wifiUp = wifiUp;
        this.pct = pct;
        this.charging = charging;
        invalidate();
    }

    @Override protected void onDraw(Canvas cv) {
        Context c = getContext();
                float h = getHeight(), cy = h - Ui.dp(c, 20);
                    float x = getWidth() - Ui.dp(c, 36);

        // left side label
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.WHITE);
        p.setAlpha(255);
        p.setTextSize(Ui.dp(c, 13));
        p.setTextAlign(Paint.Align.LEFT);
        Paint.FontMetrics lf = p.getFontMetrics();
                cv.drawText("TG @Jonjeexe", Ui.dp(c, 36), cy - (lf.ascent + lf.descent) / 2f, p);

        // battery glyph
        float capW = Ui.dp(c, 2), bw = Ui.dp(c, 23), bh = Ui.dp(c, 11);
        p.setColor(Ui.WHITE);
        p.setStyle(Paint.Style.FILL);
        p.setAlpha(110);
        r.set(x - capW, cy - bh * 0.22f, x, cy + bh * 0.22f);
        cv.drawRoundRect(r, capW / 2f, capW / 2f, p);
        float bodyR = x - capW - Ui.dp(c, 1);
        r.set(bodyR - bw, cy - bh / 2f, bodyR, cy + bh / 2f);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Ui.dp(c, 1));
        cv.drawRoundRect(r, bh * 0.32f, bh * 0.32f, p);
        if (pct >= 0) {
            float in = Ui.dp(c, 1.8f);
            float fw = Math.max(in, (bw - 2 * in) * Math.min(100, pct) / 100f);
            p.setStyle(Paint.Style.FILL);
            p.setAlpha(255);
            r.set(bodyR - bw + in, cy - bh / 2f + in, bodyR - bw + in + fw, cy + bh / 2f - in);
            cv.drawRoundRect(r, bh * 0.2f, bh * 0.2f, p);
        }
        float left = bodyR - bw - Ui.dp(c, 6);

        // battery percentage
        if (pct >= 0) {
            p.setStyle(Paint.Style.FILL);
            p.setAlpha(255);
            p.setTextSize(Ui.dp(c, 13));
            p.setTextAlign(Paint.Align.RIGHT);
            String s = pct + "%";
            Paint.FontMetrics fm = p.getFontMetrics();
            cv.drawText(s, left, cy - (fm.ascent + fm.descent) / 2f, p);
            left -= p.measureText(s) + Ui.dp(c, 8);
        }

        // Wi-Fi
        if (wifiOn) {
            float sz = Ui.dp(c, 17);
            Icons.draw(cv, Icons.WIFI, left - sz / 2f, cy, sz, wifiUp ? Ui.WHITE : 0x70FFFFFF);
            left -= sz + Ui.dp(c, 8);
        }

        // cellular bars
        float bwid = Ui.dp(c, 3), gap = Ui.dp(c, 1.6f);
        float[] hs = {4.5f, 7f, 9.5f, 12f};
        float bx = left - (4 * bwid + 3 * gap);
        float base = cy + Ui.dp(c, 6);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 4; i++) {
            p.setColor(Ui.WHITE);
            p.setAlpha(i < cell ? 255 : 90);
            r.set(bx + i * (bwid + gap), base - Ui.dp(c, hs[i]), bx + i * (bwid + gap) + bwid, base);
            cv.drawRoundRect(r, bwid / 3f, bwid / 3f, p);
        }
    }
}
