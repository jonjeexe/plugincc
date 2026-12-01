package com.ioscc.lsp;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Intent;
import android.view.KeyEvent;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** Full-screen iOS style notification panel: big clock, glass notification cards, swipe to clear. */
final class NotificationCenterView extends FrameLayout implements NotifSource.Listener {
    private final NotificationCenter ctl;
    private final ColorDrawable dim = new ColorDrawable(0xFF000000);
    private final FrameLayout body;
    private final ScrollView scroll;
    private final LinearLayout list;
    private final TextView clear, empty;
    private final PackageManager pm;
    private final int slop, headerH;

    private float downX, downY;
    private boolean swiping, decided, closeAllowed;
    private final ArrayList<StatusBarNotification> shown = new ArrayList<>();
    /** which card is in front of each collapsed stack (index into the app's notifications, 0 = newest) */
    private final NowPlayingCard nowPlaying;

    // status bar clock morph (real clock slides down into the big clock) + static icon copy
    private StatusSnap.Part snapIcons, snapClock;
    private ImageView iconsIv, clockIv;
    private View hdrTime, hdrDate;
    private float clockScale = 3f, clockDx, clockDy;

    NotificationCenterView(Context c, NotificationCenter ctl) {
        super(c);
        this.ctl = ctl;
        pm = c.getPackageManager();
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        int sb = Ui.statusBarHeight(c);
        headerH = sb + Ui.dp(c, 96);
        dim.setAlpha(0);
        setBackground(dim);

        body = new FrameLayout(c);
        addView(body, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        scroll.setClipToPadding(false);
        scroll.setPadding(0, headerH, 0, Ui.dp(c, 56));
        list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.dp(c, 14), 0, Ui.dp(c, 14), 0);
        scroll.addView(list, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        body.addView(scroll, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout hdr = buildHeader(c, sb);
        body.addView(hdr, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, headerH, Gravity.TOP));
        hdrTime = hdr.getChildAt(0);
        hdrDate = hdr.getChildAt(1);

        clear = new TextView(c);
        clear.setText("Clear all");
        clear.setTextColor(Ui.WHITE);
        clear.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        clear.setTypeface(Typeface.DEFAULT_BOLD);
        clear.setPadding(Ui.dp(c, 14), Ui.dp(c, 8), Ui.dp(c, 14), Ui.dp(c, 8));
        clear.setBackground(Ui.round(Ui.TILE_BG, Ui.dp(c, 18)));
        clear.setVisibility(GONE);
        clear.setOnClickListener(v -> {
            ArrayList<String> keys = new ArrayList<>();
            for (StatusBarNotification s : shown) if (s.isClearable()) keys.add(s.getKey());
            if (!keys.isEmpty()) ctl.dismissAll(keys);
        });
        LayoutParams clp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        clp.topMargin = sb + Ui.dp(c, 22);
        clp.rightMargin = Ui.dp(c, 22);
        body.addView(clear, clp);

        empty = new TextView(c);
        empty.setText("No Notifications");
        empty.setTextColor(Ui.SUB);
        empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        empty.setGravity(Gravity.CENTER);
        empty.setVisibility(GONE);
        body.addView(empty, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        nowPlaying = new NowPlayingCard(c);
        nowPlaying.setOnActiveChanged(() ->
                empty.setVisibility(shown.isEmpty() && !nowPlaying.isActive() ? VISIBLE : GONE));
        setupStatusMorph(c, sb);
        setProgress(0f);
        rebuild(NotifSource.current());
    }

    /** Copies of the real status bar clock / icons: the clock flies down and grows into the big clock. */
    private void setupStatusMorph(Context c, int sb) {
        try {
            snapClock = StatusSnap.capture(c, "clock");
            if (snapClock == null) return;
            snapIcons = StatusSnap.capture(c, "system_icons", "status_bar_end_side_content", "statusIcons");
            if (snapIcons != null) {
                iconsIv = new ImageView(c);
                iconsIv.setImageBitmap(snapIcons.bmp);
                StatusMorph.tint(iconsIv, snapIcons.bmp);
                LayoutParams ilp = new LayoutParams(snapIcons.w, snapIcons.h, Gravity.TOP | Gravity.LEFT);
                ilp.leftMargin = snapIcons.x;
                ilp.topMargin = snapIcons.y;
                addView(iconsIv, ilp);
            }
            clockIv = new ImageView(c);
            clockIv.setImageBitmap(snapClock.bmp);
            StatusMorph.tint(clockIv, snapClock.bmp);
            LayoutParams clp = new LayoutParams(snapClock.w, snapClock.h, Gravity.TOP | Gravity.LEFT);
            clp.leftMargin = snapClock.x;
            clp.topMargin = snapClock.y;
            addView(clockIv, clp);
            clockIv.setPivotX(0f);
            clockIv.setPivotY(0f);
            clockScale = Ui.clamp(Ui.dp(c, 60) / (float) Math.max(1, snapClock.h), 1.5f, 4.5f);
            clockDx = Ui.dp(c, 26) - snapClock.x;
            clockDy = sb + Ui.dp(c, 8) - snapClock.y;
        } catch (Throwable ignored) {
            clockIv = null;
        }
    }

    private static LinearLayout buildHeader(Context c, int sb) {
        LinearLayout h = new LinearLayout(c);
        h.setOrientation(LinearLayout.VERTICAL);
        h.setPadding(Ui.dp(c, 26), sb + Ui.dp(c, 8), Ui.dp(c, 26), 0);
        TextClock time = new TextClock(c);
        time.setFormat12Hour("h:mm");
        time.setFormat24Hour("HH:mm");
        time.setTextSize(TypedValue.COMPLEX_UNIT_SP, 54);
        time.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        time.setTextColor(Ui.WHITE);
        time.setIncludeFontPadding(false);
        TextClock date = new TextClock(c);
        date.setFormat12Hour("EEEE, MMMM d");
        date.setFormat24Hour("EEEE, MMMM d");
        date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        date.setTextColor(Ui.SUB);
        date.setIncludeFontPadding(false);
        h.addView(time, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        h.addView(date, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return h;
    }

    // ------------------------------------------------------------------ data
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        StatusSnap.hide(snapIcons);
        StatusSnap.hide(snapClock);
        NotifSource.addListener(this);
        NotifSource.refresh();
        nowPlaying.start();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        StatusSnap.restore(snapIcons);
        StatusSnap.restore(snapClock);
        NotifSource.removeListener(this);
        nowPlaying.stop();
    }

    @Override public void onChanged(List<StatusBarNotification> l) { rebuild(l); }

    private static boolean isSummary(StatusBarNotification s) {
        return (s.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0;
    }

    private static boolean isMedia(Notification n) {
        String t = n.extras == null ? null : n.extras.getString(Notification.EXTRA_TEMPLATE);
        return t != null && t.contains("MediaStyle");
    }

    private void rebuild(List<StatusBarNotification> all) {
        Context c = getContext();
        boolean locked = ctl.hideContent();
        HashSet<String> withKids = new HashSet<>();
        for (StatusBarNotification s : all) if (!isSummary(s)) withKids.add(s.getGroupKey());
        list.removeAllViews();
        shown.clear();
        boolean anyClearable = false;
        ArrayList<StatusBarNotification> pinned = new ArrayList<>(), apps = new ArrayList<>();
        for (StatusBarNotification s : all) {
            Notification n = s.getNotification();
            if (isSummary(s) && withKids.contains(s.getGroupKey())) continue;
            if (isMedia(n)) continue;
            shown.add(s);
            anyClearable |= s.isClearable();
            // calls and ongoing / foreground-service notifications are pinned above the app notifications
            (NotifSource.rank(s) == 1 ? apps : pinned).add(s);
        }

        // 1) music player pinned at the very top
        list.addView(nowPlaying, rowLp(c));
        // 2) pinned ongoing items, always shown in full
        for (StatusBarNotification s : pinned) list.addView(new Card(c, s, locked), rowLp(c));
        // 3) app notifications, all shown in full
        for (StatusBarNotification s : apps) list.addView(new Card(c, s, locked), rowLp(c));
        clear.setVisibility(anyClearable ? VISIBLE : GONE);
        empty.setVisibility(shown.isEmpty() && !nowPlaying.isActive() ? VISIBLE : GONE);
    }

    private static LinearLayout.LayoutParams rowLp(Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(c, 8);
        return lp;
    }

    // ------------------------------------------------------------------ open/close visuals
    void setProgress(float p) {
        float over = Math.max(0f, p - 1f);   // rubber-band over-pull: stretch the panel a little
        p = Ui.clamp(p, 0f, 1f);
        dim.setAlpha((int) (p * 130));
        body.setAlpha(Ui.clamp(p * 1.35f, 0f, 1f));
        // grows out of the top-left corner
        float sc = 0.88f + 0.12f * p;
        body.setPivotX(Ui.dp(getContext(), 28));
        body.setPivotY(Ui.statusBarHeight(getContext()));
        body.setScaleX(sc - over * 0.1f);
        body.setScaleY(sc + over * 0.5f);
        // over-pull: the content moves down a little, like extra top padding, then springs back
        body.setTranslationY(-(1f - p) * Ui.dp(getContext(), 10) + over * Ui.dp(getContext(), 380));
        if (clockIv != null) {
            float e = p;
            clockIv.setAlpha(Ui.clamp(1f - e * 2.5f, 0f, 1f));
            clockIv.setTranslationX(clockDx * e);
            clockIv.setTranslationY(clockDy * e);
            float k = 1f + (clockScale - 1f) * e;
            clockIv.setScaleX(k);
            clockIv.setScaleY(k);
            hdrTime.setAlpha(Ui.clamp((e - 0.3f) / 0.7f, 0f, 1f));
            hdrDate.setAlpha(Ui.clamp((e - 0.5f) / 0.5f, 0f, 1f));
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) ctl.close();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    // ------------------------------------------------------------------ gestures
    private boolean hitView(View v, float rawX, float rawY) {
        if (v.getVisibility() != VISIBLE) return false;
        Rect r = new Rect();
        return v.getGlobalVisibleRect(r) && r.contains((int) rawX, (int) rawY);
    }

    private boolean hitCardOrButton(float rawX, float rawY) {
        if (hitView(clear, rawX, rawY)) return true;
        for (int i = 0; i < list.getChildCount(); i++) {
            if (hitView(list.getChildAt(i), rawX, rawY)) return true;
        }
        return false;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                swiping = false;
                decided = false;
                closeAllowed = !scroll.canScrollVertically(1) || downY < headerH;
                ctl.beginTrack(e);
                break;
            case MotionEvent.ACTION_MOVE:
                ctl.track(e);
                if (!decided) {
                    float dy = downY - e.getY();
                    float dx = Math.abs(e.getX() - downX);
                    if (Math.max(Math.abs(dy), dx) > slop) {
                        decided = true; // decided once, so scrolling the list to its end never closes the panel
                        if (closeAllowed && dy > 0 && dy > dx) {
                            swiping = true;
                            ctl.beginCloseDrag(e.getRawY());
                            return true;
                        }
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
                ctl.track(e);
                if (!decided && !hitCardOrButton(e.getRawX(), e.getRawY())) post(ctl::close);
                break;
            default:
                break;
        }
        return false;
    }

    /** Reached for the header, or after the close-drag has been claimed. */
    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                swiping = false;
                ctl.beginTrack(e);
                return true;
            case MotionEvent.ACTION_MOVE:
                ctl.track(e);
                if (swiping) {
                    ctl.closeDrag(e.getRawY());
                } else if (downY - e.getY() > slop && downY - e.getY() > Math.abs(e.getX() - downX)) {
                    swiping = true;
                    ctl.beginCloseDrag(e.getRawY());
                }
                return true;
            case MotionEvent.ACTION_UP:
                ctl.track(e);
                if (swiping) ctl.endCloseDrag();
                else if (Math.abs(e.getY() - downY) < slop && Math.abs(e.getX() - downX) < slop) ctl.close();
                swiping = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (swiping) ctl.endCloseDrag();
                swiping = false;
                return true;
            default:
                return true;
        }
    }


    // ------------------------------------------------------------------ actions + inline reply
    private TextView pill(Context c, CharSequence label) {
        TextView b = tv(c, 13, Ui.WHITE, true, 1);
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(c, 12), Ui.dp(c, 7), Ui.dp(c, 12), Ui.dp(c, 7));
        b.setBackground(Ui.round(Ui.CIRCLE_OFF, Ui.dp(c, 16)));
        b.setClickable(true);
        return b;
    }

    private void hideIme(View v) {
        try {
            InputMethodManager imm = getContext().getSystemService(InputMethodManager.class);
            if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
        } catch (Throwable ignored) { }
        ctl.setFocusable(false);
    }

    private LinearLayout buildActions(Context c, Notification n, LinearLayout col) {
        if (n.actions == null || n.actions.length == 0) return null;
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final LinearLayout replyBox = new LinearLayout(c);
        replyBox.setOrientation(LinearLayout.HORIZONTAL);
        replyBox.setGravity(Gravity.CENTER_VERTICAL);
        replyBox.setVisibility(GONE);
        int count = 0;
        for (final Notification.Action act : n.actions) {
            if (count >= 3) break;
            if (act == null || TextUtils.isEmpty(act.title) || act.actionIntent == null) continue;
            count++;
            final RemoteInput[] ris = act.getRemoteInputs();
            final boolean reply = ris != null && ris.length > 0;
            TextView b = pill(c, act.title);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.rightMargin = Ui.dp(c, 8);
            row.addView(b, blp);
            if (reply) {
                final EditText et = new EditText(c);
                CharSequence hint = ris[0].getLabel();
                et.setHint(TextUtils.isEmpty(hint) ? "Reply" : hint);
                et.setHintTextColor(Ui.SUB);
                et.setTextColor(Ui.WHITE);
                et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                et.setMaxLines(3);
                et.setBackground(Ui.round(Ui.CIRCLE_OFF, Ui.dp(c, 16)));
                et.setPadding(Ui.dp(c, 12), Ui.dp(c, 7), Ui.dp(c, 12), Ui.dp(c, 7));
                TextView send = pill(c, "Send");
                send.setBackground(Ui.round(Ui.BLUE, Ui.dp(c, 16)));
                send.setOnClickListener(v -> {
                    CharSequence t = et.getText();
                    if (TextUtils.isEmpty(t)) return;
                    Intent fill = new Intent();
                    Bundle res = new Bundle();
                    res.putCharSequence(ris[0].getResultKey(), t.toString());
                    RemoteInput.addResultsToIntent(ris, fill, res);
                    try {
                        RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT);
                    } catch (Throwable ignored) { }
                    ctl.sendReply(act.actionIntent, fill);
                    et.setText("");
                    replyBox.setVisibility(GONE);
                    hideIme(et);
                });
                replyBox.addView(et, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                slp.leftMargin = Ui.dp(c, 8);
                replyBox.addView(send, slp);
                b.setOnClickListener(v -> {
                    boolean show = replyBox.getVisibility() != VISIBLE;
                    replyBox.setVisibility(show ? VISIBLE : GONE);
                    if (show) {
                        ctl.setFocusable(true);
                        et.requestFocus();
                        et.postDelayed(() -> {
                            try {
                                InputMethodManager imm = getContext().getSystemService(InputMethodManager.class);
                                if (imm != null) imm.showSoftInput(et, 0);
                            } catch (Throwable ignored) { }
                        }, 120);
                    } else {
                        hideIme(et);
                    }
                });
            } else {
                b.setOnClickListener(v -> ctl.runAction(act.actionIntent));
            }
        }
        if (count == 0) return null;
        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setVisibility(GONE); // hidden until the arrow is tapped
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(c, 10);
        panel.addView(row, rlp);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp2.topMargin = Ui.dp(c, 8);
        panel.addView(replyBox, blp2);
        col.addView(panel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return panel;
    }

    /** Small round button with a down arrow; rotates when expanded. */
    private static final class Chevron extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path();

        Chevron(Context c) {
            super(c);
            setBackground(Ui.round(Ui.CIRCLE_OFF, Ui.dp(c, 14)));
            paint.setColor(Ui.WHITE);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dp(c, 2));
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            setClickable(true);
        }

        @Override protected void onDraw(android.graphics.Canvas cv) {
            float w = getWidth(), h = getHeight(), s = w * 0.18f;
            path.reset();
            path.moveTo(w / 2 - s * 1.2f, h / 2 - s * 0.5f);
            path.lineTo(w / 2, h / 2 + s * 0.7f);
            path.lineTo(w / 2 + s * 1.2f, h / 2 - s * 0.5f);
            cv.drawPath(path, paint);
        }
    }

    // ------------------------------------------------------------------ card
    private static CharSequence str(Bundle ex, String key) {
        CharSequence s = ex == null ? null : ex.getCharSequence(key);
        return TextUtils.isEmpty(s) ? null : s;
    }

    private static TextView tv(Context c, int sp, int color, boolean bold, int maxLines) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setMaxLines(maxLines);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        return t;
    }

    private static ImageView rounded(Context c, Drawable d, int sizeDp, int radiusDp) {
        ImageView iv = new ImageView(c);
        iv.setImageDrawable(d);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        final float r = Ui.dp(c, radiusDp);
        iv.setClipToOutline(true);
        iv.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r);
            }
        });
        iv.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, sizeDp), Ui.dp(c, sizeDp)));
        return iv;
    }

    private final class Card extends LinearLayout {
        private final String key;
        private boolean dismissable;
        private float x0, y0;
        private boolean dragging;

        Card(Context c, StatusBarNotification sbn, boolean hide) {
            super(c);
            key = sbn.getKey();
            dismissable = sbn.isClearable();
            Notification n = sbn.getNotification();
            Bundle ex = n.extras;
            setOrientation(HORIZONTAL);
            setPadding(Ui.dp(c, 12), Ui.dp(c, 12), Ui.dp(c, 12), Ui.dp(c, 12));
            setBackground(Ui.round(Ui.TILE_BG, Ui.dp(c, 22)));
            setClickable(true);
            setOnClickListener(v -> ctl.open(sbn));

            String pkg = sbn.getPackageName();
            String label = pkg;
            Drawable icon = null;
            try {
                label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
                icon = pm.getUserBadgedIcon(pm.getApplicationIcon(pkg), sbn.getUser());
            } catch (Throwable ignored) { }
            if (icon == null) {
                try {
                    icon = n.getSmallIcon().loadDrawable(c);
                } catch (Throwable ignored) { }
            }
            ImageView ic = rounded(c, icon, 34, 8);
            ((LinearLayout.LayoutParams) ic.getLayoutParams()).rightMargin = Ui.dp(c, 10);
            addView(ic);

            CharSequence title, text;
            if (hide && n.visibility != Notification.VISIBILITY_PUBLIC) {
                title = "Notification";
                text = "Unlock to view";
            } else {
                title = str(ex, Notification.EXTRA_TITLE_BIG);
                if (title == null) title = str(ex, Notification.EXTRA_TITLE);
                text = str(ex, Notification.EXTRA_BIG_TEXT);
                if (text == null) text = str(ex, Notification.EXTRA_TEXT);
                if (text == null) text = str(ex, Notification.EXTRA_SUB_TEXT);
                if (title == null && text == null) text = n.tickerText; // nothing else to show: avoid a blank card
            }

            LinearLayout col = new LinearLayout(c);
            col.setOrientation(VERTICAL);
            LinearLayout top = new LinearLayout(c);
            top.setOrientation(HORIZONTAL);
            TextView app = tv(c, 12, Ui.SUB, false, 1);
            app.setText(label.toUpperCase());
            TextView time = tv(c, 12, Ui.SUB, false, 1);
            long ago = System.currentTimeMillis() - sbn.getPostTime();
            time.setText(ago < DateUtils.MINUTE_IN_MILLIS ? "now"
                    : DateUtils.getRelativeTimeSpanString(sbn.getPostTime(), System.currentTimeMillis(),
                            DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE));
            top.addView(app, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            top.addView(time, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            col.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            if (title != null) {
                TextView t = tv(c, 15, Ui.WHITE, true, 1);
                t.setText(title);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = Ui.dp(c, 4);
                col.addView(t, lp);
            }
            if (text != null) {
                TextView t = tv(c, 14, 0xE6FFFFFF, false, 4);
                t.setText(text);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = Ui.dp(c, 2);
                col.addView(t, lp);
            }
            final LinearLayout panel = hide ? null : buildActions(c, n, col);
            addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (!hide) {
                try {
                    Drawable big = n.getLargeIcon() == null ? null : n.getLargeIcon().loadDrawable(c);
                    if (big != null) {
                        ImageView bi = rounded(c, big, 40, 10);
                        ((LinearLayout.LayoutParams) bi.getLayoutParams()).leftMargin = Ui.dp(c, 10);
                        addView(bi);
                    }
                } catch (Throwable ignored) { }
            }

            if (panel != null) {
                final Chevron arrow = new Chevron(c);
                arrow.setOnClickListener(v -> {
                    boolean show = panel.getVisibility() != VISIBLE;
                    panel.setVisibility(show ? VISIBLE : GONE);
                    arrow.animate().rotation(show ? 180f : 0f).setDuration(150).start();
                });
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(c, 28), Ui.dp(c, 28));
                alp.leftMargin = Ui.dp(c, 10);
                alp.gravity = Gravity.TOP;
                addView(arrow, alp);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            float dx = e.getRawX() - x0;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    x0 = e.getRawX();
                    y0 = e.getRawY();
                    dragging = false;
                    setAlpha(0.85f);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(e.getRawY() - y0)) {
                        dragging = true;
                        setAlpha(1f);
                        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    if (dragging) {
                        float shift = dismissable ? dx : dx * 0.15f;
                        setTranslationX(shift);
                        setAlpha(dismissable ? 1f - Math.min(1f, Math.abs(dx) / (getWidth() * 0.9f)) : 1f);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    setAlpha(1f);
                    if (dragging) {
                        if (dismissable && Math.abs(dx) > getWidth() * 0.35f) {
                            float dir = dx > 0 ? 1f : -1f;
                            animate().translationX(dir * getWidth()).alpha(0f).setDuration(160)
                                    .withEndAction(() -> ctl.dismiss(key)).start();
                        } else {
                            animate().translationX(0f).alpha(1f).setDuration(160).start();
                        }
                    } else if (Math.abs(e.getRawY() - y0) < slop && Math.abs(dx) < slop) {
                        performClick();
                    }
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    setAlpha(1f);
                    if (dragging) animate().translationX(0f).alpha(1f).setDuration(160).start();
                    dragging = false;
                    return true;
                default:
                    return true;
            }
        }
    }
}
