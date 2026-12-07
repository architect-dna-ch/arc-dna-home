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
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * ⚔ Buddy battle royale on the whiteboard, in real time: all nine buddies fight at once. Brawlers
 * chase and punch, shooters keep their distance and fire, everyone hops, dashes and teleports behind
 * people. Hits fill the energy bar; full = an ultimate that blasts everyone nearby. Damage numbers,
 * combos, knock-outs that fly off with a twinkle, sudden death if it drags on. Lives in board
 * coordinates (pans and zooms with the board), hits shake the board, touches go straight through.
 */
final class BattleView extends View {
    interface Host {
        void toScreen(float[] pt);
        float zoom();
        void shake(float dx, float dy);
        void done();
    }

    private static final String[] NAME = {"FUCHS", "ROBO-POLIZEI", "HASE", "DRACHE", "ENTE", "F1", "EISBÄR", "EULE", "PANDA"};
    private static final String[] ULT = {"NEUN-SCHWÄNZE-SUPERNOVA!!", "OMEGA-STRAFZETTEL!!", "GIGA-MÖHREN-METEOR!!", "INFERNO-DRACHENSTURM!!",
        "MEGA-QUAK-APOKALYPSE!!", "BOXENSTOPP-DES-TODES!!", "ABSOLUTER NULLPUNKT!!", "MITTERNACHTS-ORAKEL!!", "BAMBUS-ARMAGEDDON!!"};
    private static final int[] COL = {0xFFFF8223, 0xFF3C8DFF, 0xFFFF6FA8, 0xFFE8231A, 0xFFFFC83C, 0xFFB5271E, 0xFF5AD2FF, 0xFF9B6BFF, 0xFF3CB46E};
    private static final boolean[] RANGED = {false, true, false, true, true, false, false, true, false};
    private static final float[] SPEED = {300, 230, 340, 250, 260, 420, 220, 270, 240};
    private static final int ROBOT = 1;
    private static final float FIGHT_AT = 1.8f, SUDDEN = 35f;

    private static final class F {
        int i, target = -1, combo, side = 1;
        float x, y, vx, vy, hp = 100, en, cd, hop, hopV, stun, ult = -1, comboT, koT = -1, koDir, flash;
    }

    private static final class Shot { int owner; float x, y, vx, vy, life; }

