package com.ioscc.lsp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * Edit mode (long press on empty space): drag the tiles in the layout to rearrange them,
 * tap the red minus to remove one, tap any tile in "All controls" to add / remove it.
 * Every change is saved immediately.
 */
final class TileEditorView extends View {
    interface Host { void onDone(); }

    private static final int N = TileLayout.SLOTS;

    private final Context c;
    private final ArrayList<Tiles.Def> defs;
    private final HashMap<String, Tiles.Def> byId = new HashMap<>();
    private final Host host;
    private final int statusTop;
    private final int slop;
    private final String[] slots;

    private final RectF[] slotR = new RectF[N];
    private final RectF[] availR;
    private final RectF doneR = new RectF(), resetR = new RectF(), tmp = new RectF();
    private float u, label1Y, label2Y;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private float downX, downY, gx, gy;
    private int dragFrom = -1, hover = -1, hitBadge = -1, hitAvail = -1;
    private boolean dragging, hitDone, hitReset;
    private String msg;

    TileEditorView(Context ctx, ArrayList<Tiles.Def> defs, int statusTop, Host host) {
        super(ctx);
        this.c = ctx;
        this.defs = defs;
        this.statusTop = statusTop;
        this.host = host;
        this.slop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        for (Tiles.Def d : defs) byId.put(d.id, d);
        slots = TileLayout.load(ctx);
        for (int i = 0; i < N; i++) slotR[i] = new RectF();
        availR = new RectF[defs.size()];
        for (int i = 0; i < availR.length; i++) availR[i] = new RectF();
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        line.setStyle(Paint.Style.STROKE);
        setClickable(true);
    }

    // ------------------------------------------------------------------ geometry
    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        int pad = Ui.dp(c, 20), g = Ui.dp(c, 12);
        float y0 = statusTop + Ui.dp(c, 8), hh = Ui.dp(c, 36);
        doneR.set(w - pad - Ui.dp(c, 76), y0, w - pad, y0 + hh);
        resetR.set(doneR.left - Ui.dp(c, 76), y0, doneR.left - Ui.dp(c, 8), y0 + hh);
        float y = y0 + hh + Ui.dp(c, 14), lab = Ui.dp(c, 24), sec = Ui.dp(c, 12);
        int rows = (int) Math.ceil(defs.size() / 4f);
        float availH = h - y - Ui.dp(c, 20);
        float wu = (w - 2 * pad - 3 * g) / 4f;
                u = Math.max(Ui.dp(c, 36), Math.min(wu, (availH - 2 * lab - sec - g * (rows + 1)) / (3 + rows)));
        float uw = wu, l0 = pad;

