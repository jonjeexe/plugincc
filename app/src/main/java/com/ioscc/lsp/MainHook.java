package com.ioscc.lsp;

import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import java.lang.reflect.Method;
import java.util.Set;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Entry point. Hooks SystemUI (Android 13 and Android 14 AOSP layouts):
 *  - right side of the status bar / lockscreen top edge opens our own iOS-style Control Center window
 *  - left side opens our own notification panel (NotificationCenter); if disabled, the stock shade
 *    is used with stock Quick Settings removed and a big clock on top
 */
public class MainHook implements IXposedHookLoadPackage {
    private static final String SYSUI = "com.android.systemui";

    static volatile float shadeFraction = 0f;
    static ShadeClockHeader header;
    static Object panelController;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!SYSUI.equals(lp.packageName)) return;
        final ClassLoader cl = lp.classLoader;
        step("app", () -> hookApplication(cl));
        step("statusbar", () -> hookStatusBar(cl));
        step("keyguard", () -> hookKeyguardTouch(cl));
        step("collapse", () -> hookCollapse(cl));
        step("overview", () -> hookOverviewProxy(cl));
        step("expansion", () -> hookExpansion(cl));
                step("shade", () -> hookShade(cl));
        step("tilehost", () -> hookTileHost(cl));
        step("notifs", () -> NotifSource.hook(cl));
    }

    private interface Block { void run() throws Throwable; }

    private static void step(String name, Block b) {
        try {
            b.run();
        } catch (Throwable t) {
            XposedBridge.log("[IosCC] hook '" + name + "' failed: " + t);
        }
    }


    // ------------------------------------------------------------------ compat helpers (A13 + A14)
    /** First class that exists in this SystemUI build, or null. */
    private static Class<?> firstClass(ClassLoader cl, String... names) {
        for (String n : names) {
            try {
                return Class.forName(n, false, cl);
            } catch (Throwable ignored) { }
        }
        return null;
    }

    private static Class<?> needClass(ClassLoader cl, String... names) {
        Class<?> c = firstClass(cl, names);
        if (c == null) throw new IllegalStateException("class not found: " + names[0]);
        return c;
    }

    /** Hooks every overload of {@code method}; returns how many were hooked (0 if the method does not exist). */
    private static int hookAll(Class<?> c, String method, XC_MethodHook h) {
        if (c == null) return 0;
        try {
            Set<?> s = XposedBridge.hookAllMethods(c, method, h);
            return s == null ? 0 : s.size();
        } catch (Throwable t) {
            return 0;
        }
    }

    /** Returns {@code v} as int or float, matching the hooked method's return type (differs A13 vs A14). */
    private static Object coerce(XC_MethodHook.MethodHookParam p, float v) {
        Class<?> rt = (p.method instanceof Method) ? ((Method) p.method).getReturnType() : float.class;
        if (rt == int.class || rt == Integer.class) {
            return Integer.valueOf(Math.round(v));
        }
        return Float.valueOf(v);
    }

    // ------------------------------------------------------------------ init
    private static void hookApplication(ClassLoader cl) {
        Class<?> app = XposedHelpers.findClass("com.android.systemui.SystemUIApplication", cl);
        XposedBridge.hookAllMethods(app, "onCreate", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    Prefs.reload();
                    ControlCenter.init((Context) p.thisObject);
                    NotificationCenter.init((Context) p.thisObject);
                } catch (Throwable t) {
                    XposedBridge.log(t);
                }
            }
        });
    }

        private static void hookTileHost(ClassLoader cl) {
        Class<?> h = XposedHelpers.findClass("com.android.systemui.qs.QSTileHost", cl);
        XposedBridge.hookAllMethods(h, "onTuningChanged", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                SystemTiles.host = p.thisObject;
            }
        });
    }

    // ------------------------------------------------------------------ gestures
    // ------------------------------------------------------------------ gestures
    /** Right side -> Control Center, left side -> custom Notification Center. */
    private static PullPanel pick(float rawX) {
        ControlCenter cc = ControlCenter.get();
        if (cc != null && cc.canClaim(rawX)) return cc;
        NotificationCenter nc = NotificationCenter.get();
        if (nc != null && nc.canClaim(rawX)) return nc;
        return null;
    }

    /** True while our Control Center or Notification Center window is on screen. */
    private static boolean customPanelShowing() {
        ControlCenter cc = ControlCenter.get();
        NotificationCenter nc = NotificationCenter.get();
        return (cc != null && cc.isShowing()) || (nc != null && nc.isShowing());
    }

    /** Claims a gesture that starts on the (collapsed) status bar. */
    private static final class ClaimHook extends XC_MethodHook {
        private PullPanel target;
        private boolean block;
        private final ClassLoader cl;

        ClaimHook(ClassLoader cl) { this.cl = cl; }

        @Override protected void beforeHookedMethod(MethodHookParam p) {
            try {
                MotionEvent e = (MotionEvent) p.args[0];
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) StatusSnap.remember(p.thisObject);
                if (a == MotionEvent.ACTION_DOWN) block = customPanelShowing();
                if (block) {
                    // one of our panels is open: do not let the stock shade open underneath it
                    if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) block = false;
                    p.setResult(true);
                    return;
                }
                if (a == MotionEvent.ACTION_DOWN && target == null
                        && shadeFraction == 0f && panelsEnabled(cl)) {
                    target = pick(e.getRawX());
                }
                if (target != null) {
                    target.onExternalTouch(e);
                    if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) target = null;
                    p.setResult(true);
                }
            } catch (Throwable t) {
                target = null;
                XposedBridge.log(t);
            }
        }
    }

    private static void hookStatusBar(ClassLoader cl) {
        Class<?> bar = XposedHelpers.findClass("com.android.systemui.statusbar.phone.PhoneStatusBarView", cl);
        ClaimHook hook = new ClaimHook(cl);
        XposedBridge.hookAllMethods(bar, "onInterceptTouchEvent", hook);
        XposedBridge.hookAllMethods(bar, "onTouchEvent", hook);
    }

    /** On the lockscreen the status bar view is not used, the shade window gets the touches. */
    private static void hookKeyguardTouch(ClassLoader cl) {
        // A13 / A14: com.android.systemui.shade ; older: statusbar.phone
        Class<?> win = needClass(cl,
                "com.android.systemui.shade.NotificationShadeWindowView",
                "com.android.systemui.statusbar.phone.NotificationShadeWindowView");
        hookAll(win, "dispatchTouchEvent", new XC_MethodHook() {
            private PullPanel target;
            private boolean block;

            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    ControlCenter cc = ControlCenter.get();
                    if (cc == null) return;
                    MotionEvent e = (MotionEvent) p.args[0];
                    int a = e.getActionMasked();
                    if (a == MotionEvent.ACTION_DOWN) {
                        StatusSnap.remember(p.thisObject);
                        target = null;
                        block = customPanelShowing() && cc.isKeyguardLocked()
                                && e.getRawY() <= cc.statusBarHeight() * 1.6f;
                    }
                    if (block) {
                        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) block = false;
                        p.setResult(true);
                        return;
                    }
                    if (a == MotionEvent.ACTION_DOWN) {
                        if (shadeFraction == 0f && cc.isKeyguardLocked()
                                && e.getRawY() <= cc.statusBarHeight() * 1.6f) {
                            target = pick(e.getRawX());
                        }
                    }
                    if (target != null) {
                        target.onExternalTouch(e);
                        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) target = null;
                        p.setResult(true);
                    }
                } catch (Throwable t) {
                    target = null;
                    XposedBridge.log(t);
                }
            }
        });
    }

    private static Object commandQueue;

    private static boolean panelsEnabled(ClassLoader cl) {
        try {
            if (commandQueue == null) {
                Class<?> dep = XposedHelpers.findClass("com.android.systemui.Dependency", cl);
                Class<?> cq = XposedHelpers.findClass("com.android.systemui.statusbar.CommandQueue", cl);
                commandQueue = XposedHelpers.callStaticMethod(dep, "get", cq);
            }
            return (Boolean) XposedHelpers.callMethod(commandQueue, "panelsEnabled");
        } catch (Throwable t) {
            return true;
        }
    }

    /** Home / back / "collapse panels" requests from system_server also close the Control Center. */
    private static void hookCollapse(ClassLoader cl) {
        Class<?> cq = XposedHelpers.findClass("com.android.systemui.statusbar.CommandQueue", cl);
        XposedBridge.hookAllMethods(cq, "animateCollapsePanels", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                ControlCenter cc = ControlCenter.get();
                if (cc != null && cc.isShowing()) cc.closeNow();
                NotificationCenter nc = NotificationCenter.get();
                if (nc != null && nc.isShowing()) nc.closeNow();
            }
        });
    }

    // ------------------------------------------------------------------ home-screen swipe down (launcher -> SystemUI)
    /** Launcher swipe-down on the home screen calls expand/toggleNotificationPanel; open our Control Center instead. */
    private static void hookOverviewProxy(ClassLoader cl) {
        Class<?> ops = XposedHelpers.findClass("com.android.systemui.recents.OverviewProxyService", cl);
        XC_MethodHook h = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    final ControlCenter cc = ControlCenter.get();
                    Prefs.reload();
                    if (cc == null || !Prefs.ccEnabled()) return; // fall back to stock panel
                    p.setResult(null);
                    new Handler(Looper.getMainLooper()).post(() -> {
                        try {
                            if (cc.isShowing()) {
                                cc.closeNow();
                            } else {
                                XposedHelpers.callMethod(cc, "attach");
                                XposedHelpers.callMethod(cc, "animateTo", 1f);
                            }
                        } catch (Throwable t) {
                            XposedBridge.log(t);
                        }
                    });
                } catch (Throwable t) {
                    XposedBridge.log(t);
                }
            }
        };
        int n = 0;
        // the proxy binder is an anonymous inner class (OverviewProxyService$1, $2, ...)
        for (int i = 1; i <= 8; i++) {
            Class<?> c = firstClass(cl, ops.getName() + "$" + i);
            n += hookAll(c, "expandNotificationPanel", h);
            n += hookAll(c, "toggleNotificationPanel", h);
        }
        if (n == 0) XposedBridge.log("[IosCC] no overview proxy hook point found");
    }

    // ------------------------------------------------------------------ shade (notifications only + clock)
    private static void hookExpansion(ClassLoader cl) {
        // A14 + A13 QPR: ShadeExpansionStateManager ; A13 (first release): PanelExpansionStateManager
        Class<?> mgr = needClass(cl,
                "com.android.systemui.shade.ShadeExpansionStateManager",
                "com.android.systemui.statusbar.phone.panelstate.PanelExpansionStateManager");
        int n = hookAll(mgr, "onPanelExpansionChanged", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    if (p.args == null || p.args.length == 0 || !(p.args[0] instanceof Float)) return;
                    float f = (Float) p.args[0];
                    float prev = shadeFraction;
                    shadeFraction = f;
                    if (header != null && Prefs.shadeEnabled()) {
                        header.onExpansion(f);
                        if (prev <= 0f && f > 0f && panelController != null) {
                            XposedHelpers.callMethod(panelController, "positionClockAndNotifications");
                        }
                    }
                } catch (Throwable t) {
                    XposedBridge.log(t);
                }
            }
        });
        if (n == 0) throw new IllegalStateException("onPanelExpansionChanged not found");
    }

    private static void installHeader(XC_MethodHook.MethodHookParam p) {
        try {
            Prefs.reload();
            panelController = p.thisObject;
            View panel = (View) XposedHelpers.getObjectField(p.thisObject, "mView");
            if (panel == null) return;
            if (header == null) header = ShadeClockHeader.install(panel);
            if (header != null) {
                final Object ctl = p.thisObject;
                new Handler(Looper.getMainLooper()).post(() -> {
                    try {
                        XposedHelpers.callMethod(ctl, "positionClockAndNotifications");
                    } catch (Throwable ignored) { }
                });
            }
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    private static void hookShade(ClassLoader cl) {
        Class<?> npvc = needClass(cl, "com.android.systemui.shade.NotificationPanelViewController",
                "com.android.systemui.statusbar.phone.NotificationPanelViewController");

        // 1) add the clock header once the notification panel view exists.
        //    A14 inflates via onFinishInflate; on A13 it may only fire via onInit / onViewAttached.
        //    installHeader() is idempotent, so hooking all of them is safe.
        XC_MethodHook inflateHook = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) { installHeader(p); }
        };
        int inflate = hookAll(npvc, "onFinishInflate", inflateHook)
                + hookAll(npvc, "onViewAttached", inflateHook)
                + hookAll(npvc, "onInit", inflateHook);
        if (inflate == 0) XposedBridge.log("[IosCC] no inflate hook point found in NotificationPanelViewController");

        // The QS logic lives in QuickSettingsController on A14, but inside NotificationPanelViewController on A13.
        Class<?> qsc = firstClass(cl, "com.android.systemui.shade.QuickSettingsController");
        Class<?>[] targets = (qsc != null) ? new Class<?>[]{qsc, npvc} : new Class<?>[]{npvc};

        int hooked = 0;
        for (Class<?> t : targets) {
            // 2) notifications start below the clock instead of below Quick Settings
            hooked += hookAll(t, "getUnlockedStackScrollerPadding", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (header != null && Prefs.shadeEnabled()) p.setResult(coerce(p, header.heightPx));
                }
            });
            hooked += hookAll(t, "calculateNotificationsTopPadding", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        if (header == null || !Prefs.shadeEnabled()) return;
                        int barState = 0;
                        try {
                            barState = XposedHelpers.getIntField(p.thisObject, "mBarState");
                        } catch (Throwable ignored) { }
                        if (barState != 1 /* KEYGUARD */) p.setResult(coerce(p, header.heightPx));
                    } catch (Throwable ignored) { }
                }
            });

            // 3) stock Quick Settings can no longer be pulled out of the shade
            XC_MethodHook noExpand = new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (header != null && Prefs.shadeEnabled()) p.setResult(false);
                }
            };
            hooked += hookAll(t, "isExpansionEnabled", noExpand);     // A14
            hooked += hookAll(t, "isQsExpansionEnabled", noExpand);   // A13
        }
        if (hooked == 0) XposedBridge.log("[IosCC] no QS padding/expansion hook point found");

        // 4) hide the stock QS views
        Class<?> qsf = needClass(cl, "com.android.systemui.qs.QSFragment");
        hookAll(qsf, "onViewCreated", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    Prefs.reload();
                    if (Prefs.shadeEnabled()) ((View) p.args[0]).setVisibility(View.GONE);
                } catch (Throwable t) {
                    XposedBridge.log(t);
                }
            }
        });
    }
}
