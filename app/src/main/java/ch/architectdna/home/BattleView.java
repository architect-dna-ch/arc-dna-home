package ch.architectdna.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * ⚔ Buddy battle royale right on the whiteboard: all buddies (fox, Robo-Police, bunny, dragon, duck,
 * F1, ice bear, owl, panda) stand in a ring around what you were looking at, at ink size, and move
 * with the board when you pan or zoom. Dashes, beams and shots; knocked-out buddies fly off with a
 * twinkle; the last two settle it with an ultimate. Hits shake the board itself. No dark overlay and
 * touches go straight through – you can keep writing while they fight.
 */
final class BattleView extends View {
    interface Host {
        void toScreen(float[] pt);      // board → screen, in place
        float zoom();
        void shake(float dx, float dy);
        void done();
    }

    private static final String[] NAME = {"FUCHS", "ROBO-POLIZEI", "HASE", "DRACHE", "ENTE", "F1", "EISBÄR", "EULE", "PANDA"};
    private static final String[] MOVE = {"Fuchsfeuer!", "Radier-Strahl!", "Möhren-Rakete!", "Drachenatem!", "Quak-Tornado!",
        "Turbo-Rammstoss!", "Blizzard-Tatze!", "Weisheits-Blitz!", "Bambus-Combo!"};
    private static final String[] ULT = {"NEUN-SCHWÄNZE-SUPERNOVA!!", "OMEGA-STRAFZETTEL!!", "GIGA-MÖHREN-METEOR!!", "INFERNO-DRACHENSTURM!!",
        "MEGA-QUAK-APOKALYPSE!!", "BOXENSTOPP-DES-TODES!!", "ABSOLUTER NULLPUNKT!!", "MITTERNACHTS-ORAKEL!!", "BAMBUS-ARMAGEDDON!!"};
    private static final int[] COL = {0xFFFF8223, 0xFF3C8DFF, 0xFFFF6FA8, 0xFFE8231A, 0xFFFFC83C, 0xFFB5271E, 0xFF5AD2FF, 0xFF9B6BFF, 0xFF3CB46E};
    private static final int ROBOT = 1;

    private static final class Ev {
        int a, d, type;                 // type: 0 dash, 1 beam, 2 shot, 3 ultimate
        float start, dur, hit, dmg;
        boolean ko;
    }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random();
    private final Host host;
    private final Drawable[] art = new Drawable[9];
    private final float ax, ay, z0;                 // anchor on the board, zoom at the start
    private final float[][] slot = new float[9][];
    private final List<Ev> evs = new ArrayList<>();
    private final float[] koAt = new float[9];
    private final int winner;
    private final float tEnd, tFinal;
    private final long born = SystemClock.uptimeMillis();
    private final float[] tmp = new float[2];
    private long lastBuzz;
    private boolean finished;

    BattleView(Context c, Host host, float anchorX, float anchorY, float screenMin) {
        super(c);
        this.host = host;
        ax = anchorX;
        ay = anchorY;
        z0 = host.zoom();
        int[] res = {R.drawable.fox, 0, R.drawable.bunnybuddy, R.drawable.dragonbuddy, R.drawable.duckbuddy,
            R.drawable.f1buddy, R.drawable.icebearbuddy, R.drawable.owlbuddy, R.drawable.pandabuddy};
        for (int i = 0; i < 9; i++) if (res[i] != 0) art[i] = c.getDrawable(res[i]).mutate();
        float r = screenMin * 0.34f / z0;
        for (int i = 0; i < 9; i++) {
            double a = -Math.PI / 2 + i * Math.PI * 2 / 9;
            slot[i] = new float[]{ax + (float) Math.cos(a) * r * 1.25f, ay + (float) Math.sin(a) * r};
        }
        // Simulate the whole fight up front, so every frame just reads the script.
        float[] hp = new float[9];
        java.util.Arrays.fill(hp, 100);
        java.util.Arrays.fill(koAt, Float.MAX_VALUE);
        List<Integer> alive = new ArrayList<>();
        for (int i = 0; i < 9; i++) alive.add(i);
        float t = 2.4f;
        while (alive.size() > 1) {
            Ev e = new Ev();
            e.a = alive.get(rnd.nextInt(alive.size()));
            do e.d = alive.get(rnd.nextInt(alive.size())); while (e.d == e.a);
            e.dmg = 35 + rnd.nextInt(35);
            e.type = rnd.nextInt(3);
            if (alive.size() == 2 && e.dmg >= hp[e.d]) e.type = 3;
            e.dur = e.type == 3 ? 2.8f : 1.3f;
            e.start = t;
            e.hit = t + e.dur * (e.type == 0 ? 0.45f : e.type == 1 ? 0.5f : e.type == 2 ? 0.6f : 0.85f);
            hp[e.d] -= e.dmg;
            if (hp[e.d] <= 0) {
                e.ko = true;
                koAt[e.d] = e.hit;
                alive.remove(Integer.valueOf(e.d));
            }
            evs.add(e);
            t += e.dur + 0.15f;
        }
        winner = alive.get(0);
        tFinal = t;
        tEnd = t + 4.5f;
        setClickable(false);
        setFocusable(false);
    }

