package com.ioscc.lsp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * Header of the Control Center. The real status bar icons (copied pixel-exact) slide down into the
 * header while the clock fades out; the @jonjeexe label fades in.
 */
final class StatusMorph extends FrameLayout {
    private final ImageView iconsIv, clockIv;
    private final TextView label;
    private final float dx, dy;
    private final int dp4, dp10;

    /** left/right: horizontal extent of the tile grid, so the header lines up with it (portrait + landscape). */
    StatusMorph(Context c, StatusSnap.Part icons, StatusSnap.Part clock, int cyPx, int left, int right) {
        super(c);
        setClickable(false);
        dp4 = Ui.dp(c, 4);
        dp10 = Ui.dp(c, 10);
        float cy = cyPx; // centre line of the header row when fully open (just above the tiles)

        iconsIv = new ImageView(c);
        iconsIv.setImageBitmap(icons.bmp);
        tint(iconsIv, icons.bmp);
        LayoutParams ilp = new LayoutParams(icons.w, icons.h, Gravity.TOP | Gravity.LEFT);
        ilp.leftMargin = icons.x;
        ilp.topMargin = icons.y;
        addView(iconsIv, ilp);
        iconsIv.setPivotX(icons.w);
        iconsIv.setPivotY(icons.h / 2f);
        float x1 = right - Ui.dp(c, 2) - icons.w;
        float y1 = cy - icons.h / 2f;
        dx = x1 - icons.x;
        dy = y1 - icons.y;

        if (clock != null) {
            clockIv = new ImageView(c);
            clockIv.setImageBitmap(clock.bmp);
            tint(clockIv, clock.bmp);
            LayoutParams clp = new LayoutParams(clock.w, clock.h, Gravity.TOP | Gravity.LEFT);
            clp.leftMargin = clock.x;
            clp.topMargin = clock.y;
            addView(clockIv, clp);
        } else {
            clockIv = null;
        }

        label = new TextView(c);
        label.setText("@jonjeexe");
        label.setTextColor(Ui.WHITE);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setSingleLine(true);
        label.setMaxWidth((right - left) / 2 - Ui.dp(c, 30));
        LayoutParams tlp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.LEFT);
        tlp.leftMargin = left + Ui.dp(c, 6);
        tlp.topMargin = Math.round(cy - Ui.dp(c, 10));
        addView(label, tlp);

        setProgress(0f);
    }

    /** Dark status bar icons (light wallpaper) are inverted so they stay visible on the dim background. */
    private static void tint(ImageView iv, Bitmap b) {
        try {
            long sum = 0, n = 0;
            for (int y = 0; y < b.getHeight(); y += 2) {
                for (int x = 0; x < b.getWidth(); x += 2) {
                    int p = b.getPixel(x, y);
                    if ((p >>> 24) < 128) continue;
                    sum += (((p >> 16) & 255) + ((p >> 8) & 255) + (p & 255)) / 3;
                    n++;
                }
            }
            if (n > 0 && sum / n < 110) {
                iv.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(new float[]{
                        -1, 0, 0, 0, 255,
                        0, -1, 0, 0, 255,
                        0, 0, -1, 0, 255,
                        0, 0, 0, 1, 0})));
            }
        } catch (Throwable ignored) { }
    }

    /** Kept for callers; the real status icons already show the battery level. */
    void setStatus(int pct) { }

    /** p: 0 = looks exactly like the real status bar, 1 = Control Center header. */
    void setProgress(float p) {
        float e = Ui.clamp(p, 0f, 1f);
        iconsIv.setTranslationX(dx * e);
        iconsIv.setTranslationY(dy * e);
        iconsIv.setScaleX(1f + 0.1f * e);
        iconsIv.setScaleY(1f + 0.1f * e);
        if (clockIv != null) {
            clockIv.setAlpha(Ui.clamp(1f - e * 3f, 0f, 1f));
            clockIv.setTranslationY(dp4 * e);
        }
        float a = Ui.clamp((e - 0.25f) / 0.75f, 0f, 1f);
        label.setAlpha(a);
        label.setTranslationY(-(1f - e) * dp10);
    }
}
