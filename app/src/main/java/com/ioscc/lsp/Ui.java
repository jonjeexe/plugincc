package com.ioscc.lsp;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.GradientDrawable;

final class Ui {
    private Ui() { }

    static final int TILE_BG = 0x73363640;
    static final int CIRCLE_OFF = 0x8C505058;
    static final int WHITE = 0xFFFFFFFF;
    static final int BLUE = 0xFF0A84FF;
    static final int GREEN = 0xFF30D158;
    static final int ORANGE = 0xFFFF9F0A;
    static final int RED = 0xFFFF453A;
    static final int PURPLE = 0xFF5E5CE6;
    static final int DARK_ICON = 0xFF2C2C2E;
    static final int SUB = 0xB3FFFFFF;

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    static int statusBarHeight(Context c) {
        try {
            Resources r = Resources.getSystem();
            int id = r.getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) return r.getDimensionPixelSize(id);
        } catch (Throwable ignored) { }
        return dp(c, 28);
    }

    static int blend(int a, int b, float t) {
        int aa = (a >>> 24), ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int ba = (b >>> 24), br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return ((int) (aa + (ba - aa) * t) << 24) | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    /** Rubber-band: 1:1 up to 1, then resists and saturates at about 1.07. */
    static float rubber(float r) {
        if (r <= 0f) return 0f;
        if (r <= 1f) return r;
        return 1f + 0.07f * (1f - 1f / (1f + (r - 1f) * 3f));
    }

    static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
