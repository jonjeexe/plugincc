package com.ioscc.lsp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.ArrayList;

import de.robv.android.xposed.XposedBridge;

/**
 * Pixel-exact copies of the REAL status bar parts (clock, system icons + battery).
 * SystemUI's status bar window is only as tall as the bar, so the real views can't slide down
 * into the Control Center; instead we copy them and animate the copy while the original is hidden.
 */
final class StatusSnap {
    private static final ArrayList<WeakReference<View>> roots = new ArrayList<>();

    private StatusSnap() { }

    static final class Part {
        Bitmap bmp;
        int x, y, w, h;
        View src;
        float srcAlpha = 1f;
    }

    /** Called from the touch hooks with the status bar view / shade window view. */
    static synchronized void remember(Object o) {
        if (!(o instanceof View)) return;
        for (WeakReference<View> r : roots) if (r.get() == o) return;
        roots.add(new WeakReference<>((View) o));
        if (roots.size() > 4) roots.remove(0);
    }

    /** First visible view among {@code ids} (resource names in SystemUI), copied to a bitmap; null if none. */
    static synchronized Part capture(Context c, String... ids) {
        int maxH = Math.round(Ui.statusBarHeight(c) * 1.6f);
        for (WeakReference<View> r : roots) {
            View root = r.get();
            if (root == null) continue;
            for (String id : ids) {
                try {
                    int rid = c.getResources().getIdentifier(id, "id", c.getPackageName());
                    if (rid == 0) continue;
                    View v = root.findViewById(rid);
                    if (v == null || !v.isShown() || v.getWidth() <= 0 || v.getHeight() <= 0
                            || v.getHeight() > maxH || v.getAlpha() < 0.05f) continue;
                    Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
                    v.draw(new Canvas(b));
                    int[] loc = new int[2];
                    v.getLocationOnScreen(loc);
                    Part p = new Part();
                    p.bmp = b;
                    p.x = loc[0];
                    p.y = loc[1];
                    p.w = v.getWidth();
                    p.h = v.getHeight();
                    p.src = v;
                    p.srcAlpha = v.getAlpha();
                    return p;
                } catch (Throwable t) {
                    XposedBridge.log("[IosCC] status snapshot '" + id + "' failed: " + t);
                }
            }
        }
        return null;
    }

    static void hide(Part p) {
        if (p != null && p.src != null) p.src.setAlpha(0f);
    }

    static void restore(Part p) {
        if (p != null && p.src != null) p.src.setAlpha(p.srcAlpha);
    }
}
