package com.ioscc.lsp;

import android.animation.TimeInterpolator;

/** Underdamped spring as a TimeInterpolator: 0 -> overshoots 1 -> settles at exactly 1. */
final class SpringCurve implements TimeInterpolator {
    private final double zeta, w0, wd;

    SpringCurve(double dampingRatio, double frequency) {
        zeta = dampingRatio;
        w0 = frequency;
        wd = w0 * Math.sqrt(1.0 - zeta * zeta);
    }

    static SpringCurve ios() { return new SpringCurve(0.72, 9.0); }

    @Override public float getInterpolation(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        double e = Math.exp(-zeta * w0 * t);
        return (float) (1.0 - e * (Math.cos(wd * t) + (zeta * w0 / wd) * Math.sin(wd * t)));
    }
}
