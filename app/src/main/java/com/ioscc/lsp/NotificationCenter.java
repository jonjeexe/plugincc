package com.ioscc.lsp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.StatusBarNotification;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Owns the custom notification panel window (left side pull-down) and its gestures. */
final class NotificationCenter implements PullPanel {
    private static NotificationCenter inst;

    static NotificationCenter get() { return inst; }

    static synchronized void init(Context app) {
        if (inst == null) inst = new NotificationCenter(app);
    }

    final Context ctx;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final KeyguardManager km;
    private final int slop;
    private final float reveal;

    private NotificationCenterView view;
    private WindowManager.LayoutParams lp;
    private boolean attached;
    private float progress;
    private int lastBlur = -1;
    private ValueAnimator anim;

    private VelocityTracker vt;
    private float downRawY, downRawX;
    private boolean dragging;
    private float closeStartRawY, closeStartProgress;

    private NotificationCenter(Context app) {
        ctx = app;
        wm = app.getSystemService(WindowManager.class);
        km = app.getSystemService(KeyguardManager.class);
        slop = ViewConfiguration.get(app).getScaledTouchSlop();
        reveal = Ui.dp(app, 280);
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
        try {
            app.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) { closeNow(); }
            }, f, Context.RECEIVER_NOT_EXPORTED);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    boolean isKeyguardLocked() { return km != null && km.isKeyguardLocked(); }

    /** Notification text must stay private on a locked, secured device. */
    boolean hideContent() { return km != null && km.isKeyguardLocked() && km.isDeviceSecure(); }

    @Override public boolean isShowing() { return attached; }

    @Override public boolean canClaim(float rawX) {
        Prefs.reload();
        if (!Prefs.ncEnabled() || attached) return false;
        int w = ctx.getResources().getDisplayMetrics().widthPixels;
        return rawX < w * (Prefs.splitPct() / 100f);
    }

    // ------------------------------------------------------------ pull-down from the status bar
    @Override public void onExternalTouch(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                recycleTracker();
                vt = VelocityTracker.obtain();
                vt.addMovement(e);
                downRawY = e.getRawY();
                downRawX = e.getRawX();
                dragging = false;
                break;
            case MotionEvent.ACTION_MOVE: {
                if (vt != null) vt.addMovement(e);
                float dy = e.getRawY() - downRawY;
                if (!dragging && dy > slop && dy > Math.abs(e.getRawX() - downRawX) * 0.6f) {
                    dragging = true;
                    attach();
                }
                if (dragging && attached) setProgress(Ui.rubber(dy / reveal));
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                float vy = 0f;
                if (vt != null) {
                    vt.addMovement(e);
                    vt.computeCurrentVelocity(1000);
                    vy = vt.getYVelocity();
                }
                recycleTracker();
                if (dragging && attached) {
                    boolean cancel = e.getActionMasked() == MotionEvent.ACTION_CANCEL;
                    if (!cancel && (vy > 900f || (progress > 0.35f && vy > -900f))) animateTo(1f);
                    else animateTo(0f);
                }
                dragging = false;
                break;
            }
            default:
                break;
        }
    }

    // ------------------------------------------------------------ gestures while open
    void beginTrack(MotionEvent e) {
        recycleTracker();
        vt = VelocityTracker.obtain();
        vt.addMovement(e);
    }

    void track(MotionEvent e) {
        if (vt != null) vt.addMovement(e);
    }

    void beginCloseDrag(float rawY) {
        if (anim != null) anim.cancel();
        closeStartRawY = rawY;
        closeStartProgress = progress;
    }

    void closeDrag(float rawY) {
        setProgress(Ui.clamp(closeStartProgress - (closeStartRawY - rawY) / reveal, 0f, 1f));
    }

    void endCloseDrag() {
        float vy = 0f;
        if (vt != null) {
            vt.computeCurrentVelocity(1000);
            vy = vt.getYVelocity();
        }
        recycleTracker();
        if (vy < -700f || (progress < 0.6f && vy < 700f)) animateTo(0f);
        else animateTo(1f);
    }

    private void recycleTracker() {
        if (vt != null) {
            vt.recycle();
            vt = null;
        }
    }

    // ------------------------------------------------------------ actions
    void dismiss(String key) { NotifSource.dismiss(key); }

    void dismissAll(java.util.List<String> keys) { NotifSource.dismissAll(keys); }

    /** Tap on a notification: close the panel, fire its content intent, honour auto-cancel. */
    void open(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        final PendingIntent pi = n.contentIntent;
        boolean auto = (n.flags & Notification.FLAG_AUTO_CANCEL) != 0;
        closeNow();
        if (pi != null) {
            main.post(() -> launch(pi));
        }
        if (auto && sbn.isClearable()) NotifSource.dismiss(sbn.getKey());
    }

    private void launch(PendingIntent pi) {
        try {
            if (isKeyguardLocked()) {
                ClassLoader cl = ctx.getClassLoader();
                Class<?> dep = XposedHelpers.findClass("com.android.systemui.Dependency", cl);
                Class<?> starter = XposedHelpers.findClass("com.android.systemui.plugins.ActivityStarter", cl);
                Object s = XposedHelpers.callStaticMethod(dep, "get", starter);
                XposedHelpers.callMethod(s, "postStartActivityDismissingKeyguard", pi);
                return;
            }
        } catch (Throwable t) {
            XposedBridge.log("[IosCC] keyguard launch failed: " + t);
        }
        try {
            pi.send();
        } catch (Throwable t) {
            XposedBridge.log("[IosCC] notification launch failed: " + t);
        }
    }

    /** Actions (Mark as read, Archive...). Activity actions close the panel, others keep it open. */
    void runAction(PendingIntent pi) {
        if (pi == null) return;
        if (pi.isActivity()) {
            closeNow();
            main.post(() -> launch(pi));
        } else {
            try {
                pi.send();
            } catch (Throwable t) {
                XposedBridge.log("[IosCC] action failed: " + t);
            }
        }
    }

    /** Sends an inline reply (RemoteInput results already filled into {@code fill}). */
    void sendReply(PendingIntent pi, Intent fill) {
        try {
            pi.send(ctx, 0, fill);
        } catch (Throwable t) {
            XposedBridge.log("[IosCC] reply failed: " + t);
        }
        NotifSource.refresh();
    }

    /** The window is not focusable by default; typing a reply needs focus for the keyboard. */
    void setFocusable(boolean focusable) {
        if (!attached || view == null) return;
        try {
            if (focusable) lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            else lp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            wm.updateViewLayout(view, lp);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    // ------------------------------------------------------------ window management
    private void attach() {
        if (attached) return;
        view = new NotificationCenterView(ctx, this);
        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                0,
                0,
                2041,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                        | WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                        | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.setTitle("IosNotificationCenter");
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        lp.setFitInsetsTypes(0);
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
        int[] types = {2041, 2014, 2024};
        for (int t : types) {
            try {
                lp.type = t;
                wm.addView(view, lp);
                attached = true;
                break;
            } catch (Throwable th) {
                XposedBridge.log("NC addView type " + t + " failed: " + th);
            }
        }
        if (!attached) {
            view = null;
            return;
        }
        progress = 0f;
        lastBlur = -1;
    }

    private void detach() {
        if (!attached) return;
        try {
            wm.removeViewImmediate(view);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
        attached = false;
        view = null;
        progress = 0f;
        lastBlur = -1;
    }

    private void setProgress(float p) {
        progress = p;
        if (view != null) view.setProgress(p);
        updateBlur(Math.min(p, 1f));
    }

    private void updateBlur(float p) {
        if (!attached || view == null) return;
        int r = Math.round(Ui.dp(ctx, Prefs.blurDp()) * p);
        if (Math.abs(r - lastBlur) < 3 && !(r == 0 && lastBlur != 0)) return;
        lastBlur = r;
        try {
            try {
                lp.getClass().getField("blurBehindRadius").setInt(lp, r);
            } catch (Throwable e) {
                lp.getClass().getMethod("setBlurBehindRadius", int.class).invoke(lp, r);
            }
            wm.updateViewLayout(view, lp);
        } catch (Throwable ignored) { }
    }

    private void animateTo(float target) {
        if (anim != null) anim.cancel();
        ValueAnimator a = ValueAnimator.ofFloat(progress, target);
        if (progress > 1f && target > 0.5f) {
            // released while over-pulled: elastic snap back, small jelly overshoot
            a.setDuration(560L);
            a.setInterpolator(new SpringCurve(0.5, 10.0));
        } else {
            a.setDuration(Math.max(120L, (long) (Math.abs(target - progress) * 320f)));
            // cubic-bezier(0.22, 1, 0.36, 1): fast start, long smooth settle, no bounce
            a.setInterpolator(new android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f));
        }
        a.addUpdateListener(v -> setProgress((Float) v.getAnimatedValue()));
        a.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator animation) { cancelled = true; }
            @Override public void onAnimationEnd(Animator animation) {
                if (!cancelled && target == 0f) detach();
            }
        });
        anim = a;
        a.start();
    }

    /** Open requests from outside the status bar gesture (home screen swipe-down, API calls). */
    boolean canOpenProgrammatically() {
        Prefs.reload();
        return Prefs.ncEnabled() && !attached && main != null;
    }

    void openAnimated() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(this::openAnimated);
            return;
        }
        if (attached) return;
        attach();
        if (attached) {
            setProgress(0f);
            animateTo(1f);
        }
    }

    void close() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(this::close);
            return;
        }
        if (attached) animateTo(0f);
    }

    @Override public void closeNow() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(this::closeNow);
            return;
        }
        if (anim != null) anim.cancel();
        detach();
    }
}