        label1Y = y + lab * 0.7f;
        y += lab;
        slotR[0].set(l0, y, l0 + uw, y + u);
        slotR[1].set(l0 + uw + g, y, l0 + 2 * uw + g, y + u);
        slotR[2].set(l0 + 2 * (uw + g), y, l0 + 4 * uw + 3 * g, y + u);
        y += u + g;
                for (int k = 0; k < 4; k++) slotR[3 + k].set(l0 + k * (uw + g), y, l0 + k * (uw + g) + uw, y + u);
        y += u + g;
        for (int k = 0; k < 4; k++) slotR[7 + k].set(l0 + k * (uw + g), y, l0 + k * (uw + g) + uw, y + u);
        y += u + sec;
        label2Y = y + lab * 0.7f;
        y += lab;
        for (int j = 0; j < availR.length; j++) {
            float x = l0 + (j % 4) * (uw + g), yy = y + (j / 4) * (u + g);
            availR[j].set(x, yy, x + uw, yy + u);
        }
    }

    // ------------------------------------------------------------------ drawing
    private void centered(Canvas cv, String s, RectF r) {
        Paint.FontMetrics fm = text.getFontMetrics();
        text.setTextAlign(Paint.Align.CENTER);
        cv.drawText(s, r.centerX(), r.centerY() - (fm.ascent + fm.descent) / 2f, text);
    }

    @Override protected void onDraw(Canvas cv) {
        cv.drawColor(0x99000000);
        int pad = Ui.dp(c, 20);

        text.setColor(Ui.WHITE);
        text.setTextSize(Ui.dp(c, 24));
        text.setTextAlign(Paint.Align.LEFT);
        Paint.FontMetrics fm = text.getFontMetrics();
        cv.drawText("Edit Controls", pad, doneR.centerY() - (fm.ascent + fm.descent) / 2f, text);

        fill.setColor(Ui.WHITE);
        cv.drawRoundRect(doneR, doneR.height() / 2f, doneR.height() / 2f, fill);
        text.setColor(Ui.DARK_ICON);
        text.setTextSize(Ui.dp(c, 15));
        centered(cv, "Done", doneR);
        text.setColor(Ui.SUB);
        centered(cv, "Reset", resetR);

        text.setColor(Ui.SUB);
        text.setTextSize(Ui.dp(c, 13));
        text.setTextAlign(Paint.Align.LEFT);
        cv.drawText("Layout  -  drag to move, tap  -  to remove", slotR[0].left, label1Y, text);
        cv.drawText("All controls  -  tap to add or remove", slotR[0].left, label2Y, text);

        for (int i = 0; i < N; i++) drawSlot(cv, i);
        for (int j = 0; j < availR.length; j++) drawAvail(cv, j);

        if (dragging && dragFrom >= 0) {
            Tiles.Def d = byId.get(slots[dragFrom]);
            if (d != null) {
                RectF s = slotR[dragFrom];
                tmp.set(gx - s.width() / 2f, gy - s.height() / 2f, gx + s.width() / 2f, gy + s.height() / 2f);
                drawBody(cv, tmp, d, dragFrom == 2, 235);
            }
        }
        if (msg != null) {
            text.setTextSize(Ui.dp(c, 14));
            float w = text.measureText(msg) + Ui.dp(c, 32);
            float cx = getWidth() / 2f, cy = getHeight() - Ui.dp(c, 44);
            tmp.set(cx - w / 2f, cy - Ui.dp(c, 20), cx + w / 2f, cy + Ui.dp(c, 20));
            fill.setColor(0xF0303038);
            cv.drawRoundRect(tmp, Ui.dp(c, 20), Ui.dp(c, 20), fill);
            text.setColor(Ui.WHITE);
            centered(cv, msg, tmp);
        }
    }

    private void drawBody(Canvas cv, RectF r, Tiles.Def d, boolean pill, int alpha) {
        float h = r.height();
        int a = (int) (0x99 * alpha / 255f);
        fill.setColor((a << 24) | 0x505058);
        cv.drawRoundRect(r, h * 0.42f, h * 0.42f, fill);
        int icon = (alpha << 24) | 0xFFFFFF;
        if (pill) {
            float dd = h * 0.56f, cx = r.left + h * 0.5f, cy = r.centerY();
            fill.setColor(((int) (0x8C * alpha / 255f) << 24) | 0x505058);
            cv.drawCircle(cx, cy, dd / 2f, fill);
            Icons.draw(cv, d.icon, cx, cy, dd * 0.62f, icon);
            float tx = cx + dd / 2f + h * 0.16f;
            text.setColor(icon);
            RoundToggle.drawLabel(cv, text, d.label, tx, cy, r.right - tx - h * 0.16f, h);
        } else {
            Icons.draw(cv, d.icon, r.centerX(), r.centerY(), h * 0.46f, icon);
        }
    }

    private void drawSlot(Canvas cv, int i) {
        RectF r = slotR[i];
        Tiles.Def d = byId.get(slots[i]);
        float rad = r.height() * 0.42f;
        if (d == null) {
            line.setColor(0x80FFFFFF);
            line.setStrokeWidth(Ui.dp(c, 1.5f));
            line.setPathEffect(new DashPathEffect(new float[]{Ui.dp(c, 6), Ui.dp(c, 5)}, 0));
            cv.drawRoundRect(r, rad, rad, line);
            line.setPathEffect(null);
            line.setStrokeWidth(Ui.dp(c, 2));
            float s = r.height() * 0.12f;
            cv.drawLine(r.centerX() - s, r.centerY(), r.centerX() + s, r.centerY(), line);
            cv.drawLine(r.centerX(), r.centerY() - s, r.centerX(), r.centerY() + s, line);
        } else {
            drawBody(cv, r, d, i == 2, dragging && dragFrom == i ? 70 : 255);
            if (!dragging) {
                float bx = r.left + Ui.dp(c, 9), by = r.top + Ui.dp(c, 9), br = Ui.dp(c, 9);
                fill.setColor(0xFFFF453A);
                cv.drawCircle(bx, by, br, fill);
                line.setColor(Ui.WHITE);
                line.setStrokeWidth(Ui.dp(c, 2));
                cv.drawLine(bx - br * 0.45f, by, bx + br * 0.45f, by, line);
            }
        }
        if (dragging && hover == i && hover != dragFrom) {
            line.setColor(Ui.WHITE);
            line.setStrokeWidth(Ui.dp(c, 2.5f));
            cv.drawRoundRect(r, rad, rad, line);
        }
    }

    private void drawAvail(Canvas cv, int j) {
        RectF r = availR[j];
        Tiles.Def d = defs.get(j);
        boolean placed = indexOf(d.id) >= 0;
        int alpha = placed ? 110 : 255;
        fill.setColor((((int) (0x99 * alpha / 255f)) << 24) | 0x505058);
        cv.drawRoundRect(r, u * 0.3f, u * 0.3f, fill);
        int col = (alpha << 24) | 0xFFFFFF;
        Icons.draw(cv, d.icon, r.centerX(), r.top + u * 0.40f, u * 0.38f, col);
        text.setColor(col);
        text.setTextSize(Math.min(u * 0.13f, Ui.dp(c, 11)));
        text.setTextAlign(Paint.Align.CENTER);
        CharSequence s = TextUtils.ellipsize(d.label, text, r.width() - Ui.dp(c, 8), TextUtils.TruncateAt.END);
        cv.drawText(s, 0, s.length(), r.centerX(), r.top + u * 0.82f, text);
        if (placed) {
            float bx = r.right - Ui.dp(c, 10), by = r.top + Ui.dp(c, 10), br = Ui.dp(c, 8);
            fill.setColor(Ui.GREEN);
            cv.drawCircle(bx, by, br, fill);
            line.setColor(Ui.WHITE);
            line.setStrokeWidth(Ui.dp(c, 1.8f));
            cv.drawLine(bx - br * 0.45f, by, bx - br * 0.1f, by + br * 0.35f, line);
            cv.drawLine(bx - br * 0.1f, by + br * 0.35f, bx + br * 0.5f, by - br * 0.4f, line);
        }
    }

    // ------------------------------------------------------------------ model
    private int indexOf(String id) {
        for (int i = 0; i < N; i++) if (id.equals(slots[i])) return i;
        return -1;
    }

    private boolean filled(int i) { return byId.containsKey(slots[i]); }

    private int slotAt(float x, float y) {
        for (int i = 0; i < N; i++) if (slotR[i].contains(x, y)) return i;
        return -1;
    }

    private void persist() { TileLayout.save(c, slots); }

    private void toast(String m) {
        msg = m;
        invalidate();
        postDelayed(() -> {
            msg = null;
            invalidate();
        }, 1800);
    }

    private void toggleAvail(int j) {
        Tiles.Def d = defs.get(j);
        int at = indexOf(d.id);
        if (at >= 0) {
            slots[at] = "";
            persist();
            return;
        }
        for (int i = 0; i < N; i++) {
            if (!filled(i)) {
                slots[i] = d.id;
                persist();
                return;
            }
        }
        toast("Layout is full - remove a tile first");
    }

    // ------------------------------------------------------------------ touch
    private void clearTouch() {
        dragging = false;
        dragFrom = hover = hitBadge = hitAvail = -1;
        hitDone = hitReset = false;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                clearTouch();
                downX = x;
                downY = y;
                hitDone = doneR.contains(x, y);
                hitReset = resetR.contains(x, y);
                if (!hitDone && !hitReset) {
                    for (int i = 0; i < N && hitBadge < 0; i++) {
                        if (!filled(i)) continue;
                        float bx = slotR[i].left + Ui.dp(c, 9), by = slotR[i].top + Ui.dp(c, 9);
                        if (Math.hypot(x - bx, y - by) < Ui.dp(c, 16)) hitBadge = i;
                    }
                    if (hitBadge < 0) {
                        for (int i = 0; i < N; i++) {
                            if (filled(i) && slotR[i].contains(x, y)) {
                                dragFrom = i;
                                break;
                            }
                        }
                    }
                    if (hitBadge < 0 && dragFrom < 0) {
                        for (int j = 0; j < availR.length; j++) {
                            if (availR[j].contains(x, y)) {
                                hitAvail = j;
                                break;
                            }
                        }
                    }
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragFrom >= 0) {
                    if (!dragging && (Math.abs(x - downX) > slop || Math.abs(y - downY) > slop)) dragging = true;
                    if (dragging) {
                        gx = x;
                        gy = y;
                        hover = slotAt(x, y);
                        invalidate();
                    }
                }
                return true;
            case MotionEvent.ACTION_UP: {
                boolean moved = Math.abs(x - downX) > slop || Math.abs(y - downY) > slop;
                if (dragging) {
                    int t = slotAt(x, y);
                    if (t >= 0 && t != dragFrom) {
                        String s = slots[t];
                        slots[t] = slots[dragFrom];
                        slots[dragFrom] = s;
                        persist();
                    }
                } else if (!moved) {
                    if (hitDone && doneR.contains(x, y)) {
                        post(host::onDone);
                    } else if (hitReset && resetR.contains(x, y)) {
                        System.arraycopy(TileLayout.DEFAULT, 0, slots, 0, N);
                        persist();
                    } else if (hitBadge >= 0) {
                        slots[hitBadge] = "";
                        persist();
                    } else if (hitAvail >= 0 && availR[hitAvail].contains(x, y)) {
                        toggleAvail(hitAvail);
                    }
                }
                clearTouch();
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                clearTouch();
                invalidate();
                return true;
            default:
                return true;
        }
    }
                     }
                          
