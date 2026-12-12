package ch.architectdna.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

/**
 * 📏 Lineal, 📐 Geodreieck, 🧭 Zirkel lying on the board, in real screen millimetres.
 * Fingers on the tool move it (two fingers turn it). A line started just outside an edge runs
 * straight along that edge; with the compass every line runs on the circle around the needle.
 */
final class DrawTools extends View {
    static final int OFF = 0, RULER = 1, SET_SQUARE = 2, COMPASS = 3;

    private int mode = OFF;
    private final float mm;               // screen pixels per real millimetre
    private final float dp;
    private float cx, cy, ang;            // tool centre (ruler / set square: hypotenuse middle) and turn in degrees
    private float nx, ny;                 // compass needle
    private boolean placed;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final int ink, accent;

    // the stroke being drawn
    private int edge = -1;                // which edge it follows; -2 = compass circle
    private float radius, penX, penY;
    private boolean drawing;

    // gesture on the tool itself
    private float lastX, lastY, lastAng0, lastMidX, lastMidY;
    private boolean twoFingers, showAngle, dragNeedle;

    DrawTools(Context c, float mmPerPx, int ink, int accent) {
        super(c);
        this.mm = mmPerPx;
        this.dp = c.getResources().getDisplayMetrics().density;
        this.ink = ink;
        this.accent = accent;
    }

    int mode() { return mode; }

    void setMode(int m) {
        mode = m;
        if (!placed && getWidth() > 0) place();
        invalidate();
    }

    private void place() {
        cx = getWidth() / 2f;
        cy = getHeight() * 0.42f;
        nx = getWidth() / 2f;
        ny = getHeight() / 2f;
        ang = 0;
        placed = true;
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (!placed && w > 0) place();
    }

    private float len() { return Math.min(160 * mm, getWidth() * 0.8f); }   // a real Geodreieck: 16 cm
    private float rulerW() { return 14 * mm; }

    /* ---------- geometry in the tool's own frame ---------- */

    private float[] toLocal(float x, float y) {
        double a = Math.toRadians(-ang);
        float dx = x - cx, dy = y - cy;
        return new float[]{(float) (dx * Math.cos(a) - dy * Math.sin(a)), (float) (dx * Math.sin(a) + dy * Math.cos(a))};
    }

    private float[] toScreen(float lx, float ly) {
        double a = Math.toRadians(ang);
        return new float[]{cx + (float) (lx * Math.cos(a) - ly * Math.sin(a)), cy + (float) (lx * Math.sin(a) + ly * Math.cos(a))};
    }

    /** Edges as {x1, y1, x2, y2, nx, ny} (outward normal) in local coordinates. */
    private float[][] edges() {
        float L = len() / 2;
        if (mode == RULER) {
            float w = rulerW() / 2;
            return new float[][]{{-L, -w, L, -w, 0, -1}, {-L, w, L, w, 0, 1}};
        }
        float s = (float) Math.sqrt(0.5);
        return new float[][]{{-L, 0, L, 0, 0, -1}, {-L, 0, 0, L, -s, s}, {L, 0, 0, L, s, s}};
    }

    private boolean onBody(float x, float y) {
        if (mode == COMPASS) return Math.hypot(x - nx, y - ny) < 28 * dp;
        float[] q = toLocal(x, y);
        float L = len() / 2;
        if (mode == RULER) return Math.abs(q[0]) <= L && Math.abs(q[1]) <= rulerW() / 2;
        return q[1] >= 0 && q[1] <= L - Math.abs(q[0]);
    }

    /* ---------- pen ---------- */

    /** Pen goes down at (x, y): does this line follow the tool? */
    boolean begin(float x, float y) {
        drawing = false;
        edge = -1;
        if (mode == OFF) return false;
        if (mode == COMPASS) {
            radius = (float) Math.hypot(x - nx, y - ny);
            if (radius < 3 * mm) return false;
            edge = -2;
        } else {
            float[] q = toLocal(x, y);
            float best = 34 * dp;
            float[][] es = edges();
            for (int i = 0; i < es.length; i++) {
                float[] e = es[i];
                float d = (q[0] - e[0]) * e[4] + (q[1] - e[1]) * e[5];          // distance outside this edge
                if (d < -4 * dp || d > best) continue;
                float ex = e[2] - e[0], ey = e[3] - e[1], el = (float) Math.hypot(ex, ey);
                float t = ((q[0] - e[0]) * ex + (q[1] - e[1]) * ey) / el;
                if (t < -10 * dp || t > el + 10 * dp) continue;
                best = d;
                edge = i;
            }
            if (edge < 0) return false;
        }
        drawing = true;
        penX = x;
        penY = y;
        invalidate();
        return true;
    }

