package com.ioscc.lsp;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

import de.robv.android.xposed.XposedBridge;

/**
 * Wide "Now Playing" card pinned at the top of the notification panel: artwork, title / artist,
 * previous / play-pause / next and a seekable progress bar with elapsed and total time.
 * Hidden (GONE) while nothing is playing.
 */
final class NowPlayingCard extends ViewGroup {
    private final ImageView art, prev, play, next;
    private final TextView title, artist, tNow, tTotal;
    private final Track track;
    private final Icons.IconDrawable playIcon = new Icons.IconDrawable(Icons.PLAY, Ui.WHITE);
    private final Icons.IconDrawable pauseIcon = new Icons.IconDrawable(Icons.PAUSE, Ui.WHITE);
    private final MediaSessionManager msm;
    private final Handler h = new Handler(Looper.getMainLooper());
    private MediaController cur;
    private boolean started, seeking;
    private long duration;
    private Runnable onActiveChanged;
    private Bitmap lastArt;

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener = this::pick;
    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) { bind(); }
        @Override public void onMetadataChanged(MediaMetadata metadata) { bind(); }
        @Override public void onSessionDestroyed() { pick(null); }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateProgress();
            if (started && isPlaying()) h.postDelayed(this, 500);
        }
    };

    NowPlayingCard(Context c) {
        super(c);
        setClickable(true);
        setBackground(Ui.round(Ui.TILE_BG, Ui.dp(c, 26)));
        art = new ImageView(c);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setClipToOutline(true);
        art.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), v.getWidth() * 0.2f);
            }
        });
        title = text(c, 18, true);
        artist = text(c, 14, false);
        tNow = text(c, 12, false);
        tTotal = text(c, 12, false);
        tTotal.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        prev = button(c, new Icons.IconDrawable(Icons.REW, Ui.WHITE));
        play = button(c, playIcon);
        next = button(c, new Icons.IconDrawable(Icons.FF, Ui.WHITE));
        track = new Track(c);
        addView(art);
        addView(title);
        addView(artist);
        addView(prev);
        addView(play);
        addView(next);
        addView(tNow);
        addView(track);
        addView(tTotal);
        prev.setOnClickListener(v -> { if (cur != null) cur.getTransportControls().skipToPrevious(); });
        next.setOnClickListener(v -> { if (cur != null) cur.getTransportControls().skipToNext(); });
        play.setOnClickListener(v -> {
            if (cur == null) return;
            if (isPlaying()) cur.getTransportControls().pause();
            else cur.getTransportControls().play();
        });
        setOnClickListener(v -> {
            try {
                PendingIntent pi = cur == null ? null : cur.getSessionActivity();
                if (pi != null) {
                    pi.send();
                    NotificationCenter nc = NotificationCenter.get();
                    if (nc != null) nc.close();
                }
            } catch (Throwable ignored) { }
        });
        msm = c.getSystemService(MediaSessionManager.class);
        setVisibility(GONE);
    }

    void setOnActiveChanged(Runnable r) { onActiveChanged = r; }

    boolean isActive() { return getVisibility() == VISIBLE; }

    private boolean isPlaying() {
        PlaybackState s = cur == null ? null : cur.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    private TextView text(Context c, int sp, boolean bold) {
        TextView t = new TextView(c);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTextColor(bold ? Ui.WHITE : Ui.SUB);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        return t;
    }

    private ImageView button(Context c, Icons.IconDrawable d) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(d);
        v.setClickable(true);
        int p = Ui.dp(c, 10);
        v.setPadding(p, p, p, p);
        return v;
    }

    // ------------------------------------------------------------------ sessions
    void start() {
        if (started || msm == null) return;
        started = true;
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, (ComponentName) null);
            pick(msm.getActiveSessions((ComponentName) null));
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    void stop() {
        if (!started) return;
        started = false;
        h.removeCallbacks(tick);
        try {
            msm.removeOnActiveSessionsChangedListener(sessionsListener);
        } catch (Throwable ignored) { }
        if (cur != null) {
            try {
                cur.unregisterCallback(callback);
            } catch (Throwable ignored) { }
            cur = null;
        }
    }

    private void pick(List<MediaController> list) {
        if (list == null) {
            try {
                list = msm.getActiveSessions((ComponentName) null);
            } catch (Throwable t) {
                list = null;
            }
        }
        MediaController best = null;
        if (list != null) {
            for (MediaController mc : list) {
                PlaybackState s = mc.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) {
                    best = mc;
                    break;
                }
                if (best == null) best = mc;
            }
        }
        if (cur != null && (best == null || !cur.getSessionToken().equals(best.getSessionToken()))) {
            try {
                cur.unregisterCallback(callback);
            } catch (Throwable ignored) { }
        }
        if (best != null && (cur == null || !cur.getSessionToken().equals(best.getSessionToken()))) {
            try {
                best.registerCallback(callback);
            } catch (Throwable ignored) { }
        }
        cur = best;
        bind();
    }

    private void bind() {
        MediaMetadata md = cur == null ? null : cur.getMetadata();
        PlaybackState st = cur == null ? null : cur.getPlaybackState();
        boolean active = cur != null && st != null && st.getState() != PlaybackState.STATE_NONE
                && st.getState() != PlaybackState.STATE_STOPPED;
        int vis = active ? VISIBLE : GONE;
        boolean changed = getVisibility() != vis;
        setVisibility(vis);
        if (changed && onActiveChanged != null) onActiveChanged.run();
        if (!active) return;

        CharSequence t = md == null ? null : md.getText(MediaMetadata.METADATA_KEY_TITLE);
        CharSequence a = md == null ? null : md.getText(MediaMetadata.METADATA_KEY_ARTIST);
        title.setText(TextUtils.isEmpty(t) ? "Not Playing" : t);
        artist.setText(a == null ? "" : a);
        duration = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        Bitmap bm = null;
        if (md != null) {
            bm = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (bm == null) bm = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (bm == null) bm = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        }
        if (bm != lastArt) {
            lastArt = bm;
            if (bm != null) {
                art.setImageBitmap(bm);
                art.setPadding(0, 0, 0, 0);
                art.setBackground(null);
                tint(bm);
            } else {
                art.setImageDrawable(new Icons.IconDrawable(Icons.NOTE, Ui.WHITE));
                int p = Ui.dp(getContext(), 10);
                art.setPadding(p, p, p, p);
                art.setBackground(Ui.round(Ui.CIRCLE_OFF, Ui.dp(getContext(), 10)));
                setBackground(Ui.round(Ui.TILE_BG, Ui.dp(getContext(), 26)));
            }
        }
        play.setImageDrawable(isPlaying() ? pauseIcon : playIcon);
        h.removeCallbacks(tick);
        updateProgress();
        if (started && isPlaying()) h.postDelayed(tick, 500);
    }

    /** Card background picks up the artwork colour, like the reference. */
    private void tint(Bitmap bm) {
        try {
            int px = Bitmap.createScaledBitmap(bm, 1, 1, true).getPixel(0, 0);
            int c = (0xA6 << 24) | (px & 0xFFFFFF);
            setBackground(Ui.round(c, Ui.dp(getContext(), 26)));
        } catch (Throwable ignored) { }
    }

    private void updateProgress() {
        if (seeking) return;
        PlaybackState st = cur == null ? null : cur.getPlaybackState();
        if (st == null) return;
        long pos = st.getPosition();
        if (st.getState() == PlaybackState.STATE_PLAYING) {
            pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime()) * st.getPlaybackSpeed());
        }
        if (pos < 0) pos = 0;
        if (duration > 0 && pos > duration) pos = duration;
        track.setFraction(duration > 0 ? pos / (float) duration : 0f);
        tNow.setText(fmt(pos));
        tTotal.setText(duration > 0 ? fmt(duration) : "");
    }

    private static String fmt(long ms) {
        long s = ms / 1000;
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60);
    }

    // ------------------------------------------------------------------ layout
    @Override protected void onMeasure(int wms, int hms) {
        Context c = getContext();
        int w = MeasureSpec.getSize(wms);
        int h = Ui.dp(c, 152);
        setMeasuredDimension(w, h);
        int pad = Ui.dp(c, 16);
        int artS = Ui.dp(c, 52);
        art.measure(MeasureSpec.makeMeasureSpec(artS, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(artS, MeasureSpec.EXACTLY));
        int tw = MeasureSpec.makeMeasureSpec(w - pad * 2 - artS - Ui.dp(c, 14), MeasureSpec.EXACTLY);
        title.measure(tw, MeasureSpec.makeMeasureSpec(Ui.dp(c, 24), MeasureSpec.EXACTLY));
        artist.measure(tw, MeasureSpec.makeMeasureSpec(Ui.dp(c, 20), MeasureSpec.EXACTLY));
        int b = MeasureSpec.makeMeasureSpec(Ui.dp(c, 46), MeasureSpec.EXACTLY);
        prev.measure(b, b);
        play.measure(b, b);
        next.measure(b, b);
        int timeW = MeasureSpec.makeMeasureSpec(Ui.dp(c, 44), MeasureSpec.EXACTLY);
        int rowH = MeasureSpec.makeMeasureSpec(Ui.dp(c, 24), MeasureSpec.EXACTLY);
        tNow.measure(timeW, rowH);
        tTotal.measure(timeW, rowH);
        track.measure(MeasureSpec.makeMeasureSpec(w - pad * 2 - Ui.dp(c, 88), MeasureSpec.EXACTLY), rowH);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        Context c = getContext();
        int w = r - l, pad = Ui.dp(c, 16);
        int artS = art.getMeasuredWidth();
        art.layout(pad, pad, pad + artS, pad + artS);
        int tx = pad + artS + Ui.dp(c, 14);
        int ty = pad + Ui.dp(c, 4);
        title.layout(tx, ty, tx + title.getMeasuredWidth(), ty + title.getMeasuredHeight());
        int ay = ty + title.getMeasuredHeight();
        artist.layout(tx, ay, tx + artist.getMeasuredWidth(), ay + artist.getMeasuredHeight());
        int bs = prev.getMeasuredWidth();
        int by = Ui.dp(c, 70);
        int[] cx = {(int) (w * 0.27f), w / 2, (int) (w * 0.73f)};
        ImageView[] bv = {prev, play, next};
        for (int i = 0; i < 3; i++) bv[i].layout(cx[i] - bs / 2, by, cx[i] + bs / 2, by + bs);
        int ry = Ui.dp(c, 118);
        int rh = Ui.dp(c, 24);
        tNow.layout(pad, ry, pad + Ui.dp(c, 44), ry + rh);
        tTotal.layout(w - pad - Ui.dp(c, 44), ry, w - pad, ry + rh);
        track.layout(pad + Ui.dp(c, 44), ry, w - pad - Ui.dp(c, 44), ry + rh);
    }

    /** Thin rounded progress bar; tap or drag to seek. */
    private final class Track extends View {
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), fg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float frac;

        Track(Context c) {
            super(c);
            bg.setColor(0x4DFFFFFF);
            fg.setColor(Ui.WHITE);
        }

        void setFraction(float f) {
            frac = Math.max(0f, Math.min(1f, f));
            invalidate();
        }

        @Override protected void onDraw(Canvas cv) {
            float h = Ui.dp(getContext(), 8), top = (getHeight() - h) / 2f, rad = h / 2f;
            float inset = Ui.dp(getContext(), 8);
            r.set(inset, top, getWidth() - inset, top + h);
            cv.drawRoundRect(r, rad, rad, bg);
            float end = r.left + Math.max(h, r.width() * frac);
            r.set(inset, top, Math.min(end, r.right), top + h);
            cv.drawRoundRect(r, rad, rad, fg);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (duration <= 0 || cur == null) return true;
            float inset = Ui.dp(getContext(), 8);
            float f = Math.max(0f, Math.min(1f, (e.getX() - inset) / Math.max(1f, getWidth() - 2 * inset)));
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    seeking = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    // fall through
                case MotionEvent.ACTION_MOVE:
                    setFraction(f);
                    tNow.setText(fmt((long) (f * duration)));
                    return true;
                case MotionEvent.ACTION_UP:
                    seeking = false;
                    try {
                        cur.getTransportControls().seekTo((long) (f * duration));
                    } catch (Throwable ignored) { }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    seeking = false;
                    updateProgress();
                    return true;
                default:
                    return true;
            }
        }
    }
}
