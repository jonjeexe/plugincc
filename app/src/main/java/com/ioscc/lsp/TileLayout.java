package com.ioscc.lsp;

import android.content.Context;
import android.provider.Settings;
import android.text.TextUtils;

import de.robv.android.xposed.XposedBridge;

/**
 * Which tile sits in which of the 7 customisable slots.
 * 0,1 = small tiles (middle left), 2 = wide pill, 3..6 = bottom row.
 * Stored in Settings.Secure because SystemUI (which owns the editor) cannot write the module's prefs file.
 */
final class TileLayout {
    static final int SLOTS = 11;
    static final String[] DEFAULT = {"rotation", "mirror", "dnd", "torch", "timer", "calc", "camera", "", "", "", ""};
    private static final String KEY = "ioscc_tiles";
    private static String[] cache;

    private TileLayout() { }

    static synchronized String[] load(Context c) {
        if (cache == null) {
            String[] r = null;
            try {
                String s = Settings.Secure.getString(c.getContentResolver(), KEY);
                if (s != null) {
                    String[] p = s.split(",", -1);
                    if (p.length == SLOTS) {
                        r = p;
                    } else if (p.length < SLOTS) {
                        r = new String[SLOTS];
                        for (int i = 0; i < SLOTS; i++) r[i] = i < p.length ? p[i] : "";
                    }
                }
            } catch (Throwable ignored) { }
            cache = r != null ? r : DEFAULT.clone();
        }
        return cache.clone();
    }

    static synchronized void save(Context c, String[] slots) {
        cache = slots.clone();
        try {
            Settings.Secure.putString(c.getContentResolver(), KEY, TextUtils.join(",", slots));
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }
        }
