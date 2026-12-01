package com.ioscc.lsp;

import android.app.NotificationManager;
import android.app.UiModeManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.display.DisplayManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.Process;
import android.location.LocationManager;
import android.content.IntentFilter;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.telephony.SignalStrength;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.view.Display;

import java.lang.reflect.Method;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Thin wrappers around the system services the Control Center toggles. Runs inside SystemUI. */
final class SystemControls {
    private final Context ctx;
    private final ContentResolver cr;
    private final CameraManager cam;
    private AudioManager audio;
    private String torchId;
    private boolean torchOn;
    private Runnable torchListener;
    private final CameraManager.TorchCallback torchCb = new CameraManager.TorchCallback() {
        @Override public void onTorchModeChanged(String id, boolean enabled) {
            if (id.equals(torchId)) {
                torchOn = enabled;
                if (torchListener != null) torchListener.run();
            }
        }
    };

    // brightness range (linear float space)
    private float bMin = 0f, bMax = 1f;

    SystemControls(Context c) {
        ctx = c;
        cr = c.getContentResolver();
        cam = c.getSystemService(CameraManager.class);
        audio = c.getSystemService(AudioManager.class);
        try {
            for (String id : cam.getCameraIdList()) {
                CameraCharacteristics ch = cam.getCameraCharacteristics(id);
                Boolean flash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                if (Boolean.TRUE.equals(flash) && facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    torchId = id;
                    break;
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    // ---------- Wi-Fi / Bluetooth / Airplane / Data ----------
    boolean wifi() {
        WifiManager w = ctx.getSystemService(WifiManager.class);
        if (w == null) return false;
        int st = w.getWifiState();
        return st == WifiManager.WIFI_STATE_ENABLED || st == WifiManager.WIFI_STATE_ENABLING;
    }

    @SuppressWarnings("deprecation")
    void setWifi(boolean on) {
        try {
            ctx.getSystemService(WifiManager.class).setWifiEnabled(on);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    private BluetoothAdapter bt() {
        BluetoothManager m = ctx.getSystemService(BluetoothManager.class);
        return m == null ? null : m.getAdapter();
    }

    boolean bluetooth() {
        BluetoothAdapter a = bt();
        if (a == null) return false;
        int st = a.getState();
        return st == BluetoothAdapter.STATE_ON || st == BluetoothAdapter.STATE_TURNING_ON;
    }

    @SuppressWarnings("deprecation")
    void setBluetooth(boolean on) {
        try {
            BluetoothAdapter a = bt();
            if (a == null) return;
            if (on) a.enable(); else a.disable();
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    boolean airplane() {
        return Settings.Global.getInt(cr, Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
    }

    void setAirplane(boolean on) {
        try {
            ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
            Method m = cm.getClass().getMethod("setAirplaneMode", boolean.class);
            m.invoke(cm, on);
        } catch (Throwable t) {
            try {
                Settings.Global.putInt(cr, Settings.Global.AIRPLANE_MODE_ON, on ? 1 : 0);
                Intent i = new Intent(Intent.ACTION_AIRPLANE_MODE_CHANGED);
                i.putExtra("state", on);
                ctx.sendBroadcast(i);
            } catch (Throwable t2) {
                XposedBridge.log(t2);
            }
        }
    }

    boolean data() {
        try {
            return ctx.getSystemService(TelephonyManager.class).isDataEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    void setData(boolean on) {
        try {
            TelephonyManager tm = ctx.getSystemService(TelephonyManager.class);
            Method m = tm.getClass().getMethod("setDataEnabled", boolean.class);
            m.invoke(tm, on);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    // ---------- DND / rotation / dark mode ----------
    boolean dnd() {
        try {
            return ctx.getSystemService(NotificationManager.class).getCurrentInterruptionFilter()
                    != NotificationManager.INTERRUPTION_FILTER_ALL;
        } catch (Throwable t) {
            return false;
        }
    }

    void setDnd(boolean on) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            Method m = nm.getClass().getMethod("setZenMode", int.class, Uri.class, String.class);
            m.invoke(nm, on ? 1 : 0, null, "IosControlCenter");
        } catch (Throwable t) {
            try {
                Settings.Global.putInt(cr, "zen_mode", on ? 1 : 0);
            } catch (Throwable t2) {
                XposedBridge.log(t2);
            }
        }
    }

    boolean rotationLocked() {
        return Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1) == 0;
    }

    void setRotationLocked(boolean locked) {
        try {
            Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, locked ? 0 : 1);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    boolean darkMode() {
        return (ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }


        void setDarkMode(boolean on) {
        try {
            UiModeManager um = ctx.getSystemService(UiModeManager.class);
            // hidden API on the public SDK, so call it by reflection
            Method m = UiModeManager.class.getMethod("setNightModeActivated", boolean.class);
            m.invoke(um, on);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    // ---------- flashlight ----------
    boolean torch() { return torchOn; }

    void setTorch(boolean on) {
        try {
            if (torchId != null) cam.setTorchMode(torchId, on);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    void startTorchWatch(Runnable onChange) {
        torchListener = onChange;
        try {
            cam.registerTorchCallback(torchCb, new Handler(Looper.getMainLooper()));
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    void stopTorchWatch() {
        torchListener = null;
        try {
            cam.unregisterTorchCallback(torchCb);
        } catch (Throwable ignored) { }
    }

    // ---------- volume: writes are coalesced on a background thread, so dragging never blocks the UI ----------
    private final Handler io = newIo();
    private int volMin = -1, volMax = -1, lastVolStep = -1;
    private volatile float pendingVol = -1f;

    private static Handler newIo() {
        HandlerThread t = new HandlerThread("IosCC-io");
        t.start();
        return new Handler(t.getLooper());
    }

    private final Runnable volRun = () -> {
        float v = pendingVol;
        pendingVol = -1f;
        if (v < 0f) return;
        try {
            int step = Math.round(volMin + v * (volMax - volMin));
            if (step != lastVolStep) { // only talk to AudioService when the step really changes
                lastVolStep = step;
                                                audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0);
            }
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    };

    private void initVol() {
        if (volMin < 0) {
            volMin = audio.getStreamMinVolume(AudioManager.STREAM_MUSIC);
            volMax = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        }
    }

    float volume() {
        initVol();
        int cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        lastVolStep = cur;
        return volMax <= volMin ? 0f : (cur - volMin) / (float) (volMax - volMin);
    }

    void setVolume(float v) {
        initVol();
        boolean idle = pendingVol < 0f;
        pendingVol = Ui.clamp(v, 0f, 1f);
        if (idle) io.post(volRun);
    }

    // ---------- brightness (same gamma curve the stock slider uses; reflection cached, writes coalesced) ----------
    private static final float R = 0.5f, A = 0.17883277f, B = 0.28466892f, C = 0.55991073f;
    private Method biGet, dmTemp, dmSet;
    private java.lang.reflect.Field biCur, biMinF, biMaxF;
    private DisplayManager dmgr;
    private volatile float pendingBri = -1f;
    private volatile boolean pendingCommit;

    float brightness() {
        try {
            if (dmgr == null) dmgr = ctx.getSystemService(DisplayManager.class);
            Display d = dmgr.getDisplay(Display.DEFAULT_DISPLAY);
            if (biGet == null) biGet = d.getClass().getMethod("getBrightnessInfo");
            Object info = biGet.invoke(d);
            if (info != null) {
                if (biCur == null) {
                    Class<?> k = info.getClass();
                    biCur = k.getField("brightness");
                    biMinF = k.getField("brightnessMinimum");
                    biMaxF = k.getField("brightnessMaximum");
                }
                float cur = biCur.getFloat(info);
                bMin = biMinF.getFloat(info);
                bMax = biMaxF.getFloat(info);
                float norm = Math.max(0f, (cur - bMin) / Math.max(0.0001f, bMax - bMin) * 12f);
                float g = norm <= 1f ? (float) Math.sqrt(norm) * R : A * (float) Math.log(norm - B) + C;
                return Ui.clamp(g, 0f, 1f);
            }
        } catch (Throwable ignored) { }
        try {
            return Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS) / 255f;
        } catch (Throwable t) {
            return 0.5f;
        }
    }

    private final Runnable briRun = () -> {
        float g = pendingBri;
        boolean commit = pendingCommit;
        pendingBri = -1f;
        pendingCommit = false;
        if (g >= 0f) applyBrightness(g, commit);
    };

    void setBrightness(float gamma, boolean commit) {
        if (commit) pendingCommit = true;
        boolean idle = pendingBri < 0f;
        pendingBri = Ui.clamp(gamma, 0f, 1f);
        if (idle) io.post(briRun);
    }

    private void applyBrightness(float gamma, boolean commit) {
        float ret = gamma <= R ? (gamma / R) * (gamma / R) : (float) Math.exp((gamma - C) / A) + B;
        float lin = Ui.clamp(bMin + (bMax - bMin) * ret / 12f, bMin, bMax);
        try {
            if (dmgr == null) dmgr = ctx.getSystemService(DisplayManager.class);
            Method m = commit ? dmSet : dmTemp;
            if (m == null) {
                m = DisplayManager.class.getMethod(commit ? "setBrightness" : "setTemporaryBrightness",
                        int.class, float.class);
                if (commit) dmSet = m; else dmTemp = m;
            }
            m.invoke(dmgr, Display.DEFAULT_DISPLAY, lin);
        } catch (Throwable t) {
            try {
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS,
                        Math.max(1, Math.round(gamma * 255f)));
            } catch (Throwable t2) {
                XposedBridge.log(t2);
            }
        }
    }

    // ---------- extra tiles ----------
    boolean batterySaver() {
        try {
            return ctx.getSystemService(PowerManager.class).isPowerSaveMode();
        } catch (Throwable t) {
            return false;
        }
    }

    void setBatterySaver(boolean on) {
        try {
            PowerManager pm = ctx.getSystemService(PowerManager.class);
            PowerManager.class.getMethod("setPowerSaveModeEnabled", boolean.class).invoke(pm, on);
        } catch (Throwable t) {
            try {
                Settings.Global.putInt(cr, "low_power", on ? 1 : 0);
            } catch (Throwable t2) {
                XposedBridge.log(t2);
            }
        }
    }

    boolean location() {
        try {
            return ctx.getSystemService(LocationManager.class).isLocationEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    void setLocation(boolean on) {
        try {
            LocationManager lm = ctx.getSystemService(LocationManager.class);
            LocationManager.class.getMethod("setLocationEnabledForUser", boolean.class, android.os.UserHandle.class)
                    .invoke(lm, on, Process.myUserHandle());
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    // ---------- status row data ----------
    int cellLevel() {
        try {
            if (airplane()) return 0;
            SignalStrength s = ctx.getSystemService(TelephonyManager.class).getSignalStrength();
            return s == null ? 0 : s.getLevel();
        } catch (Throwable t) {
            return 0;
        }
    }

    boolean wifiConnected() {
        try {
            ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Throwable t) {
            return false;
        }
    }

    /** {percent or -1, charging 0/1} */
    int[] battery() {
        try {
            Intent b = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) {
                int l = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int sc = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                boolean ch = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
                return new int[]{sc > 0 && l >= 0 ? Math.round(l * 100f / sc) : -1, ch ? 1 : 0};
            }
        } catch (Throwable ignored) { }
        return new int[]{-1, 0};
    }

    // ---------- launching ----------
    Intent cameraIntent(boolean locked) {
        return new Intent(locked ? MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE
                : MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
    }

    Intent calculatorIntent() {
        return Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR);
    }

    Intent timerIntent() { return new Intent(AlarmClock.ACTION_SHOW_TIMERS); }

    /** Uses SystemUI's ActivityStarter so the keyguard / shade are dismissed properly. */
    void launch(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ClassLoader cl = ctx.getClassLoader();
            Class<?> dep = XposedHelpers.findClass("com.android.systemui.Dependency", cl);
            Class<?> starterCls = XposedHelpers.findClass("com.android.systemui.plugins.ActivityStarter", cl);
            Object starter = XposedHelpers.callStaticMethod(dep, "get", starterCls);
            XposedHelpers.callMethod(starter, "startActivity", i, true);
        } catch (Throwable t) {
            try {
                ctx.startActivity(i);
            } catch (Throwable t2) {
                XposedBridge.log(t2);
            }
        }
        ControlCenter cc = ControlCenter.get();
        if (cc != null) cc.close();
    }
}
