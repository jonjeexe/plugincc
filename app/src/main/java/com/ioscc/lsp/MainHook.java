package com.ioscc.lsp;

import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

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
        step("expand", () -> hookExpandRequests(cl));
        step("shadeblock", () -> hookShadeEntryPoints(cl));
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

    /** True while we replay a CANCEL into the stock window, so our own hook ignores it. */
    private static volatile boolean injecting;

    /**
     * On the lockscreen the status bar view is not used, the shade window gets the touches.
     * Top edge: claimed at once. Anywhere else: a downward swipe is claimed as soon as it is recognised,
     * the stock window gets a CANCEL so its own shade never opens.
     */
    private static void hookKeyguardTouch(ClassLoader cl) {
        // A13 / A14: com.android.systemui.shade ; older: statusbar.phone
        Class<?> win = needClass(cl,
                "com.android.systemui.shade.NotificationShadeWindowView",
                "com.android.systemui.statusbar.phone.NotificationShadeWindowView");
        hookAll(win, "dispatchTouchEvent", new XC_MethodHook() {
            private PullPanel target;
            private boolean block;
            private boolean undecided;
            private MotionEvent downEv;

            private void dropDown() {
                undecided = false;
                if (downEv != null) {
                    downEv.recycle();
                    downEv = null;
                }
            }

            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (injecting) return;
                try {
                    ControlCenter cc = ControlCenter.get();
                    if (cc == null) return;
                    View self = (View) p.thisObject;
                    MotionEvent e = (MotionEvent) p.args[0];
                    int a = e.getActionMasked();
                    if (a == MotionEvent.ACTION_DOWN) {
                        StatusSnap.remember(p.thisObject);
                        target = null;
                        dropDown();
                        float top = cc.statusBarHeight() * 1.6f;
                        block = customPanelShowing() && cc.isKeyguardLocked() && e.getRawY() <= top;
                        if (!block && shadeFraction == 0f && cc.isKeyguardLocked() && !customPanelShowing()) {
                            if (e.getRawY() <= top) {
                                target = pick(e.getRawX());
                            } else if (e.getRawY() < self.getHeight() * 0.85f) {
                                // swipe down from anywhere on the lockscreen: decide on the first moves
                                downEv = MotionEvent.obtain(e);
                                undecided = true;
                            }
                        }
                    }
                    if (block) {
                        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) block = false;
                        p.setResult(true);
                        return;
                    }
                    if (undecided && target == null && downEv != null && a == MotionEvent.ACTION_MOVE) {
                        int slop = ViewConfiguration.get(self.getContext()).getScaledTouchSlop();
                        float dy = e.getRawY() - downEv.getRawY();
                        float dx = e.getRawX() - downEv.getRawX();
                        if (dy > slop && dy > Math.abs(dx) * 0.6f) {
                            PullPanel t = shadeFraction == 0f ? pick(downEv.getRawX()) : null;
                            if (t != null) {
                                // the stock shade must not open: cancel its gesture, then take over
                                MotionEvent c = MotionEvent.obtain(e);
                                c.setAction(MotionEvent.ACTION_CANCEL);
                                injecting = true;
                                try {
                                    self.dispatchTouchEvent(c);
                                } finally {
                                    injecting = false;
                                    c.recycle();
                                }
                                target = t;
                                target.onExternalTouch(downEv);
                            }
                            dropDown();
                        } else if (dy < -slop || Math.abs(dx) > slop * 1.5f) {
                            dropDown(); // upward (unlock) or sideways: not ours
                        }
                    }
                    if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) dropDown();
                    if (target != null) {
                        target.onExternalTouch(e);
                        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) target = null;
                        p.setResult(true);
                    }
                } catch (Throwable t) {
                    target = null;
                    dropDown();
                    XposedBridge.log(t);
                }
            }
        });
    }

    /**
     * Requests from outside SystemUI's own touch handling (launcher "swipe down on home screen",
     * StatusBarManager.expandNotificationsPanel, ...) open our panels instead of the stock shade.
     */
    private static void hookExpandRequests(ClassLoader cl) {
        Class<?> cq = XposedHelpers.findClass("com.android.systemui.statusbar.CommandQueue", cl);
        int n = hookAll(cq, "animateExpandNotificationsPanel", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    NotificationCenter nc = NotificationCenter.get();
                    if (nc != null && nc.canOpenProgrammatically()) {
                        nc.openAnimated();
                        p.setResult(null);
                    }
                } catch (Throwable t) {
                    XposedBridge.log(t);
                }
            }
        });
        n += hookAll(cq, "animateExpandSettingsPanel", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    ControlCenter cc = ControlCenter.get();
                    if (cc != null && cc.canOpenProgrammatically()) {
                        cc.openAnimated();
                        p.setResult(null);
                    }
                } catch (Throwable t) {
                    XposedBridge.log(t);
                }
            }
        });
        if (n == 0) throw new IllegalStateException("animateExpand* not found");
    }

    /** Remaining routes into the stock shade (adb, accessibility, heads-up, ShadeController) go to our panels. */
    private static void hookShadeEntryPoints(ClassLoader cl) {
        Class<?> npvc = needClass(cl, "com.android.systemui.shade.NotificationPanelViewController",
                "com.android.systemui.statusbar.phone.NotificationPanelViewController");
        XC_MethodHook toNc = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    NotificationCenter nc = NotificationCenter.get();
                    if (nc == null) return;
                    if (p.args != null && p.args.length > 0 && p.args[0] instanceof Boolean
                            && !((Boolean) p.args[0])) return; // expand(false): keyguard bookkeeping, keep
                    if (nc.canOpenProgrammatically()) {
                        nc.openAnimated();
                        p.setResult(null);
                    } else if (nc.isShowing()) {
                        p.setResult(null);
                    }
                } catch (Throwable t) {
                    XposedBridge.log(t);
                }
            }
        };
        int n = hookAll(npvc, "expandShadeToNotifications", toNc) + hookAll(npvc, "expand", toNc);
        n += hookAll(npvc, "expandWithQs", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    ControlCenter cc = ControlCenter.get();
                    if (cc == null) return;
                    if (cc.canOpenProgrammatically()) {
                        cc.openAnimated();
                        p.setResult(null);
                    } else if (cc.isShowing()) {
                        p.setResult(null);
                    }
                } catch (Throwable t) {
                    XposedBridge.log(t);
                }
            }
        });
        // touch-driven opening of the stock shade (unlocked, shade closed): drop it completely.
        // Lockscreen is left alone (swipe-to-unlock needs these); our own claim handles it there.
        XC_MethodHook noTouchOpen = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    if (shadeFraction != 0f) return;
                    Prefs.reload();
                    if (!Prefs.ncEnabled() && !Prefs.ccEnabled()) return;
                    ControlCenter cc = ControlCenter.get();
                    if (cc == null || cc.isKeyguardLocked()) return;
                    if ("startExpandMotion".equals(((Method) p.method).getName())
                            || (p.args.length > 1 && p.args[1] instanceof Boolean && (Boolean) p.args[1])) {
                        p.setResult(null);
                    }
                } catch (Throwable t) {
                    XposedBridge.log(t);
                }
            }
        };
        n += hookAll(npvc, "startExpandMotion", noTouchOpen) + hookAll(npvc, "fling", noTouchOpen);
        if (n == 0) throw new IllegalStateException("no shade entry points found");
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