    @Override public boolean onTouchEvent(MotionEvent e) { return false; }   // the board keeps working

    void stop() { finish(); }

    private void finish() {
        if (finished) return;
        finished = true;
        host.shake(0, 0);
        post(host::done);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        host.shake(0, 0);
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    private static float ease(float k) { k = Math.max(0, Math.min(1, k)); return k * k * (3 - 2 * k); }
    private static float seg(float t, float a, float b) { return Math.max(0, Math.min(1, (t - a) / (b - a))); }
    private static int alpha(int col, float a) { return (col & 0x00FFFFFF) | ((int) (255 * Math.max(0, Math.min(1, a))) << 24); }

    private void buzz(long ms, int amp) {
        long now = SystemClock.uptimeMillis();
        if (now - lastBuzz < 120) return;
        lastBuzz = now;
        try { getContext().getSystemService(Vibrator.class).vibrate(VibrationEffect.createOneShot(ms, amp)); } catch (Exception ignored) { }
    }

    /** dp on the board at the starting zoom (so sizes zoom with the board). */
    private float bu(float v) { return dp(v) / z0; }

    private float hpOf(int i, float t) {
        float v = 100;
        for (Ev e : evs) if (e.d == i && e.hit <= t) v -= e.dmg;
        return Math.max(0, v);
    }

    private Ev current(float t) {
        for (Ev e : evs) if (t >= e.start && t < e.start + e.dur) return e;
        return null;
    }

    /** Where fighter i stands on the board at time t (before any fly-off). */
    private float[] pos(int i, float t, Ev e) {
        float x = slot[i][0], y = slot[i][1] + (float) Math.sin(t * 3 + i) * bu(3);
        // entrance: run in from outside the ring
        float in = ease(seg(t, 0.2f + i * 0.12f, 1.4f + i * 0.12f));
        float ox = slot[i][0] - ax, oy = slot[i][1] - ay, ol = (float) Math.hypot(ox, oy) + 1;
        x += ox / ol * bu(700) * (1 - in);
        y += oy / ol * bu(700) * (1 - in);
        // the champion walks to the middle at the end
        if (i == winner && t > tFinal) {
            float k = ease(seg(t, tFinal, tFinal + 1.0f));
            x += (ax - x) * k;
            y += (ay - bu(10) - y) * k;
        }
        if (e != null) {
            float ph = (t - e.start) / e.dur, hp = (e.hit - e.start) / e.dur;
            float dx = slot[e.d][0] - slot[e.a][0], dy = slot[e.d][1] - slot[e.a][1], dl = (float) Math.hypot(dx, dy) + 1;
            if (i == e.a && e.type == 0) {
                float k = ph < hp ? ease(ph / hp) : 1 - ease((ph - hp) / (1 - hp));
                x += (dx - dx / dl * bu(70)) * k;
                y += (dy - dy / dl * bu(70)) * k;
            }
            if (i == e.d && ph > hp && !e.ko) {
                float k = 1 - ease((ph - hp) / (1 - hp));
                x += dx / dl * bu(40) * k;
                y += dy / dl * bu(40) * k;
            }
        }
        return new float[]{x, y};
    }

    private void screen(float[] b) { tmp[0] = b[0]; tmp[1] = b[1]; host.toScreen(tmp); b[0] = tmp[0]; b[1] = tmp[1]; }

    @Override protected void onDraw(Canvas c) {
        float t = (SystemClock.uptimeMillis() - born) / 1000f;
        if (t > tEnd) { finish(); return; }
        float s = host.zoom() / z0;                    // scale with the board
        Ev e = current(t);

        // board shake on hits
        float shake = 0;
        for (Ev v : evs) {
            float since = t - v.hit;
            if (since >= 0 && since < 0.3f) shake = Math.max(shake, dp(v.type == 3 ? 16 : v.ko ? 9 : 5) * (1 - since / 0.3f));
        }
        if (shake > 0) host.shake((rnd.nextFloat() - 0.5f) * shake, (rnd.nextFloat() - 0.5f) * shake); else host.shake(0, 0);

        // title, written on the board like ink
        float[] ctr = {ax, ay};
        screen(ctr);
        if (t < 3.2f) ink(c, "⚔ BUDDY-KAMPF ⚔", ctr[0], ctr[1] + dp(10) * s, dp(34) * s, 0xFFB5271E, seg(t, 0.3f, 0.7f) * (1 - seg(t, 2.6f, 3.2f)), -4);

        float[][] at = new float[9][];
        for (int i = 0; i < 9; i++) { at[i] = pos(i, t, e); screen(at[i]); }

        // attack effects (under the fighters)
        if (e != null) effect(c, e, t, at, s);

        // fighters
        for (int i = 0; i < 9; i++) {
            float x = at[i][0], y = at[i][1], rot = 0, sc = s;
            float since = t - koAt[i];
            if (since > 1.9f) continue;
            if (since > 0) {                                 // launched into the sky
                float k = ease(Math.min(1, since / 1.3f));
                float dir = slot[i][0] < ax ? -1 : 1;
                x += dir * dp(260) * k;
                y -= dp(520) * k;
                rot = dir * 900 * k;
                sc = s * (1 - 0.8f * k);
                if (since > 1.3f) { twinkle(c, x, y, dp(22) * (float) Math.sin(seg(since, 1.3f, 1.9f) * Math.PI)); continue; }
            }
            boolean faceLeft = target(i, e) < x;
            if (i == winner && t > tFinal + 1.0f) faceLeft = false;
            drawBuddy(c, i, x, y, sc, rot, faceLeft, t);
            if (since <= 0) hpBar(c, x, y - dp(44) * s, s, hpOf(i, t) / 100f, COL[i]);
        }

        // shouts, KO stamps
        if (e != null) {
            float ph = (t - e.start) / e.dur;
            float[] a = at[e.a];
            if (e.type == 3) bubble(c, ULT[e.a], a[0], a[1] - dp(110) * s, Math.min(1, ph * 6), COL[e.a], s * 1.15f);
            else if (ph < 0.7f) bubble(c, MOVE[e.a], a[0], a[1] - dp(56) * s, Math.min(1, ph * 6), COL[e.a], s);
        }
        for (Ev v : evs) {
            if (!v.ko) continue;
            float since = t - v.hit;
            if (since < 0 || since > 1.6f) continue;
            float[] b = pos(v.d, v.hit, null);
            screen(b);
            ink(c, "K.O.!", b[0], b[1], dp(v.type == 3 ? 54 : 34) * s * (1 + 0.3f * (1 - seg(since, 0, 0.2f))), 0xFFB5271E, 1 - seg(since, 1.2f, 1.6f), -10);
            if (since < 0.05f) buzz(v.type == 3 ? 260 : 120, 255);
        }
        if (e != null && t >= e.hit && t - e.hit < 0.05f && !e.ko) buzz(40, 200);

        // champion
        if (t > tFinal + 0.6f) {
            float k = seg(t, tFinal + 0.6f, tFinal + 1.0f);
            float x = at[winner][0], y = at[winner][1];
            crown(c, x, y - dp(48) * s, dp(18) * s, k);
            bubble(c, NAME[winner] + " IST CHAMPION! 🏆", x, y - dp(78) * s, k, COL[winner], s);
            for (int i = 0; i < 24; i++) {                   // confetti
                float f = (t * 0.6f + i * 0.137f) % 1f;
                float cx = x + (float) Math.sin(i * 2.3 + t) * dp(140) * s, cy = y - dp(160) * s + f * dp(260) * s;
                p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(alpha(COL[i % 9], k * (1 - f)));
                c.drawRect(cx, cy, cx + dp(5) * s, cy + dp(8) * s, p);
            }
        }
        postInvalidateOnAnimation();
    }

    private float target(int i, Ev e) {
        int o = -1;
        if (e != null && e.a == i) o = e.d;
        else if (e != null && e.d == i) o = e.a;
        float[] b = o >= 0 ? new float[]{slot[o][0], slot[o][1]} : new float[]{ax, ay};
        screen(b);
        return b[0];
    }

    private void effect(Canvas c, Ev e, float t, float[][] at, float s) {
        float ph = (t - e.start) / e.dur, hph = (e.hit - e.start) / e.dur;
        float[] a = at[e.a], d = at[e.d];
        int col = COL[e.a];
        if (e.type == 0) {                                  // dash: speed streaks behind the attacker
            if (ph < hph) {
                p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
                float dx = d[0] - a[0], dy = d[1] - a[1], dl = (float) Math.hypot(dx, dy) + 1;
                for (int i = 0; i < 6; i++) {
                    float off = (i - 2.5f) * dp(7) * s;
                    float sx = a[0] - dy / dl * off, sy = a[1] + dx / dl * off;
                    p.setStrokeWidth(dp(2) * s); p.setColor(alpha(col, 0.6f));
                    c.drawLine(sx, sy, sx - dx / dl * dp(60) * s, sy - dy / dl * dp(60) * s, p);
                }
            }
        } else if (e.type == 1) {                           // beam
            float k = seg(ph, 0.15f, 0.35f) * (1 - seg(ph, 0.7f, 0.85f));
            if (k > 0) {
                p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(dp(18) * s * k); p.setColor(alpha(col, 0.55f)); c.drawLine(a[0], a[1], d[0], d[1], p);
                p.setStrokeWidth(dp(6) * s * k); p.setColor(Color.WHITE); c.drawLine(a[0], a[1], d[0], d[1], p);
            }
        } else if (e.type == 2) {                           // shot
            float k = seg(ph, 0.2f, hph);
            if (k > 0 && k < 1) orb(c, a[0] + (d[0] - a[0]) * k, a[1] + (d[1] - a[1]) * k - (float) Math.sin(k * Math.PI) * dp(50) * s, dp(10) * s, col);
        } else {                                            // ultimate: charge above, then throw
            float charge = ease(seg(ph, 0, 0.6f));
            float bx = a[0], by = a[1] - dp(70) * s, br = dp(12 + 34 * charge) * s;
            if (ph > 0.6f) { float k = seg(ph, 0.6f, hph); k *= k; bx += (d[0] - bx) * k; by += (d[1] - by) * k; }
            if (ph < hph) {
                if (ph < 0.6f) for (int i = 0; i < 20; i++) {
                    double ang = i * 2.4;
                    float f = (t * 1.4f + i * 0.31f) % 1f, r = br + (1 - f) * dp(150) * s;
                    p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(alpha(col, f));
                    c.drawCircle(bx + (float) Math.cos(ang) * r, by + (float) Math.sin(ang) * r, dp(2.5f) * s, p);
                }
                orb(c, bx, by, br, col);
            }
        }
        float since = t - e.hit;
        if (since >= 0 && since < 0.35f) impact(c, d[0], d[1], dp(e.type == 3 ? 90 : 42) * s * (0.7f + since), col);
    }

    // ---------- drawing ----------

    private void drawBuddy(Canvas c, int i, float x, float y, float s, float rot, boolean faceLeft, float t) {
        float w = dp(96) * s, h = dp(64) * s;
        if (w < 2) return;
        c.save();
        c.rotate(rot, x, y);
        if (faceLeft) c.scale(-1, 1, x, y);
        if (i == ROBOT) robot(c, x, y, s, t);
        else if (art[i] != null) {
            art[i].setBounds((int) (x - w / 2), (int) (y - h / 2), (int) (x + w / 2), (int) (y + h / 2));
            art[i].draw(c);
        }
        c.restore();
    }

    /** Same Robo-Police as the one that chases the fox: black body, blue/red light, cyan eyes, wheels. */
    private void robot(Canvas c, float x, float y, float s, float t) {
        boolean blue = ((int) (t * 5.5f)) % 2 == 0;
        y += dp(6) * s;
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setColor(blue ? 0xFF3C8DFF : 0xFFE8231A); c.drawCircle(x, y - dp(40) * s, dp(6) * s, p);
        p.setColor(blue ? 0x553C8DFF : 0x55E8231A); c.drawCircle(x, y - dp(40) * s, dp(16) * s, p);
        p.setColor(0xFF1A1A1A); c.drawRoundRect(x - dp(22) * s, y - dp(32) * s, x + dp(22) * s, y + dp(6) * s, dp(8) * s, dp(8) * s, p);
        p.setColor(0xFF2BD9FF); c.drawCircle(x - dp(9) * s, y - dp(14) * s, dp(4) * s, p); c.drawCircle(x + dp(9) * s, y - dp(14) * s, dp(4) * s, p);
        p.setColor(0xFF1A1A1A); c.drawRect(x - dp(14) * s, y + dp(6) * s, x + dp(14) * s, y + dp(16) * s, p);
        c.drawCircle(x - dp(12) * s, y + dp(20) * s, dp(6) * s, p); c.drawCircle(x + dp(12) * s, y + dp(20) * s, dp(6) * s, p);
    }

    private void hpBar(Canvas c, float x, float y, float s, float v, int col) {
        float w = dp(54) * s, h = dp(5) * s;
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setColor(0x33000000); c.drawRoundRect(x - w / 2, y, x + w / 2, y + h, h, h, p);
        p.setColor(v < 0.3f ? 0xFFE8231A : col); c.drawRoundRect(x - w / 2, y, x - w / 2 + w * v, y + h, h, h, p);
    }

    /** Handwritten-looking text, like it was written on the board. */
    private void ink(Canvas c, String s, float x, float y, float size, int col, float a, float skew) {
        if (a <= 0 || size < 2) return;
        c.save(); c.rotate(skew, x, y);
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create("casual", Typeface.BOLD)); p.setTextSize(size);
        p.setColor(alpha(col, a)); c.drawText(s, x, y, p);
        c.restore();
    }

