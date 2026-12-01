package com.ioscc.lsp;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;

/** Big clock + date shown at the top of the (notifications only) shade. */
final class ShadeClockHeader extends LinearLayout {
    final int heightPx;

    ShadeClockHeader(Context c) {
        super(c);
        setOrientation(VERTICAL);
        int sb = Ui.statusBarHeight(c);
        heightPx = sb + Ui.dp(c, 96);
        setPadding(Ui.dp(c, 26), sb + Ui.dp(c, 8), Ui.dp(c, 26), 0);
        int color = themeTextColor(c);

        TextClock time = new TextClock(c);
        time.setFormat12Hour("h:mm");
        time.setFormat24Hour("HH:mm");
        time.setTextSize(TypedValue.COMPLEX_UNIT_SP, 54);
        time.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        time.setTextColor(color);
        time.setIncludeFontPadding(false);

        TextClock date = new TextClock(c);
        date.setFormat12Hour("EEEE, MMMM d");
        date.setFormat24Hour("EEEE, MMMM d");
        date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        date.setTextColor(color);
        date.setAlpha(0.75f);
        date.setIncludeFontPadding(false);

        addView(time, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(date, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setClickable(false);
        setVisibility(INVISIBLE);
    }

    private static int themeTextColor(Context c) {
        try {
            TypedArray a = c.obtainStyledAttributes(new int[]{android.R.attr.textColorPrimary});
            try {
                return a.getColor(0, Color.WHITE);
            } finally {
                a.recycle();
            }
        } catch (Throwable t) {
            return Color.WHITE;
        }
    }

    /** Adds the header on top of the notification panel. Returns null if the panel is not a FrameLayout. */
    static ShadeClockHeader install(View panel) {
        if (!(panel instanceof FrameLayout)) return null;
        ShadeClockHeader h = new ShadeClockHeader(panel.getContext());
        ((FrameLayout) panel).addView(h,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h.heightPx, Gravity.TOP));
        return h;
    }

    /** Slides/fades with the shade expansion (0..1). */
    void onExpansion(float f) {
        if (f <= 0.01f) {
            setVisibility(INVISIBLE);
            return;
        }
        setVisibility(VISIBLE);
        setTranslationY(-(1f - f) * heightPx * 0.6f);
        setAlpha(Ui.clamp((f - 0.2f) / 0.6f, 0f, 1f));
    }
}
