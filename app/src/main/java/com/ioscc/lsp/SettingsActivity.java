package com.ioscc.lsp;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** Tiny settings screen. Changes apply the next time SystemUI reads prefs; shade changes need a SystemUI restart. */
public class SettingsActivity extends Activity {
    private SharedPreferences sp;

    @SuppressWarnings({"deprecation", "WorldReadableFiles"})
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        boolean worldReadable = true;
        try {
            sp = getSharedPreferences(Prefs.FILE, MODE_WORLD_READABLE);
        } catch (SecurityException e) {
            worldReadable = false;
            sp = getSharedPreferences(Prefs.FILE, MODE_PRIVATE);
        }

        int pad = Ui.dp(this, 20);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad * 2, pad, pad);

        TextView title = new TextView(this);
        title.setText("iOS Control Center");
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText(worldReadable
                ? "Enable this module for \"System UI\" in LSPosed, then restart System UI."
                : "Module is not active. Enable it in LSPosed first, then reopen this screen.");
        hint.setPadding(0, pad / 2, 0, pad);
        root.addView(hint);

        root.addView(sw("Control Center (right side of status bar)", Prefs.K_CC));
        root.addView(sw("Custom notification panel (left side of status bar)", Prefs.K_NC));
        root.addView(sw("Stock shade tweaks: clock, no QS (used if custom panel is off)", Prefs.K_SHADE));
        root.addView(seek("Split position: ", Prefs.K_SPLIT, 30, 70, 50, "%"));
        root.addView(seek("Background blur: ", Prefs.K_BLUR, 0, 100, 40, " dp"));

        Button restart = new Button(this);
        restart.setText("Restart System UI (root)");
        restart.setOnClickListener(v -> {
            try {
                Runtime.getRuntime().exec(new String[]{"su", "-c", "killall com.android.systemui"});
            } catch (Throwable t) {
                Toast.makeText(this, "Root not available", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(restart);

        ScrollView sv = new ScrollView(this);
        sv.addView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(sv);
    }

    private Switch sw(String label, String key) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setChecked(sp.getBoolean(key, true));
        s.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        s.setOnCheckedChangeListener((CompoundButton v, boolean on) -> sp.edit().putBoolean(key, on).apply());
        return s;
    }

    private LinearLayout seek(String label, String key, int min, int max, int def, String unit) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        TextView t = new TextView(this);
        int cur = sp.getInt(key, def);
        t.setText(label + cur + unit);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(cur - min);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                t.setText(label + (p + min) + unit);
                if (fromUser) sp.edit().putInt(key, p + min).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        box.addView(t);
        box.addView(sb);
        return box;
    }
}
