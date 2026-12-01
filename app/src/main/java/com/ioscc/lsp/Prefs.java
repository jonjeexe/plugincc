package com.ioscc.lsp;

import de.robv.android.xposed.XSharedPreferences;

/** Read side (SystemUI process). The settings app writes the same keys. */
final class Prefs {
    static final String PKG = "com.ioscc.lsp";
    static final String FILE = "cc_prefs";
    static final String K_CC = "cc_enabled";
    static final String K_SHADE = "shade_enabled";
    static final String K_NC = "nc_enabled";
    static final String K_SPLIT = "split_pct";
    static final String K_BLUR = "blur_dp";

    private static XSharedPreferences xp;

    private Prefs() { }

    static synchronized void reload() {
        try {
            if (xp == null) {
                xp = new XSharedPreferences(PKG, FILE);
                xp.makeWorldReadable();
            } else if (xp.hasFileChanged()) {
                xp.reload();
            }
        } catch (Throwable ignored) { }
    }

    static boolean ccEnabled() { return xp == null || xp.getBoolean(K_CC, true); }
    static boolean ncEnabled() { return xp == null || xp.getBoolean(K_NC, true); }
    static boolean shadeEnabled() { return xp == null || xp.getBoolean(K_SHADE, true); }
    static int splitPct() { return xp == null ? 50 : xp.getInt(K_SPLIT, 50); }
    static int blurDp() { return xp == null ? 40 : xp.getInt(K_BLUR, 40); }
}
