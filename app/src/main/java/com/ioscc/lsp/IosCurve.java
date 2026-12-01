package com.ioscc.lsp;

/**
 * Port of the reference IosRecentsMath: natural cubic splines sampled at x = 0..5.
 * Card position d = 3 + (offset from the front card); d = 3 is the front card, d < 3 is the pile on the left.
 * Only the channels the stack needs are kept (reference indices: 0 = x, 2 = alpha, 3 = scale).
 */
final class IosCurve {
    static final int X = 0, ALPHA = 1, SCALE = 2;

    // reference rows 0, 2 and 3 (values / 100)
    private static final double[][] Y = {
            {-0.20, -0.20, -0.15, 0.00, 0.50, 1.25},
            {0.05, 0.80, 1.10, 1.20, 1.30, 1.40},
            {1.12, 1.14, 1.16, 1.18, 1.20, 1.22},
    };
    private static final IosCurve[] CURVES = {new IosCurve(Y[0]), new IosCurve(Y[1]), new IosCurve(Y[2])};

    private final double[] a, b, c, d;

    private IosCurve(double[] y) {
        int n = y.length, m = n - 1;
        a = y.clone();
        b = new double[m];
        c = new double[n];
        d = new double[m];
        double[] h = new double[m];
        for (int i = 0; i < m; i++) h[i] = 1.0;
        double[] alpha = new double[n];
        for (int i = 1; i < m; i++) alpha[i] = 3.0 * (a[i + 1] - a[i]) - 3.0 * (a[i] - a[i - 1]);
        double[] l = new double[n], mu = new double[n], z = new double[n];
        l[0] = 1;
        for (int i = 1; i < m; i++) {
            l[i] = 2.0 * 2.0 - h[i - 1] * mu[i - 1];
            mu[i] = h[i] / l[i];
            z[i] = (alpha[i] - h[i - 1] * z[i - 1]) / l[i];
        }
        l[m] = 1;
        for (int j = m - 1; j >= 0; j--) {
            c[j] = z[j] - mu[j] * c[j + 1];
            b[j] = (a[j + 1] - a[j]) / h[j] - h[j] * (c[j + 1] + 2 * c[j]) / 3.0;
            d[j] = (c[j + 1] - c[j]) / (3.0 * h[j]);
        }
    }

    private double at(double x) {
        x = Math.max(0.0, Math.min(5.0, x));
        int i = Math.min((int) Math.floor(x), 4);
        double t = x - i;
        return a[i] + b[i] * t + c[i] * t * t + d[i] * t * t * t;
    }

    static double value(int channel, double pos) {
        return CURVES[channel].at(pos);
    }

    /** Horizontal offset of a card as a fraction of the card width, relative to the front card. */
    static float x(double pos) {
        return (float) (value(X, pos) - value(X, 3.0));
    }

    static float alpha(double pos) {
        return (float) Math.max(0.0, Math.min(1.0, value(ALPHA, pos)));
    }

    static float scale(double pos) {
        return (float) (value(SCALE, pos) / value(SCALE, 3.0));
    }
}