    private void bubble(Canvas c, String text, float x, float y, float k, int col, float s) {
        if (k <= 0) return;
        float sc = s * (0.75f + 0.25f * ease(k));
        p.setShader(null); p.setTypeface(Typeface.create("casual", Typeface.BOLD)); p.setTextSize(dp(14) * sc); p.setTextAlign(Paint.Align.CENTER);
        float w = p.measureText(text) + dp(18) * sc, h = dp(28) * sc;
        x = Math.max(w / 2 + dp(6), Math.min(getWidth() - w / 2 - dp(6), x));
        RectF r = new RectF(x - w / 2, y - h, x + w / 2, y);
        p.setStyle(Paint.Style.FILL); p.setColor(alpha(0xFFFFFFFF, 0.95f * k)); c.drawRoundRect(r, h / 2, h / 2, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2) * sc); p.setColor(alpha(col, k)); c.drawRoundRect(r, h / 2, h / 2, p);
        p.setStyle(Paint.Style.FILL); p.setColor(alpha(0xFF1A1A1A, k)); c.drawText(text, x, y - h * 0.32f, p);
    }

    private void orb(Canvas c, float x, float y, float r, int col) {
        if (r < 1) return;
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(x, y, r * 1.5f, new int[]{Color.WHITE, alpha(col, 0.9f), col & 0x00FFFFFF}, new float[]{0.25f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r * 1.5f, p);
        p.setShader(null);
    }

    private void impact(Canvas c, float x, float y, float r, int col) {
        Path s = new Path();
        int n = 12;
        for (int i = 0; i <= n * 2; i++) {
            double a = i / (double) (n * 2) * Math.PI * 2;
            float rr = (i % 2 == 0) ? r : r * (0.45f + 0.15f * rnd.nextFloat());
            float px = x + (float) Math.cos(a) * rr, py = y + (float) Math.sin(a) * rr;
            if (i == 0) s.moveTo(px, py); else s.lineTo(px, py);
        }
        s.close();
        p.setShader(null);
        p.setStyle(Paint.Style.FILL); p.setColor(0xFFFFE65A); c.drawPath(s, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setColor(alpha(col, 1)); c.drawPath(s, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void crown(Canvas c, float x, float y, float r, float k) {
        if (k <= 0) return;
        Path cr = new Path();
        cr.moveTo(x - r, y); cr.lineTo(x - r, y - r * 0.9f); cr.lineTo(x - r * 0.5f, y - r * 0.4f); cr.lineTo(x, y - r * 1.1f);
        cr.lineTo(x + r * 0.5f, y - r * 0.4f); cr.lineTo(x + r, y - r * 0.9f); cr.lineTo(x + r, y); cr.close();
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(alpha(0xFFFFC83C, k)); c.drawPath(cr, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(r * 0.12f); p.setColor(alpha(0xFF1A1A1A, k)); c.drawPath(cr, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void twinkle(Canvas c, float x, float y, float r) {
        if (r <= 0) return;
        Path s = new Path();
        for (int i = 0; i < 8; i++) {
            double a = i / 8.0 * Math.PI * 2;
            float rr = i % 2 == 0 ? r : r * 0.22f;
            float px = x + (float) Math.cos(a) * rr, py = y + (float) Math.sin(a) * rr;
            if (i == 0) s.moveTo(px, py); else s.lineTo(px, py);
        }
        s.close();
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(0xFFFFC83C);
        c.drawPath(s, p);
    }
}
