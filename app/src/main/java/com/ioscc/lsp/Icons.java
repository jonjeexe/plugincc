package com.ioscc.lsp;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** All glyphs are drawn in code on a 24x24 grid, so no resources are needed inside SystemUI. */
final class Icons {
    static final int WIFI = 1, BT = 2, AIRPLANE = 3, CELL = 4, MOON = 5, ROT = 6, MIRROR = 7,
            FLASH = 8, TIMER = 9, CALC = 10, CAMERA = 11, SUN = 12, SPEAKER = 13, PLAY = 14,
            PAUSE = 15, NEXT = 16, PREV = 17, NOTE = 18, DARK = 19, AIRPLAY = 20, REW = 21, FF = 22,
            BATTERY = 23, LOCATION = 24, ALARM = 25, GEAR = 26, HOTSPOT = 27;

    private static final Paint SHARED = new Paint();

    private Icons() { }

    static void draw(Canvas c, int id, float cx, float cy, float size, int color) {
                if (id >= 1000) {
            android.graphics.drawable.Drawable dr = SystemTiles.icon(id);
            if (dr == null) id = GEAR;
            else {
                dr.setBounds((int) (cx - size / 2), (int) (cy - size / 2), (int) (cx + size / 2), (int) (cy + size / 2));
                dr.setTint(color);
                dr.draw(c);
                return;
            }
        }
        Paint p = SHARED; // UI thread only: no per-draw allocation
        p.reset();
        p.setAntiAlias(true);
        p.setColor(color);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        float s = size / 24f;
        int save = c.save();
        c.translate(cx - size / 2f, cy - size / 2f);
        c.scale(s, s);
        switch (id) {
            case WIFI: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2.3f);
                for (float r : new float[]{5f, 9f, 13f}) {
                    c.drawArc(new RectF(12 - r, 19 - r, 12 + r, 19 + r), 225, 90, false, p);
                }
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(12, 19, 1.8f, p);
                break;
            }
            case BT: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2.1f);
                Path q = new Path();
                q.moveTo(7, 8);
                q.lineTo(17, 16);
                q.lineTo(12, 20.5f);
                q.lineTo(12, 3.5f);
                q.lineTo(17, 8);
                q.lineTo(7, 16);
                c.drawPath(q, p);
                break;
            }
            case AIRPLANE:
                p.setStyle(Paint.Style.FILL);
                poly(c, p, 12, 2, 13.5f, 4, 13.5f, 9, 22, 14, 22, 16, 13.5f, 13.5f, 13.5f, 18.5f,
                        16, 20.5f, 16, 22, 12, 21, 8, 22, 8, 20.5f, 10.5f, 18.5f, 10.5f, 13.5f,
                        2, 16, 2, 14, 10.5f, 9, 10.5f, 4);
                break;
            case CELL: {
                p.setStyle(Paint.Style.FILL);
                float[] hs = {6, 10, 14, 18};
                for (int i = 0; i < 4; i++) {
                    float x = 3.5f + i * 5f;
                    c.drawRoundRect(new RectF(x, 21 - hs[i], x + 3.2f, 21), 1.2f, 1.2f, p);
                }
                break;
            }
            case MOON: {
                p.setStyle(Paint.Style.FILL);
                Path a = new Path();
                a.addCircle(12, 12, 8.5f, Path.Direction.CW);
                Path b = new Path();
                b.addCircle(17, 8, 7f, Path.Direction.CW);
                a.op(b, Path.Op.DIFFERENCE);
                c.drawPath(a, p);
                break;
            }
            case ROT: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                c.drawArc(new RectF(3.5f, 3.5f, 20.5f, 20.5f), -50, 280, false, p);
                double th = Math.toRadians(230);
                float px = 12 + 8.5f * (float) Math.cos(th), py = 12 + 8.5f * (float) Math.sin(th);
                float tx = (float) -Math.sin(th), ty = (float) Math.cos(th);
                float nx = (float) Math.cos(th), ny = (float) Math.sin(th);
                p.setStyle(Paint.Style.FILL);
                poly(c, p, px + tx * 3.2f, py + ty * 3.2f, px + nx * 2.6f, py + ny * 2.6f,
                        px - nx * 2.6f, py - ny * 2.6f);
                c.drawRoundRect(new RectF(9f, 11.5f, 15f, 16.5f), 1f, 1f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.5f);
                c.drawArc(new RectF(10f, 8f, 14f, 13f), 180, 180, false, p);
                break;
            }
            case MIRROR:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                c.drawRoundRect(new RectF(2.5f, 4.5f, 21.5f, 16.5f), 2.5f, 2.5f, p);
                c.drawLine(8, 20, 16, 20, p);
                c.drawLine(12, 16.5f, 12, 20, p);
                break;
            case FLASH:
                p.setStyle(Paint.Style.FILL);
                poly(c, p, 8.5f, 2, 15.5f, 2, 15.5f, 5.5f, 14, 8, 14, 22, 10, 22, 10, 8, 8.5f, 5.5f);
                break;
            case TIMER:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                c.drawCircle(12, 13.5f, 7.5f, p);
                c.drawLine(10, 2.8f, 14, 2.8f, p);
                c.drawLine(12, 13.5f, 12, 9, p);
                break;
            case CALC: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                c.drawRoundRect(new RectF(5, 2.5f, 19, 21.5f), 2.5f, 2.5f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawRect(7.8f, 5.2f, 16.2f, 8.8f, p);
                for (float x : new float[]{9f, 12f, 15f}) {
                    for (float y : new float[]{12.6f, 16.6f}) c.drawCircle(x, y, 1.1f, p);
                }
                break;
            }
            case CAMERA: {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                c.drawRoundRect(new RectF(2.5f, 7f, 21.5f, 20f), 3f, 3f, p);
                Path q = new Path();
                q.moveTo(8, 7);
                q.lineTo(9.5f, 4);
                q.lineTo(14.5f, 4);
                q.lineTo(16, 7);
                c.drawPath(q, p);
                c.drawCircle(12, 13.5f, 3.8f, p);
                break;
            }
            case SUN: {
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(12, 12, 4.2f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                for (int i = 0; i < 8; i++) {
                    double a = Math.toRadians(i * 45);
                    float cs = (float) Math.cos(a), sn = (float) Math.sin(a);
                    c.drawLine(12 + cs * 7.2f, 12 + sn * 7.2f, 12 + cs * 10f, 12 + sn * 10f, p);
                }
                break;
            }
            case SPEAKER: {
                p.setStyle(Paint.Style.FILL);
                poly(c, p, 3, 9.5f, 7, 9.5f, 12, 5, 12, 19, 7, 14.5f, 3, 14.5f);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.9f);
                for (float r : new float[]{5.5f, 9f}) {
                    c.drawArc(new RectF(12 - r, 12 - r, 12 + r, 12 + r), -45, 90, false, p);
                }
                break;
            }
            case PLAY:
                p.setStyle(Paint.Style.FILL);
                poly(c, p, 7, 4.5f, 19.5f, 12, 7, 19.5f);
                break;
            case PAUSE:
                p.setStyle(Paint.Style.FILL);
                c.drawRoundRect(new RectF(6, 5, 10, 19), 1f, 1f, p);
                c.drawRoundRect(new RectF(14, 5, 18, 19), 1f, 1f, p);
                break;
            case NEXT:
                p.setStyle(Paint.Style.FILL);
                poly(c, p, 5, 5.5f, 15, 12, 5, 18.5f);
                c.drawRoundRect(new RectF(16.5f, 5.5f, 19, 18.5f), 1f, 1f, p);
                break;
            case PREV:
                p.setStyle(Paint.Style.FILL);
                poly(c, p, 19, 5.5f, 9, 12, 19, 18.5f);
                c.drawRoundRect(new RectF(5, 5.5f, 7.5f, 18.5f), 1f, 1f, p);
                break;
            case NOTE:
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(8, 18, 3.2f, p);
                c.drawRect(10.5f, 4, 12.5f, 18, p);
                poly(c, p, 12.5f, 4, 19, 7, 19, 10.5f, 12.5f, 8);
                break;
            case DARK:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                c.drawCircle(12, 12, 8, p);
                p.setStyle(Paint.Style.FILL);
                c.drawArc(new RectF(4, 4, 20, 20), 90, 180, true, p);
                break;
            case AIRPLAY:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                c.drawRoundRect(new RectF(2.5f, 3f, 21.5f, 17f), 2.5f, 2.5f, p);
                p.setStyle(Paint.Style.FILL);
                poly(c, p, 12, 13f, 18.5f, 21.5f, 5.5f, 21.5f);
                break;
            case REW:
                p.setStyle(Paint.Style.FILL);
                poly(c, p, 11, 6, 3, 12, 11, 18);
                poly(c, p, 20.5f, 6, 12.5f, 12, 20.5f, 18);
                break;
            case FF:
                p.setStyle(Paint.Style.FILL);
                poly(c, p, 3.5f, 6, 11.5f, 12, 3.5f, 18);
                poly(c, p, 13, 6, 21, 12, 13, 18);
                break;
            case BATTERY:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                c.drawRoundRect(new RectF(2.5f, 6.5f, 19f, 17.5f), 3f, 3f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawRoundRect(new RectF(20f, 10.5f, 22f, 13.5f), 1f, 1f, p);
                poly(c, p, 11.5f, 8.8f, 7.5f, 12.8f, 10.3f, 12.8f, 9.6f, 15.4f, 13.8f, 11f, 11f, 11f);
                break;
            case LOCATION:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                c.drawCircle(12, 9.5f, 6.5f, p);
                c.drawLine(7.4f, 14.1f, 12, 21f, p);
                c.drawLine(16.6f, 14.1f, 12, 21f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(12, 9.5f, 2.2f, p);
                break;
            case ALARM:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                c.drawCircle(12, 13f, 7.5f, p);
                c.drawLine(12, 13f, 12, 9f, p);
                c.drawLine(12, 13f, 15f, 14.5f, p);
                c.drawLine(3.5f, 6f, 7f, 3.5f, p);
                c.drawLine(20.5f, 6f, 17f, 3.5f, p);
                break;
            case GEAR:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                c.drawCircle(12, 12, 6f, p);
                c.drawCircle(12, 12, 2.4f, p);
                for (int i = 0; i < 8; i++) {
                    double a = Math.toRadians(i * 45);
                    float cs = (float) Math.cos(a), sn = (float) Math.sin(a);
                    c.drawLine(12 + cs * 6.6f, 12 + sn * 6.6f, 12 + cs * 9.6f, 12 + sn * 9.6f, p);
                }
                break;
            case HOTSPOT:
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(12, 13f, 2.3f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                for (float r : new float[]{5.8f, 9.6f}) {
                    RectF o = new RectF(12 - r, 13f - r, 12 + r, 13f + r);
                    c.drawArc(o, 140, 80, false, p);
                    c.drawArc(o, 320, 80, false, p);
                }
                break;
            default:
                break;
        }
        c.restoreToCount(save);
    }

    private static void poly(Canvas c, Paint p, float... pts) {
        Path q = new Path();
        q.moveTo(pts[0], pts[1]);
        for (int i = 2; i + 1 < pts.length; i += 2) q.lineTo(pts[i], pts[i + 1]);
        q.close();
        c.drawPath(q, p);
    }

    static final class IconDrawable extends Drawable {
        private final int id;
        private int color;

        IconDrawable(int id, int color) {
            this.id = id;
            this.color = color;
        }

        void setIconColor(int color) {
            this.color = color;
            invalidateSelf();
        }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            Icons.draw(canvas, id, b.exactCenterX(), b.exactCenterY(), Math.min(b.width(), b.height()), color);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter colorFilter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
