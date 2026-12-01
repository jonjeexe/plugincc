package com.ioscc.lsp;

import android.content.Intent;
import android.provider.AlarmClock;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Registry of every tile the Control Center can show. Add a tile here and it appears in the editor. */
final class Tiles {
    private Tiles() { }

    static final class Def {
        final String id, label;
        final int icon, onBg, onFg;
        BooleanSupplier state;      // null = launcher tile (no on/off state)
        Consumer<Boolean> set;
        Supplier<Intent> launch;
        String longAction;

        Def(String id, String label, int icon, int onBg, int onFg) {
            this.id = id;
            this.label = label;
            this.icon = icon;
            this.onBg = onBg;
            this.onFg = onFg;
        }

        Def toggle(BooleanSupplier s, Consumer<Boolean> a) { state = s; set = a; return this; }
        Def launch(Supplier<Intent> i) { launch = i; return this; }
        Def lng(String action) { longAction = action; return this; }
    }

    static ArrayList<Def> build(SystemControls sys) {
        ArrayList<Def> l = new ArrayList<>();
        l.add(new Def("rotation", "Rotation Lock", Icons.ROT, Ui.RED, Ui.WHITE)
                .toggle(sys::rotationLocked, sys::setRotationLocked));
        l.add(new Def("mirror", "Screen Mirroring", Icons.MIRROR, Ui.WHITE, Ui.DARK_ICON)
                .launch(() -> new Intent("android.settings.CAST_SETTINGS")));
        l.add(new Def("dnd", "Focus", Icons.MOON, Ui.PURPLE, Ui.WHITE)
                .toggle(sys::dnd, sys::setDnd).lng("android.settings.ZEN_MODE_SETTINGS"));
        l.add(new Def("torch", "Flashlight", Icons.FLASH, Ui.WHITE, Ui.DARK_ICON)
                .toggle(sys::torch, sys::setTorch));
        l.add(new Def("timer", "Timer", Icons.TIMER, Ui.WHITE, Ui.DARK_ICON).launch(sys::timerIntent));
        l.add(new Def("calc", "Calculator", Icons.CALC, Ui.WHITE, Ui.DARK_ICON).launch(sys::calculatorIntent));
        l.add(new Def("camera", "Camera", Icons.CAMERA, Ui.WHITE, Ui.DARK_ICON).launch(() -> {
            ControlCenter cc = ControlCenter.get();
            return sys.cameraIntent(cc != null && cc.isKeyguardLocked());
        }));
        l.add(new Def("dark", "Dark Mode", Icons.DARK, Ui.WHITE, Ui.DARK_ICON)
                .toggle(sys::darkMode, sys::setDarkMode).lng(Settings.ACTION_DISPLAY_SETTINGS));
        l.add(new Def("battery", "Battery Saver", Icons.BATTERY, 0xFFFFD60A, Ui.DARK_ICON)
                .toggle(sys::batterySaver, sys::setBatterySaver).lng("android.settings.BATTERY_SAVER_SETTINGS"));
        l.add(new Def("location", "Location", Icons.LOCATION, Ui.BLUE, Ui.WHITE)
                .toggle(sys::location, sys::setLocation).lng(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        l.add(new Def("alarm", "Alarm", Icons.ALARM, Ui.WHITE, Ui.DARK_ICON)
                .launch(() -> new Intent(AlarmClock.ACTION_SHOW_ALARMS)));
        l.add(new Def("hotspot", "Hotspot", Icons.HOTSPOT, Ui.GREEN, Ui.WHITE)
                .launch(() -> new Intent("android.settings.TETHER_SETTINGS")));
        l.add(new Def("settings", "Settings", Icons.GEAR, Ui.WHITE, Ui.DARK_ICON)
                .launch(() -> new Intent(Settings.ACTION_SETTINGS)));
        l.add(new Def("airplane", "Airplane Mode", Icons.AIRPLANE, Ui.ORANGE, Ui.WHITE)
                .toggle(sys::airplane, sys::setAirplane).lng(Settings.ACTION_AIRPLANE_MODE_SETTINGS));
        l.add(new Def("data", "Cellular Data", Icons.CELL, Ui.GREEN, Ui.WHITE)
                .toggle(() -> sys.data() && !sys.airplane(), sys::setData).lng(Settings.ACTION_DATA_ROAMING_SETTINGS));
        l.add(new Def("wifi", "Wi-Fi", Icons.WIFI, Ui.BLUE, Ui.WHITE)
                .toggle(sys::wifi, sys::setWifi).lng(Settings.ACTION_WIFI_SETTINGS));
        l.add(new Def("bt", "Bluetooth", Icons.BT, Ui.BLUE, Ui.WHITE)
                .toggle(sys::bluetooth, sys::setBluetooth).lng(Settings.ACTION_BLUETOOTH_SETTINGS));
                try {
            ControlCenter cc = ControlCenter.get();
            if (cc != null) SystemTiles.append(l, cc.ctx);
        } catch (Throwable ignored) { }
        return l;
    }
}