    private static final class Fx {
        int kind;               // 0 impact, 1 ring, 2 popup text, 3 afterimage
        int who, col;
        float x, y, r, t0, life;
        String txt;
    }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random();
    private final Host host;
    private final Drawable[] art = new Drawable[9];
    private final float ax, ay, z0, arena;
    private final F[] f = new F[9];
    private final float[][] slot = new float[9][];
    private final List<Shot> shots = new ArrayList<>();
    private final List<Fx> fx = new ArrayList<>();
    private final long born = SystemClock.uptimeMillis();
    private final float[] tmp = new float[2];
    private float t, last, shakeAmp, tFinal = -1;
    private int winner = -1;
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
        arena = screenMin * 0.40f / z0;
        for (int i = 0; i < 9; i++) {
            double a = -Math.PI / 2 + i * Math.PI * 2 / 9;
            slot[i] = new float[]{ax + (float) Math.cos(a) * arena * 1.2f, ay + (float) Math.sin(a) * arena * 0.85f};
            F b = new F();
            b.i = i;
            b.x = slot[i][0] + (float) Math.cos(a) * bu(700);
            b.y = slot[i][1] + (float) Math.sin(a) * bu(700);
            b.side = rnd.nextBoolean() ? 1 : -1;
            b.cd = 0.3f + rnd.nextFloat();
            f[i] = b;
        }
        setClickable(false);
        setFocusable(false);
    }

    @Override public boolean onTouchEvent(MotionEvent e) { return false; }

    void stop() { finish(); }

    private void finish() {
        if (finished) return;
        finished = true;
        host.shake(0, 0);
        post(host::done);
    }

    @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); host.shake(0, 0); }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    private float bu(float v) { return dp(v) / z0; }
    private static float ease(float k) { k = Math.max(0, Math.min(1, k)); return k * k * (3 - 2 * k); }
    private static float seg(float t, float a, float b) { return Math.max(0, Math.min(1, (t - a) / (b - a))); }
    private static int alpha(int col, float a) { return (col & 0x00FFFFFF) | ((int) (255 * Math.max(0, Math.min(1, a))) << 24); }
    private boolean alive(F b) { return b.koT < 0; }

    private void buzz(long ms, int amp) {
        long now = SystemClock.uptimeMillis();
        if (now - lastBuzz < 90) return;
        lastBuzz = now;
        try { getContext().getSystemService(Vibrator.class).vibrate(VibrationEffect.createOneShot(ms, amp)); } catch (Exception ignored) { }
    }

    private Fx fx(int kind, float x, float y, float r, int col, float life) {
        Fx e = new Fx();
        e.kind = kind; e.x = x; e.y = y; e.r = r; e.col = col; e.t0 = t; e.life = life;
        fx.add(e);
        return e;
    }

    // ================= simulation =================

    private void hit(F a, F d, float dmg, float knock) {
        if (!alive(d)) return;
        if (t > SUDDEN) dmg *= 1 + (t - SUDDEN) * 0.15f;
        d.hp -= dmg;
        float dx = d.x - a.x, dy = d.y - a.y, dl = (float) Math.hypot(dx, dy) + 0.01f;
        d.vx += dx / dl * bu(knock);
        d.vy += dy / dl * bu(knock);
        d.stun = Math.max(d.stun, 0.18f);
        d.flash = 0.12f;
        a.en = Math.min(100, a.en + dmg * 1.5f);
        d.en = Math.min(100, d.en + dmg * 0.9f);
        a.combo++;
        a.comboT = 1.3f;
        fx(0, d.x, d.y - d.hop, bu(26 + dmg * 1.6f), COL[a.i], 0.22f);
        Fx n = fx(2, d.x + (rnd.nextFloat() - 0.5f) * bu(30), d.y - d.hop - bu(30), 0, COL[a.i], 0.8f);
        n.txt = "-" + Math.round(dmg);
        shakeAmp = Math.max(shakeAmp, dp(3 + dmg * 0.25f));
        buzz(25, 140);
        if (d.hp <= 0) {
            d.hp = 0;
            d.koT = t;
            d.koDir = dx >= 0 ? 1 : -1;
            Fx k = fx(2, d.x, d.y - bu(10), 1, 0xFFB5271E, 1.4f);
            k.txt = "K.O.!";
            shakeAmp = Math.max(shakeAmp, dp(12));
            buzz(140, 255);
        }
    }

    private F pickTarget(F b) {
        F best = null;
        float bd = Float.MAX_VALUE;
        boolean random = rnd.nextFloat() < 0.35f;
        List<F> cand = new ArrayList<>();
        for (F o : f) {
            if (o == b || !alive(o)) continue;
            cand.add(o);
            float d = (float) Math.hypot(o.x - b.x, o.y - b.y);
            if (d < bd) { bd = d; best = o; }
        }
        if (cand.isEmpty()) return null;
        return random ? cand.get(rnd.nextInt(cand.size())) : best;
    }

    private void step(float dt) {
        int aliveCount = 0;
        for (F b : f) if (alive(b)) aliveCount++;
        if (aliveCount <= 1 && tFinal < 0) {
            tFinal = t;
            for (F b : f) if (alive(b)) winner = b.i;
            buzz(300, 255);
        }
        for (F b : f) {
            if (!alive(b)) continue;
            b.cd -= dt; b.stun -= dt; b.comboT -= dt; b.flash -= dt;
            if (b.comboT < 0) b.combo = 0;
            b.hop += b.hopV * dt;
            b.hopV -= bu(1400) * dt;
            if (b.hop < 0) { b.hop = 0; b.hopV = 0; }

            if (t < FIGHT_AT) {                              // run in to the ring
                b.x += (slot[b.i][0] - b.x) * Math.min(1, dt * 4);
                b.y += (slot[b.i][1] - b.y) * Math.min(1, dt * 4);
                continue;
            }
            if (tFinal >= 0) {                               // champion walks to the middle, hops for joy
                b.x += (ax - b.x) * Math.min(1, dt * 3);
                b.y += (ay - b.y) * Math.min(1, dt * 3);
                if (b.hop == 0 && t - tFinal > 1) b.hopV = bu(380);
                continue;
            }
            if (b.ult >= 0) {                                // charging the ultimate: everyone nearby is in trouble
                b.ult += dt;
                b.vx *= 0.85f; b.vy *= 0.85f;
                if (b.ult > 1.0f) {
                    float R = bu(260);
                    for (F o : f) if (o != b && alive(o) && Math.hypot(o.x - b.x, o.y - b.y) < R) { hit(b, o, 26, 1300); o.stun = 0.6f; o.hopV = bu(450); }
                    fx(1, b.x, b.y, R, COL[b.i], 0.6f);
                    fx(0, b.x, b.y, bu(120), COL[b.i], 0.35f);
                    shakeAmp = dp(22);
                    buzz(260, 255);
                    b.ult = -1;
                    b.en = 0;
                }
                continue;
            }
            F tg = b.target >= 0 ? f[b.target] : null;
            if (tg == null || !alive(tg) || rnd.nextFloat() < dt * 0.25f) { tg = pickTarget(b); b.target = tg == null ? -1 : tg.i; }
            if (tg != null && b.stun <= 0) {
                float dx = tg.x - b.x, dy = tg.y - b.y, d = (float) Math.hypot(dx, dy) + 0.01f;
                float nx = dx / d, ny = dy / d;
                float pref = RANGED[b.i] ? bu(200) : bu(50);
                float acc = bu(SPEED[b.i]) * 5;
                float toward = d > pref + bu(25) ? 1 : (RANGED[b.i] && d < pref - bu(60) ? -1 : 0);
                if (rnd.nextFloat() < dt * 0.4f) b.side = -b.side;
                b.vx += (nx * toward - ny * b.side * 0.6f) * acc * dt;
                b.vy += (ny * toward + nx * b.side * 0.6f) * acc * dt;
                if (!RANGED[b.i]) {
                    if (d < bu(75) && b.cd <= 0) {
                        hit(b, tg, 5 + rnd.nextInt(8), 520);
                        b.vx += nx * bu(200); b.vy += ny * bu(200);
                        b.cd = 0.28f + rnd.nextFloat() * 0.3f;
                    } else if (d > bu(110) && d < bu(260) && b.cd <= 0 && rnd.nextFloat() < dt * 3) {
                        b.vx = nx * bu(SPEED[b.i]) * 3.4f; b.vy = ny * bu(SPEED[b.i]) * 3.4f;   // dash
                        Fx g = fx(3, b.x, b.y, 0, COL[b.i], 0.3f); g.who = b.i;
                        b.cd = 0.15f;
                    }
                } else if (b.cd <= 0 && d < bu(480)) {
                    Shot s = new Shot();
                    s.owner = b.i;
                    s.x = b.x; s.y = b.y - b.hop - bu(6);
                    float sp = bu(560);
                    s.vx = nx * sp; s.vy = ny * sp;
                    shots.add(s);
                    b.cd = 0.45f + rnd.nextFloat() * 0.45f;
                }
                if (b.en >= 100) {
                    b.ult = 0;
                    Fx u = fx(2, b.x, b.y - bu(80), 2, COL[b.i], 1.3f);
                    u.txt = ULT[b.i];
                    u.who = b.i;
                }
                if (b.hop == 0 && rnd.nextFloat() < dt * 0.6f) b.hopV = bu(340);
                if (rnd.nextFloat() < dt * 0.07f) {           // teleport behind the target
                    Fx g = fx(3, b.x, b.y, 0, COL[b.i], 0.35f); g.who = b.i;
                    b.x = tg.x + (b.x < tg.x ? bu(55) : -bu(55));
                    b.y = tg.y + (rnd.nextFloat() - 0.5f) * bu(30);
                    b.cd = 0;
                }
            }
            float sp = (float) Math.hypot(b.vx, b.vy), max = bu(SPEED[b.i]) * (b.stun > 0 ? 6 : 3.6f);
            if (sp > max) { b.vx *= max / sp; b.vy *= max / sp; }
            float fr = (float) Math.pow(0.04, dt);
            b.vx *= fr; b.vy *= fr;
            b.x += b.vx * dt; b.y += b.vy * dt;
            // soft arena wall (an ellipse round the anchor)
            float ex = (b.x - ax) / (arena * 1.35f), ey = (b.y - ay) / (arena * 0.95f), el = (float) Math.hypot(ex, ey);
            if (el > 1) {
                b.x = ax + ex / el * arena * 1.35f;
                b.y = ay + ey / el * arena * 0.95f;
                b.vx *= -0.5f; b.vy *= -0.5f;
            }
        }
        // keep them from standing inside each other
        for (int i = 0; i < 9; i++) for (int j = i + 1; j < 9; j++) {
            F a = f[i], b = f[j];
            if (!alive(a) || !alive(b)) continue;
            float dx = b.x - a.x, dy = b.y - a.y, d = (float) Math.hypot(dx, dy) + 0.01f, min = bu(46);
            if (d < min) { float push = (min - d) / 2; a.x -= dx / d * push; a.y -= dy / d * push; b.x += dx / d * push; b.y += dy / d * push; }
        }
        for (Iterator<Shot> it = shots.iterator(); it.hasNext(); ) {
            Shot s = it.next();
            s.x += s.vx * dt; s.y += s.vy * dt; s.life += dt;
            boolean gone = s.life > 1.4f;
            for (F o : f) {
                if (gone) break;
                if (o.i == s.owner || !alive(o) || o.hop > bu(28)) continue;   // hopping dodges
                if (Math.hypot(o.x - s.x, o.y - s.y) < bu(30)) { hit(f[s.owner], o, 6 + rnd.nextInt(8), 380); gone = true; }
            }
            if (gone) it.remove();
        }
        for (Iterator<Fx> it = fx.iterator(); it.hasNext(); ) if (t - it.next().t0 > 2) it.remove();
    }

    // ================= drawing =================

    private void screen(float[] b) { host.toScreen(b); }

    @Override protected void onDraw(Canvas c) {
        float now = (SystemClock.uptimeMillis() - born) / 1000f;
        float dt = Math.min(0.05f, Math.max(0, now - last));
        last = now;
        int sub = 2;
        for (int k = 0; k < sub; k++) { t += dt / sub; step(dt / sub); }
        if (tFinal >= 0 && t > tFinal + 4.5f) { finish(); return; }

        shakeAmp *= (float) Math.pow(0.002, dt);
        if (shakeAmp > dp(0.5f)) host.shake((rnd.nextFloat() - 0.5f) * shakeAmp, (rnd.nextFloat() - 0.5f) * shakeAmp); else host.shake(0, 0);

        float s = host.zoom() / z0 * 1.2f;
        float[] ctr = {ax, ay};
        screen(ctr);
        if (t < FIGHT_AT + 0.8f) {
            float a = seg(t, 0.2f, 0.6f) * (1 - seg(t, FIGHT_AT + 0.3f, FIGHT_AT + 0.8f));
            ink(c, t < FIGHT_AT ? "⚔ BUDDY-KAMPF ⚔" : "LOS!", ctr[0], ctr[1], dp(t < FIGHT_AT ? 34 : 60) * s, 0xFFB5271E, a, -4);
        }
        if (t > SUDDEN && tFinal < 0) ink(c, "SUDDEN DEATH", ctr[0], ctr[1] - dp(150) * s, dp(22) * s, 0xFFE8231A, 0.5f + 0.5f * (float) Math.sin(t * 8), -3);

        // rings + afterimages under everyone
        for (Fx e : fx) {
            float k = (t - e.t0) / e.life;
            if (k < 0 || k > 1) continue;
            float[] q = {e.x, e.y};
            screen(q);
            if (e.kind == 1) {
                p.setShader(null); p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(10) * s * (1 - k)); p.setColor(alpha(e.col, 1 - k));
                c.drawCircle(q[0], q[1], e.r * host.zoom() * ease(k), p);
                p.setStyle(Paint.Style.FILL); p.setColor(alpha(e.col, 0.25f * (1 - k)));
                c.drawCircle(q[0], q[1], e.r * host.zoom() * ease(k), p);
            } else if (e.kind == 3) {
                int l = c.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) (110 * (1 - k)));
                drawBuddy(c, e.who, q[0], q[1], s, 0, false, t);
                c.restoreToCount(l);
            }
        }

        // shadows, then buddies
        for (F b : f) {
            if (!alive(b)) continue;
            float[] q = {b.x, b.y};
            screen(q);
            p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(0x22000000);
            float sh = 1 - Math.min(0.6f, b.hop / bu(80));
            c.drawOval(q[0] - dp(30) * s * sh, q[1] + dp(22) * s - dp(5) * s, q[0] + dp(30) * s * sh, q[1] + dp(22) * s + dp(5) * s, p);
        }
        for (F b : f) {
            float[] q = {b.x, b.y - b.hop};
            screen(q);
            float x = q[0], y = q[1], rot = 0, sc = s;
            if (!alive(b)) {
                float since = t - b.koT;
                if (since > 1.9f) continue;
                float k = ease(Math.min(1, since / 1.3f));
                x += b.koDir * dp(260) * k; y -= dp(520) * k; rot = b.koDir * 900 * k; sc = s * (1 - 0.8f * k);
                if (since > 1.3f) { twinkle(c, x, y, dp(22) * (float) Math.sin(seg(since, 1.3f, 1.9f) * Math.PI)); continue; }
            } else if (b.stun > 0) {
                x += (rnd.nextFloat() - 0.5f) * dp(4) * s;
            }
            if (b.ult >= 0) charge(c, x, y - dp(60) * s, b.ult, COL[b.i], s);
            F tg = b.target >= 0 ? f[b.target] : null;
            boolean faceLeft = tg != null ? tg.x < b.x : b.vx < 0;
            if (b.i == winner) faceLeft = false;
            drawBuddy(c, b.i, x, y, sc, rot, faceLeft, t);
            if (b.flash > 0) {                                     // hit flash
                p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(0x88FFFFFF);
                c.drawCircle(x, y, dp(30) * s, p);
            }
            if (alive(b) && t > FIGHT_AT && tFinal < 0) {
                bar(c, x, y - dp(44) * s, s, b.hp / 100f, COL[b.i], dp(5));
                bar(c, x, y - dp(38) * s, s, b.en / 100f, b.en >= 100 ? 0xFFFFFFFF : 0xFFFFC83C, dp(2.5f));
                if (b.combo >= 3) ink(c, b.combo + " HITS!", x, y - dp(52) * s, dp(15) * s, COL[b.i], Math.min(1, b.comboT), -6);
            }
        }

        // shots
        for (Shot sh : shots) {
            float[] q = {sh.x, sh.y};
            screen(q);
            float[] tl = {sh.x - sh.vx * 0.06f, sh.y - sh.vy * 0.06f};
            screen(tl);
            p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(dp(7) * s); p.setColor(alpha(COL[sh.owner], 0.45f)); c.drawLine(tl[0], tl[1], q[0], q[1], p);
            orb(c, q[0], q[1], dp(7) * s, COL[sh.owner]);
        }

        // impacts and text on top
        for (Fx e : fx) {
            float k = (t - e.t0) / e.life;
            if (k < 0 || k > 1) continue;
            float[] q = {e.x, e.y};
            screen(q);
            if (e.kind == 0) impact(c, q[0], q[1], e.r * host.zoom() * (0.7f + 0.5f * k), e.col, 1 - k * k);
            else if (e.kind == 2) {
                if (e.r == 2) bubble(c, e.txt, q[0], q[1], Math.min(1, k * 8) * (1 - seg(k, 0.85f, 1)), e.col, s);
                else ink(c, e.txt, q[0], q[1] - dp(40) * s * k, dp(e.r == 1 ? 44 : 18) * s * (e.r == 1 ? 1 + 0.4f * (1 - seg(k, 0, 0.15f)) : 1), e.col, 1 - seg(k, 0.7f, 1), e.r == 1 ? -10 : 0);
            }
        }

        if (tFinal >= 0 && winner < 0) ink(c, "DOPPEL-K.O.! UNENTSCHIEDEN", ctr[0], ctr[1], dp(30) * s, 0xFFB5271E, seg(t, tFinal + 0.3f, tFinal + 0.6f), -4);
        // champion
        if (tFinal >= 0 && winner >= 0) {
            float k = seg(t, tFinal + 0.4f, tFinal + 0.9f);
            float[] q = {f[winner].x, f[winner].y - f[winner].hop};
            screen(q);
            crown(c, q[0], q[1] - dp(42) * s, dp(16) * s, k);
            bubble(c, NAME[winner] + " IST CHAMPION! 🏆", q[0], q[1] - dp(72) * s, k, COL[winner], s);
            for (int i = 0; i < 30; i++) {
                float fl = (t * 0.6f + i * 0.137f) % 1f;
                float cx = q[0] + (float) Math.sin(i * 2.3 + t) * dp(160) * s, cy = q[1] - dp(180) * s + fl * dp(280) * s;
                p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(alpha(COL[i % 9], k * (1 - fl)));
                c.drawRect(cx, cy, cx + dp(5) * s, cy + dp(8) * s, p);
            }
        }
        postInvalidateOnAnimation();
    }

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

    private void charge(Canvas c, float x, float y, float k, int col, float s) {
        float r = dp(10 + 30 * Math.min(1, k)) * s;
        for (int i = 0; i < 18; i++) {
            double a = i * 2.4 + k * 3;
            float f = (k * 1.6f + i * 0.31f) % 1f, rr = r + (1 - f) * dp(120) * s;
            p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(alpha(col, f));
            c.drawCircle(x + (float) Math.cos(a) * rr, y + (float) Math.sin(a) * rr, dp(2.5f) * s, p);
        }
        orb(c, x, y, r, col);
    }

    private void bar(Canvas c, float x, float y, float s, float v, int col, float hh) {
        float w = dp(54) * s, h = hh * s;
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setColor(0x33000000); c.drawRoundRect(x - w / 2, y, x + w / 2, y + h, h, h, p);
        p.setColor(v < 0.3f && hh > dp(3) ? 0xFFE8231A : col); c.drawRoundRect(x - w / 2, y, x - w / 2 + w * Math.max(0, v), y + h, h, h, p);
    }

    private void ink(Canvas c, String s, float x, float y, float size, int col, float a, float skew) {
        if (a <= 0 || size < 2) return;
        c.save(); c.rotate(skew, x, y);
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create("casual", Typeface.BOLD)); p.setTextSize(size);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(size * 0.12f); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(alpha(0xFFFFFFFF, a * 0.9f));
        c.drawText(s, x, y, p);
        p.setStyle(Paint.Style.FILL); p.setColor(alpha(col, a)); c.drawText(s, x, y, p);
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

    private void impact(Canvas c, float x, float y, float r, int col, float a) {
        if (r < 1 || a <= 0) return;
        Path s = new Path();
        int n = 10;
        for (int i = 0; i <= n * 2; i++) {
            double an = i / (double) (n * 2) * Math.PI * 2;
            float rr = (i % 2 == 0) ? r : r * (0.45f + 0.15f * rnd.nextFloat());
            float px = x + (float) Math.cos(an) * rr, py = y + (float) Math.sin(an) * rr;
            if (i == 0) s.moveTo(px, py); else s.lineTo(px, py);
        }
        s.close();
        p.setShader(null);
        p.setStyle(Paint.Style.FILL); p.setColor(alpha(0xFFFFE65A, a)); c.drawPath(s, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setColor(alpha(col, a)); c.drawPath(s, p);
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
