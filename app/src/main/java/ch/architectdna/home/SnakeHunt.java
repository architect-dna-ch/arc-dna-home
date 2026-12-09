package ch.architectdna.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 🐍 Schlangenjagd on the whiteboard. A snake slithers over the board; every line you draw is a wall it
 * turns away from. Catch it by drawing a loop around its head, or wall it in until it can't move.
 * Each catch: the next snake is longer and quicker. 60 seconds per round. Touches pass through to the board.
 */
final class SnakeHunt extends View {

    interface Host {
        /** Ink on the board as screen-space polylines {x0,y0,x1,y1,…}. */
        List<float[]> walls();
        void ended(int caught, int best);
    }

    private static final long ROUND_MS = 60_000;
    private static final float CELL = 10f;

    private final Host host;
    private final float d;
    private final Random rnd = new Random();
    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG), belly = new Paint(Paint.ANTI_ALIAS_FLAG),
        eye = new Paint(Paint.ANTI_ALIAS_FLAG), tongue = new Paint(Paint.ANTI_ALIAS_FLAG),
        hud = new Paint(Paint.ANTI_ALIAS_FLAG), hudBg = new Paint(Paint.ANTI_ALIAS_FLAG), fx = new Paint(Paint.ANTI_ALIAS_FLAG);

    private boolean[] wall;
    private int cols, rows;

    // the snake: a trail of head positions, the body follows it
    private final List<float[]> trail = new ArrayList<>();
    private float hx, hy, heading, speed, turn;
    private int length;
    private long stuckSince;

    private boolean running;
    private long startAt, lastFrame, caughtAt;
    private int caught;
    private String flash = "";
    private long flashAt;
    private final List<float[]> sparks = new ArrayList<>();   // x, y, vx, vy, life

    SnakeHunt(Context c, Host host) {
        super(c);
        this.host = host;
        d = c.getResources().getDisplayMetrics().density;
        body.setColor(0xFF2BBF6A);
        belly.setColor(0xFF1E8A4C);
        eye.setColor(0xFF111111);
        tongue.setColor(0xFFD32F2F);
        tongue.setStrokeWidth(2.2f * d);
        tongue.setStrokeCap(Paint.Cap.ROUND);
        tongue.setStyle(Paint.Style.STROKE);
        hud.setColor(0xFFFFFFFF);
        hud.setTextSize(17 * d);
        hud.setTextAlign(Paint.Align.CENTER);
        hud.setFakeBoldText(true);
        hudBg.setColor(0xE6111111);
        setWillNotDraw(false);
    }

    boolean running() { return running; }

    void start() {
        running = true;
        caught = 0;
        startAt = SystemClock.uptimeMillis();
        lastFrame = startAt;
        sparks.clear();
        rebuildWalls();
        spawn();
        say("🐍 " + L.t("Fang sie! Zeichne eine Schlaufe um den Kopf"));
        postInvalidateOnAnimation();
    }

    void stop() {
        running = false;
        trail.clear();
        invalidate();
    }

    /** A new line on the board: it's a wall now – and if it's a loop around the head, she's caught. */
    void onStroke(float[] sx, int count) {
        if (!running) return;
        rebuildWalls();
        if (count < 8 || SystemClock.uptimeMillis() - caughtAt < 600) return;
        RectF r = new RectF(sx[0], sx[1], sx[0], sx[1]);
        for (int i = 0; i + 1 < count * 2; i += 2) r.union(sx[i], sx[i + 1]);
        float gap = (float) Math.hypot(sx[0] - sx[count * 2 - 2], sx[1] - sx[count * 2 - 1]);
        boolean closed = gap <= Math.max(r.width(), r.height()) * 0.35f && inside(sx, count, hx, hy);
        if (closed || wound(sx, count, hx, hy)) {
            float size = (r.width() + r.height()) / (getWidth() + getHeight());
            catchIt(size < 0.12f ? L.t("Präzise! +2") : L.t("Gefangen! +1"), size < 0.12f ? 2 : 1);
        }
    }

    /** Did the line go (almost) all the way round the head – a spiral or a sloppy loop counts too? */
    private static boolean wound(float[] sx, int count, float x, float y) {
        double sum = 0, prev = Math.atan2(sx[1] - y, sx[0] - x);
        for (int i = 2; i + 1 < count * 2; i += 2) {
            double a = Math.atan2(sx[i + 1] - y, sx[i] - x), d = a - prev;
            if (d > Math.PI) d -= 2 * Math.PI;
            else if (d < -Math.PI) d += 2 * Math.PI;
            sum += d;
            prev = a;
        }
        return Math.abs(sum) > Math.PI * 1.7;
    }

    private void catchIt(String text, int points) {
        caught += points;
        caughtAt = SystemClock.uptimeMillis();
        for (int i = 0; i < 26; i++) {
            double a = rnd.nextDouble() * Math.PI * 2, v = (2 + rnd.nextDouble() * 5) * d;
            sparks.add(new float[]{hx, hy, (float) (Math.cos(a) * v), (float) (Math.sin(a) * v), 1f});
        }
        say("🎉 " + text);
        spawn();
    }

    private void spawn() {
        int lvl = caught;
        length = 34 + lvl * 8;
        speed = (85 + lvl * 14) * d;                       // px per second
        trail.clear();
        for (int tries = 0; tries < 60; tries++) {
            hx = getWidth() * (0.15f + rnd.nextFloat() * 0.7f);
            hy = top() + (getHeight() - top() - bottom()) * (0.2f + rnd.nextFloat() * 0.6f);
            if (!blocked(hx, hy, 18 * d)) break;
        }
        heading = (float) (rnd.nextDouble() * Math.PI * 2);
        stuckSince = 0;
        for (int i = 0; i < length * 3; i++) trail.add(new float[]{hx, hy});
    }

    private void say(String s) {
        flash = s;
        flashAt = SystemClock.uptimeMillis();
    }

    /* ---------------- walls ---------------- */

    private void rebuildWalls() {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        float cell = CELL * d;
        cols = (int) (w / cell) + 1;
        rows = (int) (h / cell) + 1;
        wall = new boolean[cols * rows];
        for (float[] p : host.walls()) {
            for (int i = 0; i + 3 < p.length; i += 2) {
                float x0 = p[i], y0 = p[i + 1], x1 = p[i + 2], y1 = p[i + 3];
                float len = (float) Math.hypot(x1 - x0, y1 - y0);
                int steps = Math.max(1, (int) (len / (cell * 0.5f)));
                for (int k = 0; k <= steps; k++) mark(x0 + (x1 - x0) * k / steps, y0 + (y1 - y0) * k / steps);
            }
            if (p.length == 2) mark(p[0], p[1]);
        }
    }

    private void mark(float x, float y) {
        float cell = CELL * d;
        int cx = (int) (x / cell), cy = (int) (y / cell);
        if (cx >= 0 && cy >= 0 && cx < cols && cy < rows) wall[cy * cols + cx] = true;
    }

    /** The playing field stops at the header chips and the pen bar – it never hides under them. */
    private float top() { return 190 * d; }
    private float bottom() { return 150 * d; }

    private boolean blocked(float x, float y, float margin) {
        if (x < margin || y < top() + margin || x > getWidth() - margin || y > getHeight() - bottom() - margin) return true;
        if (wall == null) return false;
        float cell = CELL * d;
        int cx = (int) (x / cell), cy = (int) (y / cell);
        for (int dy = -1; dy <= 1; dy++)
            for (int dx = -1; dx <= 1; dx++) {
                int ax = cx + dx, ay = cy + dy;
                if (ax >= 0 && ay >= 0 && ax < cols && ay < rows && wall[ay * cols + ax]) return true;
            }
        return false;
    }

    private static boolean inside(float[] p, int n, float x, float y) {
        boolean in = false;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            float xi = p[i * 2], yi = p[i * 2 + 1], xj = p[j * 2], yj = p[j * 2 + 1];
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi + 1e-6f) + xi) in = !in;
        }
        return in;
    }

    /* ---------------- moving ---------------- */

    private void step(float dt) {
        // wander: a gentle, changing curve
        turn += (rnd.nextFloat() - 0.5f) * 6f * dt;
        turn = Math.max(-2.2f, Math.min(2.2f, turn * 0.985f));
        float look = 34 * d, reach = 16 * d;
        float nh = heading + turn * dt;
        // steer early: ink ahead (soft check, a cell's margin) bends the path smoothly
        if (near(hx + (float) Math.cos(nh) * look, hy + (float) Math.sin(nh) * look)) {
            float best = free(nh, look, true);
            if (!Float.isNaN(best)) {
                float da = angle(best - heading);
                nh = heading + Math.signum(da) * Math.min(Math.abs(da), 7f * dt);
                turn = 0;
            }
        }
        // move: only real ink (hard check) stops it, so it can slip along lines and through gaps
        float step = speed * dt;
        float nx = hx + (float) Math.cos(nh) * step, ny = hy + (float) Math.sin(nh) * step;
        if (hit(nx, ny) || hit(hx + (float) Math.cos(nh) * reach, hy + (float) Math.sin(nh) * reach)) {
            float best = free(nh, reach, false);
            if (Float.isNaN(best)) {                         // ink all around: walled in
                if (stuckSince == 0) stuckSince = SystemClock.uptimeMillis();
                if (SystemClock.uptimeMillis() - stuckSince > 1000) catchIt(L.t("Eingesperrt! +2"), 2);
                return;
            }
            nh = best;                                       // snap away from the wall
            nx = hx + (float) Math.cos(nh) * step;
            ny = hy + (float) Math.sin(nh) * step;
        }
        stuckSince = 0;
        heading = nh;
        hx = nx;
        hy = ny;
        trail.add(0, new float[]{hx, hy});
        while (trail.size() > length * 3) trail.remove(trail.size() - 1);
    }

    /** The free direction closest to {@code from}, or NaN if every way is ink. */
    private float free(float from, float dist, boolean soft) {
        for (int k = 1; k <= 12; k++) {
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                float a = from + sgn * k * 0.26f;
                float x = hx + (float) Math.cos(a) * dist, y = hy + (float) Math.sin(a) * dist;
                if (soft ? !near(x, y) : !hit(x, y)) return a;
            }
        }
        return Float.NaN;
    }

    /** Hard: exactly on ink or off the screen. */
    private boolean hit(float x, float y) {
        float m = 10 * d;
        if (x < m || y < top() + m || x > getWidth() - m || y > getHeight() - bottom() - m) return true;
        if (wall == null) return false;
        float cell = CELL * d;
        int cx = (int) (x / cell), cy = (int) (y / cell);
        return cx >= 0 && cy >= 0 && cx < cols && cy < rows && wall[cy * cols + cx];
    }

    /** Soft: ink in this or a neighbouring cell (for steering early). */
    private boolean near(float x, float y) { return blocked(x, y, 14 * d); }

    private static float angle(float a) {
        while (a > Math.PI) a -= (float) (Math.PI * 2);
        while (a < -Math.PI) a += (float) (Math.PI * 2);
        return a;
    }

    /* ---------------- drawing ---------------- */

    @Override
    protected void onDraw(Canvas c) {
        if (!running && sparks.isEmpty()) return;
        long now = SystemClock.uptimeMillis();
        float dt = Math.min(0.05f, (now - lastFrame) / 1000f);
        lastFrame = now;
        long left = ROUND_MS - (now - startAt);
        if (running && left <= 0) {
            running = false;
            int best = Math.max(caught, getContext().getSharedPreferences("board", Context.MODE_PRIVATE).getInt("snakeBest", 0));
            getContext().getSharedPreferences("board", Context.MODE_PRIVATE).edit().putInt("snakeBest", best).apply();
            trail.clear();
            host.ended(caught, best);
        }
        if (running) step(dt);

        // body: from tail to head, circles that grow towards the head, with darker stripes
        float r0 = 11 * d;
        int n = Math.min(trail.size(), length * 3);
        for (int i = n - 1; i >= 0; i -= 3) {
            float[] p = trail.get(i);
            float t = 1f - i / (float) Math.max(1, n);
            float r = r0 * (0.35f + 0.65f * t);
            c.drawCircle(p[0], p[1], r, (i / 3) % 4 == 0 ? belly : body);
        }
        if (running && n > 0) {
            float cos = (float) Math.cos(heading), sin = (float) Math.sin(heading);
            c.drawCircle(hx, hy, r0 * 1.15f, body);
            float ex = -sin * r0 * 0.5f, ey = cos * r0 * 0.5f, fwd = r0 * 0.35f;
            c.drawCircle(hx + cos * fwd + ex, hy + sin * fwd + ey, r0 * 0.22f, eye);
            c.drawCircle(hx + cos * fwd - ex, hy + sin * fwd - ey, r0 * 0.22f, eye);
            if ((now / 260) % 3 == 0) {                       // the tongue flicks
                float tx = hx + cos * r0 * 2.1f, ty = hy + sin * r0 * 2.1f;
                c.drawLine(hx + cos * r0, hy + sin * r0, tx, ty, tongue);
                c.drawLine(tx, ty, tx + (cos - sin) * r0 * 0.45f, ty + (sin + cos) * r0 * 0.45f, tongue);
                c.drawLine(tx, ty, tx + (cos + sin) * r0 * 0.45f, ty + (sin - cos) * r0 * 0.45f, tongue);
            }
        }

        // sparks
        for (int i = sparks.size() - 1; i >= 0; i--) {
            float[] s = sparks.get(i);
            s[0] += s[2];
            s[1] += s[3];
            s[3] += 0.25f * d;
            s[4] -= dt * 1.2f;
            if (s[4] <= 0) { sparks.remove(i); continue; }
            fx.setColor(((int) (s[4] * 255) << 24) | (i % 3 == 0 ? 0xFFC400 : i % 3 == 1 ? 0x2BBF6A : 0xB5271E));
            c.drawCircle(s[0], s[1], 4 * d, fx);
        }

        // HUD: score and time
        if (running) {
            String h = "🐍 " + caught + "   ⏱ " + (left / 1000 + 1) + " s";
            float w = hud.measureText(h) + 36 * d, top = getHeight() - 150 * d;
            RectF pill = new RectF(getWidth() / 2f - w / 2, top, getWidth() / 2f + w / 2, top + 40 * d);
            c.drawRoundRect(pill, 20 * d, 20 * d, hudBg);
            c.drawText(h, getWidth() / 2f, top + 27 * d, hud);
            if (now - flashAt < 1800 && !flash.isEmpty()) {
                float fw = hud.measureText(flash) + 36 * d;
                RectF fp = new RectF(getWidth() / 2f - fw / 2, top - 52 * d, getWidth() / 2f + fw / 2, top - 12 * d);
                c.drawRoundRect(fp, 20 * d, 20 * d, hudBg);
                c.drawText(flash, getWidth() / 2f, top - 25 * d, hud);
            }
        }
        if (running || !sparks.isEmpty()) postInvalidateOnAnimation();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) { return false; }     // drawing goes to the board underneath
}
