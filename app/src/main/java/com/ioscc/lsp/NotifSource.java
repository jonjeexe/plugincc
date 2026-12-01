package com.ioscc.lsp;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Feeds the custom notification panel. Piggybacks on SystemUI's own NotificationListener
 * (already bound with full listener rights), so no extra permission or access grant is needed.
 */
final class NotifSource {
    interface Listener { void onChanged(List<StatusBarNotification> list); }

    private static volatile NotificationListenerService svc;
    private static volatile List<StatusBarNotification> cur = Collections.emptyList();
    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Handler bg;
    private static volatile ClassLoader loader;
    /** keys dismissed locally -> time, so a refresh racing the cancel does not bring them back for a moment. */
    private static final java.util.concurrent.ConcurrentHashMap<String, Long> pending =
            new java.util.concurrent.ConcurrentHashMap<>();

    private NotifSource() { }

    static void hook(ClassLoader cl) {
        loader = cl;
        Class<?> c = XposedHelpers.findClass("com.android.systemui.statusbar.NotificationListener", cl);
        XC_MethodHook h = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.thisObject instanceof NotificationListenerService) {
                    svc = (NotificationListenerService) p.thisObject;
                    refresh();
                }
            }
        };
        int n = 0;
        for (String m : new String[]{"onNotificationPosted", "onNotificationRemoved",
                "onNotificationRankingUpdate", "onListenerConnected"}) {
            try {
                n += XposedBridge.hookAllMethods(c, m, h).size();
            } catch (Throwable ignored) { }
        }
        if (n == 0) XposedBridge.log("[IosCC] no NotificationListener hook point found");
    }

    static List<StatusBarNotification> current() { return cur; }

    static void addListener(Listener l) { listeners.addIfAbsent(l); }
    static void removeListener(Listener l) { listeners.remove(l); }

    private static synchronized Handler bg() {
        if (bg == null) {
            HandlerThread t = new HandlerThread("IosCC-notifs");
            t.start();
            bg = new Handler(t.getLooper());
        }
        return bg;
    }

    /** The hooked listener, or SystemUI's own instance if no callback has fired yet (empty panel until the first event). */
    private static NotificationListenerService service() {
        NotificationListenerService s = svc;
        if (s != null) return s;
        try {
            ClassLoader cl = loader;
            if (cl == null) return null;
            Class<?> dep = XposedHelpers.findClass("com.android.systemui.Dependency", cl);
            Class<?> nl = XposedHelpers.findClass("com.android.systemui.statusbar.NotificationListener", cl);
            Object o = XposedHelpers.callStaticMethod(dep, "get", nl);
            if (o instanceof NotificationListenerService) {
                svc = (NotificationListenerService) o;
                return svc;
            }
        } catch (Throwable t) {
            XposedBridge.log("[IosCC] listener lookup failed: " + t);
        }
        return null;
    }

    /** 0 = call (always on top), 1 = normal, 2 = ongoing / foreground service (below the rest). */
    static int rank(StatusBarNotification s) {
        android.app.Notification n = s.getNotification();
        String tpl = n.extras == null ? null : n.extras.getString(android.app.Notification.EXTRA_TEMPLATE);
        if (android.app.Notification.CATEGORY_CALL.equals(n.category)
                || (tpl != null && tpl.contains("CallStyle"))) return 0;
        if ((n.flags & (android.app.Notification.FLAG_FOREGROUND_SERVICE
                | android.app.Notification.FLAG_ONGOING_EVENT)) != 0) return 2;
        return 1;
    }

    private static final Runnable LOAD = () -> {
        try {
            NotificationListenerService s = service();
            if (s == null) return;
            StatusBarNotification[] arr = s.getActiveNotifications();
            long now = android.os.SystemClock.uptimeMillis();
            ArrayList<StatusBarNotification> l = new ArrayList<>();
            if (arr != null) {
                for (StatusBarNotification sbn : arr) {
                    Long t = pending.get(sbn.getKey());
                    if (t != null) {
                        if (now - t < 2000) continue;
                        pending.remove(sbn.getKey());
                    }
                    l.add(sbn);
                }
            }
            Collections.sort(l, new Comparator<StatusBarNotification>() {
                @Override public int compare(StatusBarNotification a, StatusBarNotification b) {
                    int ra = rank(a), rb = rank(b);
                    if (ra != rb) return Integer.compare(ra, rb);
                    return Long.compare(b.getPostTime(), a.getPostTime());
                }
            });
            cur = l;
            main.post(NotifSource::fire);
        } catch (Throwable t) {
            XposedBridge.log("[IosCC] notif load failed: " + t);
        }
    };

    /** Reloads the active notification list (debounced, off the main thread). */
    static void refresh() {
        Handler h = bg();
        h.removeCallbacks(LOAD);
        h.postDelayed(LOAD, 40);
    }

    private static void fire() {
        List<StatusBarNotification> l = cur;
        for (Listener x : listeners) x.onChanged(l);
    }

    private static void dropLocal(List<String> keys) {
        long now = android.os.SystemClock.uptimeMillis();
        for (String k : keys) pending.put(k, now);
        ArrayList<StatusBarNotification> l = new ArrayList<>();
        for (StatusBarNotification s : cur) if (!keys.contains(s.getKey())) l.add(s);
        cur = l;
        fire();
    }

    static void dismiss(String key) {
        dismissAll(Collections.singletonList(key));
    }

    static void dismissAll(final List<String> keys) {
        dropLocal(keys);
        bg().post(() -> {
            NotificationListenerService s = service();
            if (s == null) return;
            for (String k : keys) {
                try {
                    s.cancelNotification(k);
                } catch (Throwable t) {
                    XposedBridge.log("[IosCC] cancel failed: " + t);
                }
            }
        });
    }
}