    /** Where the pen point lands on the tool. */
    float[] snap(float x, float y) {
        if (!drawing) return new float[]{x, y};
        penX = x;
        penY = y;
        if (edge == -2) {
            float dx = x - nx, dy = y - ny, d = (float) Math.hypot(dx, dy);
            if (d < 1) return new float[]{nx + radius, ny};
            invalidate();
            return new float[]{nx + dx / d * radius, ny + dy / d * radius};
        }
        float[] e = edges()[edge];
        float[] q = toLocal(x, y);
        float ex = e[2] - e[0], ey = e[3] - e[1], el = (float) Math.hypot(ex, ey);
        float t = Math.max(0, Math.min(el, ((q[0] - e[0]) * ex + (q[1] - e[1]) * ey) / el));
        float off = 1.2f * dp;                                                   // the ink sits on the edge, not under the tool
        return toScreen(e[0] + ex / el * t + e[4] * off, e[1] + ey / el * t + e[5] * off);
    }

    void end() {
        drawing = false;
        invalidate();
    }

    /* ---------- fingers on the tool ---------- */

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (mode == OFF) return false;
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            if (!onBody(e.getX(), e.getY())) return false;
            dragNeedle = mode == COMPASS;
            twoFingers = false;
            lastX = e.getX();
            lastY = e.getY();
            return true;
        }
        if (a == MotionEvent.ACTION_POINTER_DOWN && e.getPointerCount() == 2 && mode != COMPASS) {
            twoFingers = true;
            showAngle = true;
            lastAng0 = (float) Math.toDegrees(Math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0)));
            lastMidX = (e.getX(0) + e.getX(1)) / 2;
            lastMidY = (e.getY(0) + e.getY(1)) / 2;
            return true;
        }
        if (a == MotionEvent.ACTION_MOVE) {
            if (twoFingers && e.getPointerCount() >= 2) {
                float a0 = (float) Math.toDegrees(Math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0)));
                float mx = (e.getX(0) + e.getX(1)) / 2, my = (e.getY(0) + e.getY(1)) / 2;
                ang += a0 - lastAng0;
                cx += mx - lastMidX;
                cy += my - lastMidY;
                lastAng0 = a0;
                lastMidX = mx;
                lastMidY = my;
            } else if (!twoFingers) {
                float dx = e.getX() - lastX, dy = e.getY() - lastY;
                if (dragNeedle) { nx += dx; ny += dy; } else { cx += dx; cy += dy; }
                lastX = e.getX();
                lastY = e.getY();
            }
            invalidate();
            return true;
        }
        if (a == MotionEvent.ACTION_POINTER_UP) {
            // the angle clicks into whole degrees, and into 0 / 45 / 90 … when close
            float r = Math.round(ang);
            float q45 = Math.round(r / 45f) * 45f;
            ang = Math.abs(r - q45) <= 2 ? q45 : r;
            invalidate();
            return true;
        }
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            showAngle = false;
            twoFingers = false;
            invalidate();
        }
        return true;
    }

    /* ---------- drawing ---------- */

    private float norm(float a) {
        a %= 360;
        if (a < 0) a += 360;
        return a;
    }

    @Override protected void onDraw(Canvas c) {
        if (mode == OFF) return;
        if (mode == COMPASS) { drawCompass(c); return; }
        c.save();
        c.translate(cx, cy);
        c.rotate(ang);
        float L = len() / 2;
        path.reset();
        if (mode == RULER) {
            float w = rulerW() / 2;
            path.addRoundRect(-L, -w, L, w, 3 * dp, 3 * dp, Path.Direction.CW);
        } else {
            path.moveTo(-L, 0);
            path.lineTo(L, 0);
            path.lineTo(0, L);
            path.close();
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x2E3C8DFF);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * dp);
        p.setColor(0xB03C6FCF);
        c.drawPath(path, p);

        // millimetre scale along the top edge (ruler) or the hypotenuse, 0 in the middle like a real Geodreieck
        p.setStrokeWidth(Math.max(1, 0.6f * dp));
        p.setColor(ink);
        p.setTextSize(9 * dp);
        p.setTextAlign(Paint.Align.CENTER);
        float y0 = mode == RULER ? -rulerW() / 2 : 0;
        int n = (int) (L / mm);
        for (int i = mode == RULER ? -n : -n; i <= n; i++) {
            float x = mode == RULER ? -L + (i + n) * mm : i * mm;
            if (x > L - 0.5f) break;
            int lab = mode == RULER ? i + n : Math.abs(i);
            float tl = lab % 10 == 0 ? 4 * mm : lab % 5 == 0 ? 2.8f * mm : 1.8f * mm;
            c.drawLine(x, y0, x, y0 + tl, p);
            if (lab % 10 == 0 && Math.abs(x) < L - 3 * mm) {
                p.setStyle(Paint.Style.FILL);
                c.drawText(String.valueOf(lab / 10), x, y0 + tl + 9 * dp, p);
                p.setStyle(Paint.Style.STROKE);
            }
        }
        if (mode == SET_SQUARE) {
            // degree scale on an arc around the middle of the hypotenuse
            float R = L * 0.62f;
            for (int d = 0; d <= 180; d++) {
                double t = Math.toRadians(d);
                float ux = (float) Math.cos(t), uy = (float) Math.sin(t);
                float tl = d % 10 == 0 ? 3.5f * mm : d % 5 == 0 ? 2.4f * mm : 1.4f * mm;
                // only where the arc is inside the triangle
                float ox = -ux * R, oy = uy * R;
                if (oy > L - Math.abs(ox) - 1.5f * mm) continue;
                c.drawLine(ox, oy, -ux * (R - tl), uy * (R - tl), p);
                if (d % 10 == 0 && d > 0 && d < 180) {
                    p.setStyle(Paint.Style.FILL);
                    c.drawText(String.valueOf(d), -ux * (R - tl - 6 * dp), uy * (R - tl - 6 * dp) + 3 * dp, p);
                    p.setStyle(Paint.Style.STROKE);
                }
            }
            // the 90° line and the centre mark
            p.setColor(accent);
            c.drawLine(0, 0, 0, L * 0.25f, p);
            c.drawCircle(0, 0, 1.5f * mm, p);
        }
        c.restore();

        if (showAngle || drawing) {
            String s = Math.round(norm(-ang) % 180) + "°";
            p.setStyle(Paint.Style.FILL);
            p.setTextSize(16 * dp);
            p.setColor(accent);
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText(s, cx, cy - (mode == RULER ? rulerW() : 0) - 14 * dp, p);
        }
    }

    private void drawCompass(Canvas c) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x2E3C8DFF);
        c.drawCircle(nx, ny, 24 * dp, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2 * dp);
        p.setColor(accent);
        c.drawLine(nx - 8 * dp, ny, nx + 8 * dp, ny, p);
        c.drawLine(nx, ny - 8 * dp, nx, ny + 8 * dp, p);
        p.setTextAlign(Paint.Align.CENTER);
        if (drawing) {
            float dx = penX - nx, dy = penY - ny, d = Math.max(1, (float) Math.hypot(dx, dy));
            float ex = nx + dx / d * radius, ey = ny + dy / d * radius;
            p.setStrokeWidth(1.2f * dp);
            p.setPathEffect(new DashPathEffect(new float[]{6 * dp, 5 * dp}, 0));
            c.drawLine(nx, ny, ex, ey, p);
            c.drawCircle(nx, ny, radius, p);
            p.setPathEffect(null);
            p.setStyle(Paint.Style.FILL);
            p.setTextSize(15 * dp);
            c.drawText(String.format(java.util.Locale.ROOT, "r = %.1f cm", radius / mm / 10f), (nx + ex) / 2, (ny + ey) / 2 - 10 * dp, p);
        } else {
            p.setStyle(Paint.Style.FILL);
            p.setTextSize(12 * dp);
            c.drawText(L.t("Nadel – ziehen · Stift: Abstand = Radius"), nx, ny - 32 * dp, p);
        }
    }
}
