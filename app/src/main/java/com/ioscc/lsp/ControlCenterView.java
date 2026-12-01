package com.ioscc.lsp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;

/** Full-screen iOS 16 style Control Center. Everything is built in code. */
final class ControlCenterView extends FrameLayout {
    private static final int FIXED = 4; // connectivity, media, brightness, volume
    /** col, row, colSpan, rowSpan for the 7 customisable slots (see TileLayout). */
    private static final int[][] POS = {{0, 2, 1, 1}, {1, 2, 1, 1}, {0, 3, 2, 1},
                        {0, 4, 1, 1}, {1, 4, 1, 1}, {2, 4, 1, 1}, {3, 4, 1, 1},
            {0, 5, 1, 1}, {1, 5, 1, 1}, {2, 5, 1, 1}, {3, 5, 1, 1}};
    /**
     * Landscape: 6 columns x 4 rows.
     * cols 4-5: connectivity card on top of media card. cols 2-3: rotation, mirror, focus pill, brightness, volume.
     * cols 0-1: the other 8 slots as 4 rows of 2 (full height).
     */
    private static final int[] L_QUAD = {4, 0, 2, 2}, L_MEDIA = {4, 2, 2, 2},
            L_BRIGHT = {2, 2, 1, 2}, L_VOL = {3, 2, 1, 2};
    private static final int[][] L_POS = {{2, 0, 1, 1}, {3, 0, 1, 1}, {2, 1, 2, 1},
            {0, 0, 1, 1}, {1, 0, 1, 1}, {0, 1, 1, 1}, {1, 1, 1, 1},
            {0, 2, 1, 1}, {1, 2, 1, 1}, {0, 3, 1, 1}, {1, 3, 1, 1}};
    private static final Uri BRIGHT_URI = Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS);

    private static final class Bound {
        final RoundToggle v;
        final Tiles.Def d;
        final boolean dynamic;
        Bound(RoundToggle v, Tiles.Def d, boolean dynamic) { this.v = v; this.d = d; this.dynamic = dynamic; }
    }

    private final ControlCenter ctl;
    private final SystemControls sys;
    private final ColorDrawable dim = new ColorDrawable(0xFF000000);
    private final Grid grid;
    private final android.view.View status;
    private final StatusRow statusRow;
    private final StatusMorph morph;
    private StatusSnap.Part snapIcons, snapClock;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayList<Tiles.Def> defs;
    private final HashMap<String, Tiles.Def> byId = new HashMap<>();
    private final ArrayList<Bound> bound = new ArrayList<>();
    private final SliderView bright, vol;
    private final MediaCard media;
    private TileEditorView editor;

    // cascade wave: every tile is a spring chasing its own delayed target
    private static final float CASCADE = 0.50f;   // share of the pull used for staggering
    private static final float SPRING_K = 420f;   // stiffness
    private static final float SPRING_C = 24f;    // damping (~0.59 ratio: soft flag-like bounce)
    private float[] tx = new float[0], tv = new float[0], tgt = new float[0];
    private float lastP;
    private boolean springRunning;
    private long lastNs;

    private float downX, downY;
    private boolean swiping, ignoreGesture;
    private final int slop;
    private int statusTop;

    ControlCenterView(Context c, ControlCenter ctl) {
        super(c);
        this.ctl = ctl;
        this.sys = ctl.sys;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        android.graphics.Rect wb = c.getSystemService(android.view.WindowManager.class)
                .getCurrentWindowMetrics().getBounds();
        boolean land0 = wb.width() > wb.height();
        statusTop = Ui.statusBarHeight(c) + Ui.dp(c, land0 ? 12 : 90);
        dim.setAlpha(0);
        setBackground(dim);
        defs = Tiles.build(sys);
        for (Tiles.Def d : defs) byId.put(d.id, d);

        grid = new Grid(c);
        addView(grid, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        snapIcons = StatusSnap.capture(c, "system_icons", "status_bar_end_side_content", "statusIcons");
        snapClock = snapIcons == null ? null : StatusSnap.capture(c, "clock");
        if (snapIcons != null) {
            int[] ext = gridExtent(c, wb.width(), wb.height(), statusTop);
            // header row sits just above the tiles, lined up with the grid's left/right edges
            morph = new StatusMorph(c, snapIcons, snapClock, statusTop - Ui.dp(c, 14), ext[1], ext[2]);
            statusRow = null;
            status = morph;
        } else {
            statusRow = new StatusRow(c);
            morph = null;
            status = statusRow;
        }
        addView(status, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, statusTop + Ui.dp(c, 10), Gravity.TOP));

        QuadCard q1 = new QuadCard(c,
                make(byId.get("airplane"), RoundToggle.CIRCLE, false),
                make(byId.get("data"), RoundToggle.CIRCLE, false),
                make(byId.get("wifi"), RoundToggle.CIRCLE, false),
                make(byId.get("bt"), RoundToggle.CIRCLE, false));
        media = new MediaCard(c);
        bright = new SliderView(c, Icons.SUN);
        vol = new SliderView(c, Icons.SPEAKER);

        grid.add(q1, new int[]{0, 0, 2, 2}, L_QUAD);
        grid.add(media, new int[]{2, 0, 2, 2}, L_MEDIA);
        grid.add(bright, new int[]{2, 2, 1, 2}, L_BRIGHT);
        grid.add(vol, new int[]{3, 2, 1, 2}, L_VOL);
        buildSlots();

        bright.setListener(new SliderView.Listener() {
            @Override public void onChange(float value) { sys.setBrightness(value, false); }
            @Override public void onDone(float value) { sys.setBrightness(value, true); }
        });
        vol.setListener(new SliderView.Listener() {
            @Override public void onChange(float value) { sys.setVolume(value); }
            @Override public void onDone(float value) { sys.setVolume(value); }
        });

        setProgress(0f);

        setOnApplyWindowInsetsListener((v, ins) -> {
            insetTop = ins.getInsets(android.view.WindowInsets.Type.statusBars()
                    | android.view.WindowInsets.Type.displayCutout()).top;
            requestLayout();
            return ins;
        });
    }

    // ------------------------------------------------------------------ orientation
    private int insetTop;

    /** Grid geometry for a W x H window: {unit, left edge, right edge}. Same maths as Grid.onMeasure. */
    private static int[] gridExtent(Context c, int W, int H, int statusTop) {
        boolean land = W > H;
        int cols = land ? 6 : 4, rows = land ? 4 : 6;
        int g = Ui.dp(c, 12), pad = Ui.dp(c, 20);
        int top = statusTop + Ui.dp(c, land ? 8 : 16);
        int bottom = Ui.dp(c, land ? 16 : 24);
        int u = Math.min((W - 2 * pad - (cols - 1) * g) / cols, (H - top - bottom - (rows - 1) * g) / rows);
        int left0 = (W - (cols * u + (cols - 1) * g)) / 2;
        return new int[]{u, left0, left0 + cols * u + (cols - 1) * g};
    }

    /** Header height above the grid: tall in portrait, just the status bar in landscape. */
    @Override protected void onMeasure(int wms, int hms) {
        int W = MeasureSpec.getSize(wms), H = MeasureSpec.getSize(hms);
        Context c = getContext();
        statusTop = Math.max(insetTop, Ui.statusBarHeight(c)) + Ui.dp(c, W > H ? 12 : 90);
        status.getLayoutParams().height = statusTop + Ui.dp(c, 10);
        super.onMeasure(wms, hms);
    }

    // ------------------------------------------------------------------ tiles
    private RoundToggle make(Tiles.Def d, int shape, boolean dynamic) {
        RoundToggle t = new RoundToggle(getContext(), d.icon, shape, d.onBg, d.onFg, d.label);
        if (d.state != null) {
            t.setOnClickListener(v -> toggle(t, d));
        } else {
            t.setOnClickListener(v -> sys.launch(d.launch.get()));
        }
        if (d.longAction != null) t.setOnLongClickListener(v -> longPress(d.longAction));
        bound.add(new Bound(t, d, dynamic));
        return t;
    }

    /** (Re)creates the 7 customisable slots from the saved layout. Empty slots stay empty. */
    private void buildSlots() {
        for (Iterator<Bound> it = bound.iterator(); it.hasNext(); ) {
            if (it.next().dynamic) it.remove();
        }
                SystemTiles.append(defs, getContext());
        for (Tiles.Def d : defs) byId.put(d.id, d);
        grid.truncate(FIXED);
        String[] ids = TileLayout.load(getContext());
        for (int i = 0; i < TileLayout.SLOTS; i++) {
            Tiles.Def d = byId.get(ids[i]);
            if (d == null) continue;
            RoundToggle t = make(d, i == 2 ? RoundToggle.PILL : RoundToggle.SQUIRCLE, true);
            int[] p = POS[i];
            grid.add(t, p, L_POS[i]);
        }
        refreshToggles();
        settleTiles();
    }

    private final Runnable lateRefresh = this::refreshToggles;

    private void toggle(RoundToggle t, Tiles.Def d) {
        boolean next = !t.isActive();
        t.setActive(next, true);
        d.set.accept(next);
        main.removeCallbacks(lateRefresh);
        main.postDelayed(lateRefresh, 1500); // safety net; broadcasts normally update us sooner
    }

    private boolean longPress(String action) {
        sys.launch(new Intent(action));
        return true;
    }

    void refreshToggles() {
        try {
            for (Bound b : bound) {
                if (b.d.state != null) b.v.setActive(b.d.state.getAsBoolean(), true);
            }
        } catch (Throwable t) {
            de.robv.android.xposed.XposedBridge.log(t);
        }
    }

    private void refreshBrightness() {
        try {
            bright.setValue(sys.brightness());
        } catch (Throwable ignored) { }
    }

    private void refreshVolume() {
        try {
            vol.setValue(sys.volume());
        } catch (Throwable ignored) { }
    }

    private void updateStatus() {
        try {
            int[] b = sys.battery();
            if (morph != null) morph.setStatus(b[0]);
            else statusRow.set(sys.cellLevel(), sys.wifi(), sys.wifiConnected(), b[0], b[1] == 1);
        } catch (Throwable ignored) { }
    }

    void refresh() {
        refreshToggles();
        refreshBrightness();
        refreshVolume();
        updateStatus();
    }

    // ------------------------------------------------------------------ edit mode
    private void enterEdit() {
        if (editor != null) return;
        ignoreGesture = true; // the finger is still down: swallow the rest of this gesture
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        grid.setVisibility(INVISIBLE);
                SystemTiles.append(defs, getContext());
        editor = new TileEditorView(getContext(), defs, statusTop, this::exitEdit);
        addView(editor, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        status.bringToFront();
    }

    private void exitEdit() {
        if (editor == null) return;
        removeView(editor);
        editor = null;
        grid.setVisibility(VISIBLE);
        buildSlots();
    }

    private final Runnable longPressRun = () -> {
        if (!swiping && editor == null) enterEdit();
    };

    // ------------------------------------------------------------------ lifecycle
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String a = intent.getAction();
            if (Intent.ACTION_BATTERY_CHANGED.equals(a)) {
                updateStatus();
            } else if ("android.media.VOLUME_CHANGED_ACTION".equals(a)) {
                refreshVolume();
            } else {
                refreshToggles();
                updateStatus();
            }
        }
    };
    private final ContentObserver observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange, Uri uri) {
            if (BRIGHT_URI.equals(uri)) refreshBrightness();
            else refreshToggles();
        }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateStatus();
            main.postDelayed(this, 3000);
        }
    };

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        StatusSnap.hide(snapIcons);
        StatusSnap.hide(snapClock);
        IntentFilter f = new IntentFilter();
        f.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
        f.addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED);
        f.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED);
        f.addAction(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
        f.addAction("android.media.VOLUME_CHANGED_ACTION");
        f.addAction(android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED);
        try {
            getContext().registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED);
        } catch (Throwable ignored) { }
        try {
            getContext().getContentResolver().registerContentObserver(BRIGHT_URI, false, observer);
            getContext().getContentResolver().registerContentObserver(
                    Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION), false, observer);
        } catch (Throwable ignored) { }
        sys.startTorchWatch(this::refreshToggles);
        media.start();
        refresh();
        main.postDelayed(tick, 3000);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(frame);
        springRunning = false;
        StatusSnap.restore(snapIcons);
        StatusSnap.restore(snapClock);
        main.removeCallbacksAndMessages(null);
        try {
            getContext().unregisterReceiver(receiver);
        } catch (Throwable ignored) { }
        try {
            getContext().getContentResolver().unregisterContentObserver(observer);
        } catch (Throwable ignored) { }
        sys.stopTorchWatch();
        media.stop();
    }

    // ------------------------------------------------------------------ open/close visuals
    void setProgress(float p) {
        float over = Math.max(0f, p - 1f);   // rubber-band over-pull: stretch the grid a little
        grid.setPivotX(getWidth() / 2f);
        grid.setPivotY(Ui.statusBarHeight(getContext()));
        grid.setScaleY(1f + over * 0.5f);
        grid.setScaleX(1f - over * 0.1f);
        // over-pull: tiles move down a little, like extra top padding, then spring back
        grid.setTranslationY(over * Ui.dp(getContext(), 380));
        p = Ui.clamp(p, 0f, 1f);
        lastP = p;
        dim.setAlpha((int) (p * 120));
        grid.setAlpha(Ui.clamp(p * 3f, 0f, 1f));
        if (morph != null) morph.setProgress(p);
        else status.setAlpha(p);
        retarget();
    }

    // ------------------------------------------------------------------ cascade wave
    private void ensureArrays() {
        int n = grid.count();
        if (tx.length != n) {
            tx = new float[n];
            tv = new float[n];
            tgt = new float[n];
        }
    }

    /** Each tile starts later the further it is from the top-right corner. */
    private void retarget() {
        ensureArrays();
        for (int i = 0; i < tgt.length; i++) {
            tgt[i] = Ui.clamp((lastP - grid.delay(i) * CASCADE) / (1f - CASCADE), 0f, 1f);
        }
        if (!springRunning) {
            springRunning = true;
            lastNs = 0;
            postOnAnimation(frame);
        }
    }

    /** Jump every tile to its target without animating (after a rebuild of the grid). */
    private void settleTiles() {
        ensureArrays();
        for (int i = 0; i < tgt.length; i++) {
            tgt[i] = Ui.clamp((lastP - grid.delay(i) * CASCADE) / (1f - CASCADE), 0f, 1f);
            tx[i] = tgt[i];
            tv[i] = 0f;
            applyTile(i, tx[i]);
        }
    }

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            long now = System.nanoTime();
            float dt = lastNs == 0 ? 1f / 60f : Math.min((now - lastNs) / 1e9f, 0.032f);
            lastNs = now;
            ensureArrays();
            boolean moving = false;
            for (int i = 0; i < tx.length; i++) {
                float a = SPRING_K * (tgt[i] - tx[i]) - SPRING_C * tv[i];
                tv[i] += a * dt;
                tx[i] += tv[i] * dt;
                if (Math.abs(tgt[i] - tx[i]) < 0.002f && Math.abs(tv[i]) < 0.02f) {
                    tx[i] = tgt[i];
                    tv[i] = 0f;
                } else {
                    moving = true;
                }
                applyTile(i, tx[i]);
            }
            if (moving) postOnAnimation(this);
            else springRunning = false;
        }
    };

    /**
     * Flag physics. x: 0 = pulled into the top-right corner (the "pole"), 1 = in place, slightly above 1 while
     * the spring overshoots. Every tile is scaled towards the corner by its own amount, so lower rows lag,
     * the grid first looks compressed, then unfurls; spring velocity adds a sideways drag and a small tilt.
     */
    private void applyTile(int i, float x) {
        View v = grid.kid(i);
        if (v == null) return;
        Context c = getContext();
        float s = 0.74f + 0.26f * x;
        float px = getWidth() - Ui.dp(c, 28), py = Ui.statusBarHeight(c);
        float vel = Ui.clamp(i < tv.length ? tv[i] : 0f, -5f, 5f);
        float d = grid.delay(i);
        v.setTranslationX((grid.cx(i) - px) * (s - 1f) + vel * Ui.dp(c, 3.5f) * (0.4f + d));
        v.setTranslationY((grid.cy(i) - py) * (s - 1f) - vel * Ui.dp(c, 1.5f) * d);
        v.setRotation(-vel * 1.4f * (0.3f + d));
        v.setScaleX(s);
        v.setScaleY(s);
        v.setAlpha(Ui.clamp(x * 1.8f, 0f, 1f));
    }

    // ------------------------------------------------------------------ gestures
    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (editor != null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                swiping = false;
                ctl.beginTrack(e);
                break;
            case MotionEvent.ACTION_MOVE:
                ctl.track(e);
                float dy = downY - e.getY();
                if (!swiping && dy > slop && dy > Math.abs(e.getX() - downX)) {
                    swiping = true;
                    main.removeCallbacks(longPressRun);
                    ctl.beginCloseDrag(e.getRawY());
                    return true;
                }
                break;
            default:
                break;
        }
        return false;
    }

    /** Only reached for touches on empty space (every tile consumes its own). */
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (ignoreGesture) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) ignoreGesture = false;
            return true;
        }
        if (editor != null) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                swiping = false;
                ctl.beginTrack(e);
                main.postDelayed(longPressRun, ViewConfiguration.getLongPressTimeout());
                return true;
            case MotionEvent.ACTION_MOVE:
                ctl.track(e);
                if (Math.abs(e.getY() - downY) > slop || Math.abs(e.getX() - downX) > slop) {
                    main.removeCallbacks(longPressRun);
                }
                if (swiping) {
                    ctl.closeDrag(e.getRawY());
                } else if (downY - e.getY() > slop && downY - e.getY() > Math.abs(e.getX() - downX)) {
                    swiping = true;
                    ctl.beginCloseDrag(e.getRawY());
                }
                return true;
            case MotionEvent.ACTION_UP:
                main.removeCallbacks(longPressRun);
                ctl.track(e);
                if (swiping) ctl.endCloseDrag();
                else if (Math.abs(e.getY() - downY) < slop && Math.abs(e.getX() - downX) < slop) ctl.close();
                swiping = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                main.removeCallbacks(longPressRun);
                if (swiping) ctl.endCloseDrag();
                swiping = false;
                return true;
            default:
                return true;
        }
    }

    // ------------------------------------------------------------------ layout containers
    /** Positions cards on the 4-column iOS grid. */
    private final class Grid extends ViewGroup {
        private final ArrayList<View> kids = new ArrayList<>();
        private final ArrayList<int[]> specs = new ArrayList<>();
        private final ArrayList<int[]> lands = new ArrayList<>();
        private final ArrayList<int[]> rects = new ArrayList<>();

        Grid(Context c) {
            super(c);
            setClipChildren(false); // sliders may stretch past their cell (rubber band)
        }

        int count() { return kids.size(); }

        View kid(int i) { return i < kids.size() ? kids.get(i) : null; }

        float cx(int i) { int[] r = rects.get(i); return (r[0] + r[2]) / 2f; }

        float cy(int i) { int[] r = rects.get(i); return (r[1] + r[3]) / 2f; }

        /** 0..1 stagger: 0 at the top-right corner, 1 at the far bottom-left. */
        float delay(int i) {
            if (i >= rects.size() || getWidth() == 0 || getHeight() == 0) return 0f;
            int[] r = rects.get(i);
            float cx = (r[0] + r[2]) / 2f, cy = (r[1] + r[3]) / 2f;
            float dx = 1f - cx / getWidth();   // 0 on the right edge
            dx = 1f - dx;                      // 0 right .. 1 left
            float dy = (cy - statusTop) / Math.max(1f, getHeight() - statusTop);
            return Ui.clamp(0.7f * dy + 0.3f * dx, 0f, 1f);
        }

        void add(View v, int[] portrait, int[] landscape) {
            kids.add(v);
            specs.add(portrait);
            lands.add(landscape);
            rects.add(new int[4]);
            addView(v);
        }

        @Override protected void onMeasure(int wms, int hms) {
            int W = MeasureSpec.getSize(wms), H = MeasureSpec.getSize(hms);
            setMeasuredDimension(W, H);
            boolean land = W > H;
            int g = Ui.dp(getContext(), 12);
            int top = statusTop + Ui.dp(getContext(), land ? 8 : 16);
            int[] ext = gridExtent(getContext(), W, H, statusTop);
            int u = ext[0], left0 = ext[1];
            for (int i = 0; i < kids.size(); i++) {
                int[] s = land ? lands.get(i) : specs.get(i);
                int l = left0 + s[0] * (u + g);
                int t = top + s[1] * (u + g);
                int w = s[2] * u + (s[2] - 1) * g;
                int h = s[3] * u + (s[3] - 1) * g;
                int[] r = rects.get(i);
                r[0] = l;
                r[1] = t;
                r[2] = l + w;
                r[3] = t + h;
                kids.get(i).measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            }
        }

        void truncate(int keep) {
            while (kids.size() > keep) {
                int i = kids.size() - 1;
                removeView(kids.get(i));
                kids.remove(i);
                specs.remove(i);
                lands.remove(i);
                rects.remove(i);
            }
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            for (int i = 0; i < kids.size(); i++) {
                int[] q = rects.get(i);
                kids.get(i).layout(q[0], q[1], q[2], q[3]);
            }
        }
    }

    /** Rounded plate with four round buttons in a 2x2 arrangement (connectivity / quick tiles). */
    private static final class QuadCard extends ViewGroup {
        private final View[] kids;

        QuadCard(Context c, View a, View b, View d, View e) {
            super(c);
            kids = new View[]{a, b, d, e};
            setClickable(true);
            setBackground(Ui.round(Ui.TILE_BG, Ui.dp(c, 26)));
            for (View v : kids) addView(v);
        }

        @Override protected void onMeasure(int wms, int hms) {
            int w = MeasureSpec.getSize(wms), h = MeasureSpec.getSize(hms);
            setMeasuredDimension(w, h);
            int d = (int) (Math.min(w, h) * 0.40f);
            for (View v : kids) {
                v.measure(MeasureSpec.makeMeasureSpec(d, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(d, MeasureSpec.EXACTLY));
            }
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int w = r - l, h = b - t;
            int d = kids[0].getMeasuredWidth();
            float[] xs = {0.27f, 0.73f};
            for (int i = 0; i < 4; i++) {
                int cx = (int) (w * xs[i % 2]);
                int cy = (int) (h * xs[i / 2]);
                kids[i].layout(cx - d / 2, cy - d / 2, cx + d / 2, cy + d / 2);
            }
        }
    }
}
