package com.ioscc.lsp;

import android.animation.TimeInterpolator;

/**
 * Underdamped spring (iOS style) as a TimeInterpolator, no extra dependency.
 * Output starts at 0, overshoots 1 slightly, then settles exactly at 1.
 */
final class SpringCurve implements TimeInterpolator {
    private final double zeta;   // damping ratio: 0.7 = soft bounce, 1.0 = no bounce
    private final double w0;     // natural frequency over the normalized 0..1 time
    private final double wd;

    SpringCurve(double dampingRatio, double frequency) {
        zeta = dampingRatio;
        w0 = frequency;
        wd = w0 * Math.sqrt(1.0 - zeta * zeta);
    }

    /** iOS Control Center like: small overshoot, quick settle. */
    static SpringCurve ios() {
        return new SpringCurve(0.72, 9.0);
    }

    @Override public float getInterpolation(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        double e = Math.exp(-zeta * w0 * t);
        double v = 1.0 - e * (Math.cos(wd * t) + (zeta * w0 / wd) * Math.sin(wd * t));
        return (float) v;
    }
}
