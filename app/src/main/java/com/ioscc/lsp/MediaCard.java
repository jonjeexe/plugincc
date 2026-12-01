package com.ioscc.lsp;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.List;

import de.robv.android.xposed.XposedBridge;

/** iOS 16 style "Now Playing" card. */
final class MediaCard extends ViewGroup {
    private final ImageView art, prev, play, next, airplay;
    private final TextView title, artist;
    private final Icons.IconDrawable playIcon = new Icons.IconDrawable(Icons.PLAY, Ui.WHITE);
    private final Icons.IconDrawable pauseIcon = new Icons.IconDrawable(Icons.PAUSE, Ui.WHITE);
    private final MediaSessionManager msm;
    private MediaController cur;
    private boolean started;

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener = this::pick;
    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) { bind(); }
        @Override public void onMetadataChanged(MediaMetadata metadata) { bind(); }
        @Override public void onSessionDestroyed() { pick(null); }
    };

    MediaCard(Context c) {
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
        title = text(c, true);
        artist = text(c, false);
        prev = button(c, new Icons.IconDrawable(Icons.REW, Ui.WHITE));
        play = button(c, playIcon);
        next = button(c, new Icons.IconDrawable(Icons.FF, Ui.WHITE));
        airplay = button(c, new Icons.IconDrawable(Icons.AIRPLAY, Ui.SUB));
        airplay.setOnClickListener(v -> {
            ControlCenter cc = ControlCenter.get();
            if (cc != null) cc.sys.launch(new Intent("android.settings.CAST_SETTINGS"));
        });
        addView(airplay);
        addView(art);
        addView(title);
        addView(artist);
        addView(prev);
        addView(play);
        addView(next);
        prev.setOnClickListener(v -> { if (cur != null) cur.getTransportControls().skipToPrevious(); });
        next.setOnClickListener(v -> { if (cur != null) cur.getTransportControls().skipToNext(); });
        play.setOnClickListener(v -> {
            if (cur == null) return;
            PlaybackState s = cur.getPlaybackState();
            if (s != null && s.getState() == PlaybackState.STATE_PLAYING) cur.getTransportControls().pause();
            else cur.getTransportControls().play();
        });
        setOnClickListener(v -> {
            try {
                PendingIntent pi = cur == null ? null : cur.getSessionActivity();
                if (pi != null) {
                    pi.send();
                    ControlCenter cc = ControlCenter.get();
                    if (cc != null) cc.close();
                }
            } catch (Throwable ignored) { }
        });
        msm = c.getSystemService(MediaSessionManager.class);
        bind();
    }

    private TextView text(Context c, boolean bold) {
        TextView t = new TextView(c);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTextColor(bold ? Ui.WHITE : Ui.SUB);
        t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        return t;
    }

    private ImageView button(Context c, Icons.IconDrawable d) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(d);
        v.setClickable(true);
        int p = Ui.dp(c, 8);
        v.setPadding(p, p, p, p);
        return v;
    }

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
        CharSequence t = md == null ? null : md.getText(MediaMetadata.METADATA_KEY_TITLE);
        CharSequence a = md == null ? null : md.getText(MediaMetadata.METADATA_KEY_ARTIST);
        title.setText(cur == null || TextUtils.isEmpty(t) ? "Not Playing" : t);
        artist.setText(a == null ? "" : a);
        Bitmap bm = null;
        if (md != null) {
            bm = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (bm == null) bm = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (bm == null) bm = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        }
        if (bm != null) {
            art.setImageBitmap(bm);
            art.setBackground(null);
        } else {
            art.setImageDrawable(new Icons.IconDrawable(Icons.NOTE, Ui.WHITE));
            art.setPadding(Ui.dp(getContext(), 8), Ui.dp(getContext(), 8), Ui.dp(getContext(), 8), Ui.dp(getContext(), 8));
            art.setBackground(Ui.round(Ui.CIRCLE_OFF, Ui.dp(getContext(), 10)));
        }
        boolean playing = st != null && st.getState() == PlaybackState.STATE_PLAYING;
        play.setImageDrawable(playing ? pauseIcon : playIcon);
        float alpha = cur == null ? 0.4f : 1f;
        prev.setAlpha(alpha);
        play.setAlpha(alpha);
        next.setAlpha(alpha);
    }

    @Override protected void onMeasure(int wms, int hms) {
        int w = MeasureSpec.getSize(wms), h = MeasureSpec.getSize(hms);
        setMeasuredDimension(w, h);
        int s = Math.min(w, h);
        int pad = (int) (s * 0.09f);
        int artS = (int) (s * 0.24f);
        int btn = (int) (s * 0.27f);
        art.measure(MeasureSpec.makeMeasureSpec(artS, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(artS, MeasureSpec.EXACTLY));
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, s * 0.085f);
        artist.setTextSize(TypedValue.COMPLEX_UNIT_PX, s * 0.07f);
        int tw = MeasureSpec.makeMeasureSpec(w - 2 * pad, MeasureSpec.EXACTLY);
        title.measure(tw, MeasureSpec.makeMeasureSpec((int) (s * 0.12f), MeasureSpec.EXACTLY));
        artist.measure(tw, MeasureSpec.makeMeasureSpec((int) (s * 0.10f), MeasureSpec.EXACTLY));
        int apS = MeasureSpec.makeMeasureSpec((int) (s * 0.22f), MeasureSpec.EXACTLY);
        airplay.measure(apS, apS);
        int bm = MeasureSpec.makeMeasureSpec(btn, MeasureSpec.EXACTLY);
        prev.measure(bm, bm);
        play.measure(bm, bm);
        next.measure(bm, bm);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, h = b - t, s = Math.min(w, h);
        int pad = (int) (s * 0.09f);
        art.layout(pad, pad, pad + art.getMeasuredWidth(), pad + art.getMeasuredHeight());
        int ap = airplay.getMeasuredWidth();
        int apT = pad + art.getMeasuredHeight() / 2 - ap / 2;
        airplay.layout(w - pad - ap + ap / 5, apT, w - pad + ap / 5, apT + ap);
        int ty = (int) (s * 0.40f);
        title.layout(pad, ty, w - pad, ty + title.getMeasuredHeight());
        int ay = ty + title.getMeasuredHeight();
        artist.layout(pad, ay, w - pad, ay + artist.getMeasuredHeight());
        int btn = prev.getMeasuredWidth();
        int by = h - pad / 2 - btn;
        int[] cx = {(int) (w * 0.20f), w / 2, (int) (w * 0.80f)};
        ImageView[] bs = {prev, play, next};
        for (int i = 0; i < 3; i++) {
            bs[i].layout(cx[i] - btn / 2, by, cx[i] + btn / 2, by + btn);
        }
    }
}
