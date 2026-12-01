package com.ioscc.lsp;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.SparseArray;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

final class SystemTiles {
    static volatile Object host;
    private static Context appCtx;
    private static final Object OWNER = new Object();
    private static final ArrayList<Object> tiles = new ArrayList<>();
    private static final LinkedHashMap<String, Tiles.Def> cache = new LinkedHashMap<>();
    private static final SparseArray<Drawable> drawables = new SparseArray<>();
    private static final Set<String> SKIP = new HashSet<>(Arrays.asList(
            "internet", "wifi", "cell", "bt", "flashlight", "dnd", "alarm", "airplane",
            "rotation", "saver", "cast", "location", "hotspot", "dark"));

    private SystemTiles() { }

    static void append(ArrayList<Tiles.Def> out, Context c) {
        try {
            Object h = host;
            if (h == null) return;
            if (cache.isEmpty()) build(h, c);
            HashSet<String> have = new HashSet<>();
            for (Tiles.Def d : out) have.add(d.id);
            for (Tiles.Def d : cache.values()) if (!have.contains(d.id)) out.add(d);
        } catch (Throwable e) {
            XposedBridge.log(e);
        }
    }

    private static void build(Object h, Context c) {
        appCtx = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        int rid = c.getResources().getIdentifier("quick_settings_tiles_stock", "string", "com.android.systemui");
        if (rid == 0) return;
        for (String spec : c.getString(rid).trim().split("\\s*,\\s*")) {
            if (spec.isEmpty() || spec.startsWith("custom(") || SKIP.contains(spec)) continue;
            Object t = XposedHelpers.callMethod(h, "createTile", spec);
            if (t == null) continue;
            if (!(Boolean) XposedHelpers.callMethod(t, "isAvailable")) {
                XposedHelpers.callMethod(t, "destroy");
                continue;
            }
            int idx = tiles.size();
            tiles.add(t);
            XposedHelpers.callMethod(t, "setListening", OWNER, true);
            XposedHelpers.callMethod(t, "refreshState");
            CharSequence label = (CharSequence) XposedHelpers.callMethod(t, "getTileLabel");
            Tiles.Def d = new Tiles.Def("sys:" + spec, String.valueOf(label), 1000 + idx, Ui.BLUE, Ui.WHITE);
            d.toggle(() -> XposedHelpers.getIntField(XposedHelpers.callMethod(t, "getState"), "state") == 2,
                    on -> XposedHelpers.callMethod(t, "click", (Object) null));
            cache.put(spec, d);
        }
    }

    /** Real SystemUI icon for a system tile, or null until its state has loaded. */
    static Drawable icon(int id) {
        try {
            Drawable cached = drawables.get(id);
            if (cached != null) return cached;
            Object t = tiles.get(id - 1000);
            Object st = XposedHelpers.callMethod(t, "getState");
            Object ic = XposedHelpers.getObjectField(st, "icon");
            if (ic == null) { XposedHelpers.callMethod(t, "refreshState"); return null; }
            Drawable d = (Drawable) XposedHelpers.callMethod(ic, "getDrawable", appCtx);
            if (d == null) return null;
            d = d.mutate();
            drawables.put(id, d);
            XposedHelpers.callMethod(t, "setListening", OWNER, false);
            return d;
        } catch (Throwable e) {
            return null;
        }
    }
    }
