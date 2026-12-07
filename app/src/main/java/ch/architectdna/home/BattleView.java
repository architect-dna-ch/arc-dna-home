package ch.architectdna.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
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

import java.util.Random;

/**
 * ⚔ Anime battle on the whiteboard: the fox against the Robo-Police.
 * Cinema bars → VS splash → trash talk → dash clashes → beam struggle → explosion →
 * transformation (Final Form / Mecha-Modus) → teleport combo rush → ultimate attack → K.O. → victory line.
 * HP bars in the top cinema bar. Random winner, moves and lines every time. Tap = skip.
 */
final class BattleView extends View {
    interface Done { void done(); }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random();
    private final Drawable fox;
    private final Done done;
    private final long born = SystemClock.uptimeMillis();
    private final boolean foxWins;
    private final int seed;
    private final String foxMove, robotMove, foxTaunt, robotTaunt, ultName, victoryLine;
    private long lastBuzz;
    private int lastBeat = -1;

    private static final float T_BARS = 0.6f, T_VS = 2.4f, T_POWER = 4.2f, T_DASH = 7.2f, T_BOOM = 10.6f,
        T_TRANS = 11.6f, T_RUSH = 14.0f, T_ULT = 17.2f, T_THROW = 19.2f, T_HIT = 19.8f, T_END = 23.5f;
    private static final int BEATS = 12;

    private static final int FOX = Color.rgb(255, 130, 35), ROB = Color.rgb(70, 150, 255),
        GOLD = Color.rgb(255, 210, 60), RED = Color.rgb(255, 55, 60);

    BattleView(Context c, Drawable fox, Done done) {
        super(c);
        this.fox = fox == null ? null : fox.mutate();
        this.done = done;
        foxWins = rnd.nextBoolean();
        seed = rnd.nextInt(100000);
        foxMove = pick("FUCHSFEUER-KLAUE!", "SCHWEIF-WIRBELSTURM!", "NEUN-SCHWÄNZE-STOSS!", "TINTEN-TORNADO!");
        robotMove = pick("RADIERGUMMI-KANONE!", "BLAULICHT-BLITZ!", "PARAGRAPH-STRAHL!", "ROBO-OMEGA-PULS!");
        foxTaunt = pick("Heute radiere ich DICH aus!", "Meine Schwänze sind schneller als dein Blaulicht!", "Bereit für eine Lektion, Blechdose?");
        robotTaunt = pick("Halt! Sie sind verhaftet!", "Kritzeln ohne Bewilligung? Strafbar!", "Widerstand ist zwecklos. Biep.");
        ultName = foxWins ? pick("NEUN-SCHWÄNZE-SUPERNOVA!!", "FUCHSGEIST-METEOR!!", "KITSUNE-ENDGAME!!")
                          : pick("OMEGA-STRAFZETTEL!!", "GIGA-BLAULICHT-BOMBE!!", "PARAGRAPH-ARMAGEDDON!!");
        victoryLine = foxWins ? pick("Nächstes Mal mehr Akku, Blechdose!", "Fuchs 1, Paragraphen 0.", "Das war nicht mal meine Endform.")
                              : pick("Sie haben das Recht zu schweigen.", "Fall abgeschlossen. Biep.", "Bussgeld: 1 flauschiger Schwanz.");
        setClickable(true);
    }

    private String pick(String... a) { return a[rnd.nextInt(a.length)]; }
    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    /** Deterministic 0..1 noise so a beat keeps the same spot across frames. */
    private float hr(int n) { int x = n * 374761393 + seed * 668265263; x = (x ^ (x >>> 13)) * 1274126177; x ^= x >>> 16; return (x & 0xFFFFFF) / (float) 0xFFFFFF; }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP) finish();
        return true;
    }

    private boolean finished;
    private void finish() { if (finished) return; finished = true; if (done != null) post(done::done); }   // not during draw

    private void buzz(long ms, int amp) {
        long now = SystemClock.uptimeMillis();
        if (now - lastBuzz < 120) return;
        lastBuzz = now;
        try { getContext().getSystemService(Vibrator.class).vibrate(VibrationEffect.createOneShot(ms, amp)); } catch (Exception ignored) { }
    }

    private static float ease(float k) { k = Math.max(0, Math.min(1, k)); return k * k * (3 - 2 * k); }
    private static float seg(float t, float a, float b) { return Math.max(0, Math.min(1, (t - a) / (b - a))); }
    private static int alpha(int col, float a) { return (col & 0x00FFFFFF) | ((int) (255 * Math.max(0, Math.min(1, a))) << 24); }

    private float hp(boolean isFox, float t) {
        boolean win = isFox == foxWins;
        float v = 100;
        v -= 15 * seg(t, T_POWER, T_DASH);
        v -= 15 * seg(t, T_BOOM - 0.1f, T_BOOM + 0.3f);
        v -= (win ? 15 : 40) * seg(t, T_RUSH, T_ULT);
        if (!win) v -= 30 * seg(t, T_HIT, T_HIT + 0.35f);
        return Math.max(0, v);
    }

    @Override protected void onDraw(Canvas c) {
        float t = (SystemClock.uptimeMillis() - born) / 1000f;
        if (t > T_END) { finish(); return; }
        float w = getWidth(), h = getHeight(), gy = h * 0.6f;
        float sz = Math.min(w, h) * 0.22f;
        float hx1 = w * 0.22f, hx2 = w * 0.78f;
        boolean powered = t > T_TRANS + 0.9f;

        // ---------- screen shake ----------
        float shake = 0;
        if (t > T_DASH - 0.9f && t < T_DASH) shake = dp(10) * (1 - seg(t, T_DASH - 0.9f, T_DASH));
        if (t > T_BOOM - 0.3f && t < T_BOOM + 0.8f) shake = dp(22) * (1 - seg(t, T_BOOM, T_BOOM + 0.8f));
        if (t > T_TRANS && t < T_TRANS + 1.6f) shake = dp(6);
        if (t > T_RUSH && t < T_ULT) shake = dp(5);
        if (t > T_HIT - 0.1f && t < T_HIT + 0.7f) shake = dp(26);
        c.save();
        if (shake > 0) c.translate((rnd.nextFloat() - 0.5f) * shake, (rnd.nextFloat() - 0.5f) * shake);

        // ---------- backdrop ----------
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        float dim = seg(t, 0, T_BARS) * (1 - seg(t, T_END - 1.2f, T_END));
        p.setColor(Color.argb((int) (160 * dim), 8, 8, 14));
        c.drawRect(-60, -60, w + 60, h + 60, p);
        if (t > T_TRANS && t < T_HIT + 0.5f) {              // stormy sky once things get serious
            float k = seg(t, T_TRANS, T_TRANS + 0.6f) * (1 - seg(t, T_HIT, T_HIT + 0.5f));
            p.setShader(new LinearGradient(0, 0, 0, h, Color.argb((int) (150 * k), 60, 20, 90), Color.argb(0, 0, 0, 0), Shader.TileMode.CLAMP));
            c.drawRect(-60, -60, w + 60, h + 60, p);
            p.setShader(null);
            if (rnd.nextFloat() < 0.12f) lightning(c, w * rnd.nextFloat(), h);
        }

        // ---------- positions ----------
        float fx = hx1, fy = gy, rx = hx2, ry = gy, frot = 0, rrot = 0, fsc = 1, rsc = 1;
        float inK = ease(seg(t, T_BARS, T_VS));
        fx = -sz + (hx1 + sz) * inK;
        rx = w + sz - (w - hx2 + sz) * inK;
        if (t > T_POWER && t < T_DASH) {                   // three dash exchanges
            float local = (t - T_POWER) / (T_DASH - T_POWER) * 3f;
            float ph = local - (int) local;
            float rush = ph < 0.45f ? ease(ph / 0.45f) : 1 - ease((ph - 0.45f) / 0.55f);
            fx = hx1 + (w * 0.5f - sz * 0.55f - hx1) * rush;
            rx = hx2 - (hx2 - (w * 0.5f + sz * 0.55f)) * rush;
            speedLines(c, w, h, gy, rush);
        }
        if (t > T_BOOM && t < T_TRANS) {                   // blown apart, then walk back in
            float out = ease(seg(t, T_BOOM, T_BOOM + 0.4f)) * (1 - ease(seg(t, T_BOOM + 0.5f, T_TRANS)));
            fx -= w * 0.14f * out; rx += w * 0.14f * out;
            frot = -25 * out; rrot = 25 * out;
        }
        if (t > T_TRANS) {                                 // floating from now on
            float lift = h * 0.07f * ease(seg(t, T_TRANS, T_TRANS + 0.7f));
            fy -= lift + (float) Math.sin(t * 3) * dp(4);
            ry -= lift + (float) Math.sin(t * 3 + 1) * dp(4);
        }
        float[] prev = null;
        if (t > T_RUSH && t < T_ULT) {                     // teleport combo rush
            float bt = (t - T_RUSH) / (T_ULT - T_RUSH) * BEATS;
            int b = (int) bt;
            float[] cur = beatPos(b, w, h, sz);
            fx = cur[0]; fy = cur[1]; rx = cur[2]; ry = cur[3];
            if (b > 0) prev = beatPos(b - 1, w, h, sz);
            float ph = bt - b;
            boolean foxHits = attacker(b);
            if (ph < 0.35f) {
                float mx = (fx + rx) / 2, my = (fy + ry) / 2;
                focusLines(c, w, h, mx, my, sz * 1.2f, 1 - ph / 0.35f);
                impact(c, mx, my, sz * (1.0f + 0.6f * hr(b * 5)), t);
                if (foxHits) rrot = 18; else frot = -18;
            }
            if (b != lastBeat) { lastBeat = b; buzz(35, 220); }
        }
        boolean foxLoses = !foxWins;
        if (t > T_HIT) {                                   // loser launched into the sky
            float k = ease(seg(t, T_HIT, T_HIT + 1.3f));
            if (foxLoses) { fx -= w * 0.15f * k; fy -= h * 0.75f * k; frot = -k * 1080; fsc = 1 - 0.85f * k; }
            else { rx += w * 0.15f * k; ry -= h * 0.75f * k; rrot = k * 1080; rsc = 1 - 0.85f * k; }
        }

        // ---------- explosion + smoke ----------
        if (t > T_BOOM - 0.05f && t < T_TRANS + 0.3f) explosion(c, w / 2, gy, w, t - T_BOOM);

        // ---------- auras ----------
        if (t > T_VS && t < T_HIT + 0.2f) {
            float pk = seg(t, T_VS, T_POWER);
            float boost = powered ? 1.35f : 1f;
            aura(c, fx, fy, sz * boost, powered ? GOLD : FOX, pk, t);
            aura(c, rx, ry, sz * boost, powered ? RED : ROB, pk, t + 0.4f);
        }
        if (t > T_TRANS && t < T_RUSH) {                   // power pillars
            float k = seg(t, T_TRANS, T_TRANS + 0.4f) * (1 - seg(t, T_RUSH - 0.5f, T_RUSH));
            pillar(c, fx, fy, sz, GOLD, k, t);
            pillar(c, rx, ry, sz, RED, k, t + 2);
            if (t < T_TRANS + 0.9f && t > T_TRANS + 0.75f) { p.setShader(null); p.setColor(Color.argb(200, 255, 255, 255)); c.drawRect(-60, -60, w + 60, h + 60, p); buzz(160, 255); }
        }

        // ---------- beam struggle ----------
        if (t > T_DASH && t < T_BOOM) {
            float bk = seg(t, T_DASH, T_DASH + 0.5f);
            float drift = (float) Math.sin((t - T_DASH) * 2.6f) * 0.12f * (1 - seg(t, T_BOOM - 1.0f, T_BOOM));
            float meet = fx + (rx - fx) * (0.5f + drift);
            float grow = 1 + 0.6f * seg(t, T_BOOM - 1.2f, T_BOOM);
            beam(c, fx + sz * 0.4f, meet, fy, sz * 0.38f * bk * grow, FOX, t);
            beam(c, meet, rx - sz * 0.4f, ry, sz * 0.38f * bk * grow, ROB, t + 1);
            impact(c, meet, gy, sz * grow * (1.1f + 0.3f * (float) Math.sin(t * 30)), t);
            if (bk >= 1) buzz(25, 120);
        }

        // ---------- ultimate ----------
        float wx = foxWins ? fx : rx, wy = foxWins ? fy : ry, lx = foxWins ? rx : fx, ly = foxWins ? ry : fy;
        int wcol = foxWins ? GOLD : RED;
        if (t > T_ULT && t < T_HIT) {
            float ck = ease(seg(t, T_ULT, T_THROW));
            float bx = wx, by = wy - sz * 1.4f, br = sz * (0.2f + 1.0f * ck);
            if (t > T_THROW) {
                float k = seg(t, T_THROW, T_HIT); k = k * k;
                bx = wx + (lx - wx) * k; by = by + (ly - by) * k;
            } else {
                focusLines(c, w, h, bx, by, br * 1.6f, 0.6f);
                for (int i = 0; i < 36; i++) {             // energy sucked in from everywhere
                    double a = hr(i * 3 + 900) * Math.PI * 2;
                    float f = (t * 1.3f + hr(i * 3 + 901)) % 1f;
                    float r = br + (1 - f) * Math.max(w, h) * 0.5f;
                    p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(alpha(wcol, f));
                    c.drawCircle(bx + (float) Math.cos(a) * r, by + (float) Math.sin(a) * r, dp(2.5f) + dp(2) * f, p);
                }
                buzz(20, 90);
            }
            orb(c, bx, by, br, wcol, t);
        }

        // ---------- fighters (afterimages first) ----------
        if (prev != null) {
            ghost(c, prev[0], prev[1], sz, true, powered, t, 0);
            ghost(c, prev[2], prev[3], sz, false, powered, t, 0);
        }
        drawFox(c, fx, fy, sz * fsc, frot, powered, t);
        drawRobot(c, rx, ry, sz * rsc, rrot, t, powered);
        if (t > T_HIT + 1.3f && t < T_HIT + 2.0f) {       // the classic twinkle when the loser vanishes
            float k = seg(t, T_HIT + 1.3f, T_HIT + 2.0f);
            twinkle(c, foxLoses ? fx : rx, foxLoses ? fy : ry, dp(26) * (float) Math.sin(k * Math.PI));
        }

        // ---------- speech bubbles + shouts ----------
        if (t > T_VS + 0.1f && t < T_POWER) {
            bubble(c, foxTaunt, fx, fy - sz * 0.85f, seg(t, T_VS + 0.1f, T_VS + 0.3f), true, w);
            bubble(c, robotTaunt, rx, ry - sz * 0.85f + dp(50), seg(t, T_VS + 0.9f, T_VS + 1.1f), false, w);
        }
        if (t > T_DASH && t < T_BOOM) {
            shout(c, foxMove, w * 0.27f, h * 0.24f, FOX, seg(t, T_DASH, T_DASH + 0.4f), -6);
            shout(c, robotMove, w * 0.73f, h * 0.24f + dp(46), ROB, seg(t, T_DASH + 0.6f, T_DASH + 1.0f), 5);
        }
        if (t > T_TRANS + 0.3f && t < T_RUSH) {
            float a = seg(t, T_TRANS + 0.3f, T_TRANS + 0.6f) * (1 - seg(t, T_RUSH - 0.3f, T_RUSH));
            big(c, "FINAL FORM!", w * 0.27f, h * 0.27f, Math.min(w, h) * 0.075f, GOLD, a, -7);
            big(c, "MECHA-MODUS!", w * 0.73f, h * 0.27f + dp(40), Math.min(w, h) * 0.07f, RED, a, 6);
        }
        if (t > T_RUSH && t < T_ULT + 0.4f) {
            int n = Math.min(BEATS, (int) ((t - T_RUSH) / (T_ULT - T_RUSH) * BEATS) + 1);
            float pop = 1 + 0.25f * (1 - (((t - T_RUSH) / (T_ULT - T_RUSH) * BEATS) % 1f));
            big(c, n + " HITS!", w * 0.5f, h * 0.24f, Math.min(w, h) * 0.08f * pop, Color.rgb(255, 235, 80), 1 - seg(t, T_ULT, T_ULT + 0.4f), -5);
        }
        if (t > T_ULT && t < T_HIT) {
            shout(c, ultName, w / 2, h * 0.24f, wcol, seg(t, T_ULT + 0.3f, T_ULT + 0.7f), foxWins ? -5 : 5);
            if (t > T_ULT + 1.0f) bubble(c, "U-UNMÖGLICH...!", lx, ly - sz * 0.9f, seg(t, T_ULT + 1.0f, T_ULT + 1.2f), !foxWins, w);
        }
        if (t > T_HIT + 1.6f) bubble(c, victoryLine, wx, wy - sz * 1.0f, seg(t, T_HIT + 1.6f, T_HIT + 1.8f), foxWins, w);

        c.restore();

        // ---------- cinema bars + HP ----------
        float bar = h * 0.11f * ease(seg(t, 0, T_BARS)) * (1 - ease(seg(t, T_END - 1.0f, T_END)));
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(Color.BLACK);
        c.drawRect(0, 0, w, bar, p);
        c.drawRect(0, h - bar, w, h, p);
        if (bar > dp(30) && t > T_VS) hpBars(c, w, bar, t);

        // ---------- VS splash ----------
        if (t > T_BARS && t < T_VS + 0.3f) vs(c, w, h, seg(t, T_BARS, T_BARS + 0.3f) * (1 - seg(t, T_VS - 0.1f, T_VS + 0.3f)));
        if (t > T_POWER - 0.5f && t < T_POWER + 0.4f) {
            float a = seg(t, T_POWER - 0.5f, T_POWER - 0.35f) * (1 - seg(t, T_POWER + 0.1f, T_POWER + 0.4f));
            big(c, "KAMPF!", w / 2, h * 0.5f, Math.min(w, h) * 0.2f, Color.rgb(255, 230, 60), a, -6);
        }

        // ---------- explosion / KO flash ----------
        if (t > T_BOOM && t < T_BOOM + 0.15f) { p.setColor(Color.argb(240, 255, 255, 255)); c.drawRect(0, 0, w, h, p); buzz(260, 255); }
        if (t > T_HIT - 0.05f) {
            float a = seg(t, T_HIT - 0.05f, T_HIT + 0.1f) * (1 - seg(t, T_END - 0.5f, T_END));
            if (t < T_HIT + 0.2f) { p.setShader(null); p.setColor(Color.argb((int) (240 * a), 255, 255, 255)); c.drawRect(0, 0, w, h, p); buzz(300, 255); }
            big(c, "K.O.!", w / 2, h * 0.44f, Math.min(w, h) * 0.24f, Color.rgb(255, 60, 50), a, -4);
            big(c, foxWins ? "FUCHS GEWINNT" : "ROBO-POLIZEI GEWINNT", w / 2, h * 0.44f + Math.min(w, h) * 0.17f,
                Math.min(w, h) * 0.07f, Color.WHITE, a, 0);
        }
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setTextAlign(Paint.Align.RIGHT); p.setTypeface(Typeface.MONOSPACE);
        p.setTextSize(dp(11)); p.setColor(Color.argb(150, 255, 255, 255));
        c.drawText("TIPPEN = ÜBERSPRINGEN", w - dp(14), h - dp(14), p);
        postInvalidateOnAnimation();
    }

    private boolean attacker(int b) { return hr(b * 7 + 3) < 0.68f ? foxWins : !foxWins; }

    private float[] beatPos(int b, float w, float h, float sz) {
        float cx = w * (0.25f + 0.5f * hr(b * 3)), cyy = h * (0.32f + 0.36f * hr(b * 3 + 1));
        float dir = hr(b * 3 + 2) < 0.5f ? 1 : -1, d = sz * 0.55f;
        return new float[]{cx - d * dir, cyy + d * 0.2f * dir, cx + d * dir, cyy - d * 0.2f * dir};
    }

    // ================= drawing helpers =================

    private void hpBars(Canvas c, float w, float bar, float t) {
        float bh = dp(10), y = bar - bh - dp(8), m = dp(16), bw = w * 0.38f;
        bar(c, m, y, bw, bh, hp(true, t) / 100f, hp(true, t - 0.5f) / 100f, FOX, false);
        bar(c, w - m - bw, y, bw, bh, hp(false, t) / 100f, hp(false, t - 0.5f) / 100f, ROB, true);
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setTypeface(Typeface.create("sans-serif-black", Typeface.ITALIC));
        p.setTextSize(dp(12)); p.setColor(Color.WHITE);
        p.setTextAlign(Paint.Align.LEFT); c.drawText("FUCHS", m, y - dp(5), p);
        p.setTextAlign(Paint.Align.RIGHT); c.drawText("ROBO-POLIZEI", w - m, y - dp(5), p);
    }

    private void bar(Canvas c, float x, float y, float bw, float bh, float v, float lag, int col, boolean fromRight) {
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setColor(Color.rgb(40, 40, 46)); c.drawRect(x, y, x + bw, y + bh, p);
        float lw = bw * Math.max(v, lag), vw = bw * v;
        p.setColor(Color.rgb(230, 50, 40));
        if (fromRight) c.drawRect(x + bw - lw, y, x + bw, y + bh, p); else c.drawRect(x, y, x + lw, y + bh, p);
        p.setColor(v < 0.3f ? Color.rgb(255, 200, 40) : col);
        if (fromRight) c.drawRect(x + bw - vw, y, x + bw, y + bh, p); else c.drawRect(x, y, x + vw, y + bh, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1.5f)); p.setColor(Color.WHITE);
        c.drawRect(x, y, x + bw, y + bh, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void vs(Canvas c, float w, float h, float a) {
        Path l = new Path(); l.moveTo(0, h * 0.3f); l.lineTo(w * 0.56f, h * 0.3f); l.lineTo(w * 0.44f, h * 0.7f); l.lineTo(0, h * 0.7f); l.close();
        Path r = new Path(); r.moveTo(w * 0.56f, h * 0.3f); r.lineTo(w, h * 0.3f); r.lineTo(w, h * 0.7f); r.lineTo(w * 0.44f, h * 0.7f); r.close();
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb((int) (220 * a), 255, 110, 30)); c.drawPath(l, p);
        p.setColor(Color.argb((int) (220 * a), 40, 110, 255)); c.drawPath(r, p);
        float s = Math.min(w, h);
        big(c, "FUCHS", w * 0.22f, h * 0.53f, s * 0.08f, Color.WHITE, a, -3);
        big(c, "ROBO-POLIZEI", w * 0.76f, h * 0.53f, s * 0.06f, Color.WHITE, a, 3);
        float pulse = 1 + 0.08f * (float) Math.sin(SystemClock.uptimeMillis() / 60.0);
        big(c, "VS", w / 2, h * 0.55f, s * 0.16f * pulse, Color.rgb(255, 230, 60), a, -8);
    }

    private void big(Canvas c, String s, float x, float y, float size, int color, float a, float skew) {
        if (a <= 0) return;
        c.save(); c.rotate(skew, x, y);
        p.setShader(null); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(size);
        p.setTypeface(Typeface.create("sans-serif-black", Typeface.ITALIC));
        float tw = p.measureText(s), max = getWidth() * 0.94f;
        if (tw > max) { size *= max / tw; p.setTextSize(size); }
        p.setStyle(Paint.Style.STROKE); p.setStrokeJoin(Paint.Join.ROUND); p.setStrokeWidth(size * 0.12f); p.setColor(Color.argb((int) (255 * a), 10, 10, 16));
        c.drawText(s, x, y, p);
        p.setStyle(Paint.Style.FILL); p.setColor(alpha(color, a));
        c.drawText(s, x, y, p);
        c.restore();
    }

    private void shout(Canvas c, String s, float x, float y, int color, float k, float skew) {
        if (k <= 0) return;
        float sc = 0.6f + 0.4f * ease(k) + (k < 1 ? 0.25f * (1 - k) : 0);
        big(c, s, x, y, dp(30) * sc, color, Math.min(1, k * 2), skew);
    }

    private void bubble(Canvas c, String s, float x, float y, float k, boolean leftTail, float w) {
        if (k <= 0) return;
        float sc = 0.7f + 0.3f * ease(k);
        p.setShader(null); p.setTypeface(Typeface.DEFAULT_BOLD); p.setTextSize(dp(15) * sc); p.setTextAlign(Paint.Align.CENTER);
        float tw = Math.min(p.measureText(s), w * 0.42f), pad = dp(10), th = dp(15) * sc;
        if (p.measureText(s) > tw) p.setTextSize(p.getTextSize() * tw / p.measureText(s));
        float bx = Math.max(tw / 2 + pad + dp(6), Math.min(w - tw / 2 - pad - dp(6), x));
        float by = Math.max(getHeight() * 0.14f + th, y);
        RectF r = new RectF(bx - tw / 2 - pad, by - th - pad, bx + tw / 2 + pad, by + pad * 0.6f);
        Path tail = new Path();
        float tx = Math.max(r.left + dp(14), Math.min(r.right - dp(14), x));
        tail.moveTo(tx - dp(8), r.bottom - 1); tail.lineTo(tx + (leftTail ? -dp(6) : dp(6)), r.bottom + dp(14)); tail.lineTo(tx + dp(8), r.bottom - 1); tail.close();
        p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE);
        c.drawRoundRect(r, dp(12), dp(12), p); c.drawPath(tail, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2.5f)); p.setColor(Color.BLACK);
        c.drawRoundRect(r, dp(12), dp(12), p);
        p.setStyle(Paint.Style.FILL); p.setColor(Color.rgb(15, 15, 20));
        c.drawText(s, bx, by - dp(2), p);
    }

    private void aura(Canvas c, float x, float y, float sz, int col, float k, float t) {
        if (k <= 0) return;
        for (int i = 0; i < 14; i++) {
            double a = i / 14.0 * Math.PI * 2 + t * 3;
            float r0 = sz * 0.45f, r1 = sz * (0.75f + 0.25f * (float) Math.sin(t * 9 + i * 1.7)) * k;
            p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(sz * 0.06f);
            p.setColor((col & 0x00FFFFFF) | (0xB0 << 24));
            c.drawLine(x + (float) Math.cos(a) * r0, y + (float) Math.sin(a) * r0, x + (float) Math.cos(a) * r1, y + (float) Math.sin(a) * r1 - sz * 0.3f * k, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(x, y, sz * 0.9f, (col & 0x00FFFFFF) | (0x70 << 24), col & 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, sz * 0.9f * k, p);
        p.setShader(null);
    }

    private void pillar(Canvas c, float x, float y, float sz, int col, float k, float t) {
        if (k <= 0) return;
        float hw = sz * 0.65f * k * (0.9f + 0.1f * (float) Math.sin(t * 25));
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(x - hw, 0, x + hw, 0, new int[]{col & 0x00FFFFFF, alpha(col, 0.75f), Color.argb((int) (230 * k), 255, 255, 255), alpha(col, 0.75f), col & 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
        c.drawRect(x - hw, -60, x + hw, y + sz * 0.5f, p);
        p.setShader(null);
        for (int i = 0; i < 10; i++) {                     // rocks floating up
            float f = (t * 0.8f + hr(i + (col & 0xFF) * 31)) % 1f;
            float rx = x + (hr(i * 2 + 77 + (col & 0xFF)) - 0.5f) * sz * 2.4f;
            p.setColor(Color.argb((int) (220 * k * (1 - f)), 140, 130, 120));
            c.drawRect(rx, y + sz * 0.5f - f * sz * 2.5f, rx + dp(6), y + sz * 0.5f - f * sz * 2.5f + dp(6), p);
        }
    }

    private void beam(Canvas c, float x0, float x1, float y, float th, int col, float t) {
        if (th <= 0 || x1 <= x0) return;
        float wob = th * (0.85f + 0.15f * (float) Math.sin(t * 40));
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, y - wob, 0, y + wob, new int[]{col & 0x00FFFFFF | 0x60000000, Color.WHITE, col & 0x00FFFFFF | 0x60000000}, null, Shader.TileMode.CLAMP));
        c.drawRoundRect(new RectF(x0, y - wob, x1, y + wob), wob, wob, p);
        p.setShader(null);
    }

    private void orb(Canvas c, float x, float y, float r, int col, float t) {
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(x, y, r * 1.6f, new int[]{Color.WHITE, alpha(col, 0.9f), col & 0x00FFFFFF}, new float[]{0.25f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r * 1.6f, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setColor(Color.argb(200, 255, 255, 255));
        for (int i = 0; i < 6; i++) {                      // crackling arcs on the surface
            float a0 = (t * 200 + i * 60 + rnd.nextFloat() * 30) % 360;
            c.drawArc(new RectF(x - r, y - r, x + r, y + r), a0, 25 + rnd.nextFloat() * 30, false, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    private void explosion(Canvas c, float x, float y, float w, float dt) {
        if (dt < 0) return;
        float k = ease(Math.min(1, dt / 0.6f));
        float fade = 1 - Math.max(0, Math.min(1, (dt - 0.3f) / 1.0f));
        p.setStyle(Paint.Style.FILL);
        if (fade > 0) {
            p.setShader(new RadialGradient(x, y, w * 0.55f * k + 1, new int[]{alpha(Color.WHITE, fade), alpha(Color.rgb(255, 200, 80), fade), alpha(Color.rgb(255, 80, 30), fade * 0.6f), 0}, new float[]{0, 0.35f, 0.7f, 1}, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, w * 0.55f * k + 1, p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(8) * fade); p.setColor(alpha(Color.WHITE, fade));
            c.drawCircle(x, y, w * 0.7f * k, p);
            p.setStyle(Paint.Style.FILL);
        }
        float smoke = 1 - Math.max(0, Math.min(1, (dt - 0.5f) / 1.0f));
        for (int i = 0; i < 14; i++) {
            double a = hr(i + 500) * Math.PI * 2;
            float d = w * (0.1f + 0.35f * hr(i + 520)) * k;
            float r = w * (0.06f + 0.05f * hr(i + 540)) * (0.5f + k);
            p.setColor(Color.argb((int) (170 * smoke), 90, 90, 98));
            c.drawCircle(x + (float) Math.cos(a) * d, y + (float) Math.sin(a) * d * 0.5f - dt * dp(30), r, p);
        }
    }

    private void lightning(Canvas c, float x, float h) {
        Path l = new Path(); l.moveTo(x, 0);
        float y = 0;
        while (y < h * 0.6f) { y += h * (0.05f + rnd.nextFloat() * 0.07f); x += (rnd.nextFloat() - 0.5f) * dp(60); l.lineTo(x, y); }
        p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(dp(7)); p.setColor(Color.argb(90, 190, 140, 255)); c.drawPath(l, p);
        p.setStrokeWidth(dp(2.5f)); p.setColor(Color.WHITE); c.drawPath(l, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void impact(Canvas c, float x, float y, float r, float t) {
        Path s = new Path();
        int n = 16;
        for (int i = 0; i <= n * 2; i++) {
            double a = i / (double) (n * 2) * Math.PI * 2 + t;
            float rr = (i % 2 == 0) ? r : r * (0.45f + 0.15f * rnd.nextFloat());
            float px = x + (float) Math.cos(a) * rr, py = y + (float) Math.sin(a) * rr;
            if (i == 0) s.moveTo(px, py); else s.lineTo(px, py);
        }
        s.close();
        p.setShader(null);
        p.setStyle(Paint.Style.FILL); p.setColor(Color.rgb(255, 235, 90)); c.drawPath(s, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(3)); p.setColor(Color.BLACK); c.drawPath(s, p);
        p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE); c.drawCircle(x, y, r * 0.3f, p);
    }

    private void speedLines(Canvas c, float w, float h, float cy, float k) {
        if (k < 0.2f) return;
        p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 26; i++) {
            float y = cy + (rnd.nextFloat() - 0.5f) * h * 0.7f;
            float x = rnd.nextFloat() * w, len = w * (0.08f + rnd.nextFloat() * 0.18f);
            p.setStrokeWidth(dp(1 + rnd.nextInt(3)));
            p.setColor(Color.argb((int) (160 * k), 255, 255, 255));
            c.drawLine(x, y, x + len, y, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    /** Manga "concentration lines": rays from the screen edge towards a point, clear in the middle. */
    private void focusLines(Canvas c, float w, float h, float x, float y, float clear, float k) {
        if (k <= 0) return;
        float far = (float) Math.hypot(w, h);
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb((int) (190 * k), 255, 255, 255));
        for (int i = 0; i < 48; i++) {
            double a = i / 48.0 * Math.PI * 2 + rnd.nextFloat() * 0.1;
            float r0 = clear + rnd.nextFloat() * clear;
            double sp = 0.012 + rnd.nextFloat() * 0.012;
            Path ray = new Path();
            ray.moveTo(x + (float) Math.cos(a) * r0, y + (float) Math.sin(a) * r0);
            ray.lineTo(x + (float) Math.cos(a - sp) * far, y + (float) Math.sin(a - sp) * far);
            ray.lineTo(x + (float) Math.cos(a + sp) * far, y + (float) Math.sin(a + sp) * far);
            ray.close();
            c.drawPath(ray, p);
        }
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
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE);
        c.drawPath(s, p);
    }

    private void ghost(Canvas c, float x, float y, float sz, boolean isFox, boolean powered, float t, float rot) {
        int save = c.saveLayerAlpha(x - sz * 1.5f, y - sz * 1.8f, x + sz * 1.5f, y + sz * 1.2f, 80);
        if (isFox) drawFox(c, x, y, sz, rot, powered, t); else drawRobot(c, x, y, sz, rot, t, powered);
        c.restoreToCount(save);
    }

    private void drawFox(Canvas c, float x, float y, float sz, float rot, boolean powered, float t) {
        if (sz < 2) return;
        c.save(); c.rotate(rot, x, y);
        if (powered) {                                     // nine golden tails fanning out behind
            p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < 9; i++) {
                double a = Math.toRadians(150 + i * 15 + 6 * Math.sin(t * 4 + i));
                float ex = x + (float) Math.cos(a) * sz * 0.95f, ey = y + (float) Math.sin(a) * sz * 0.95f;
                Path tail = new Path();
                tail.moveTo(x, y + sz * 0.15f);
                tail.quadTo(x + (float) Math.cos(a + 0.5) * sz * 0.6f, y + (float) Math.sin(a + 0.5) * sz * 0.6f, ex, ey);
                p.setStrokeWidth(sz * 0.13f); p.setColor(Color.rgb(255, 190, 40)); c.drawPath(tail, p);
                p.setStrokeWidth(sz * 0.05f); p.setColor(Color.rgb(255, 250, 220)); c.drawPath(tail, p);
            }
            p.setStyle(Paint.Style.FILL);
        }
        if (fox != null) {
            int s = (int) sz;
            fox.setBounds((int) (x - s / 2f), (int) (y - s / 2f), (int) (x + s / 2f), (int) (y + s / 2f));
            fox.draw(c);
        } else {
            p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(FOX); c.drawCircle(x, y, sz * 0.4f, p);
        }
        p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeWidth(sz * 0.05f);
        p.setColor(powered ? GOLD : Color.rgb(220, 30, 40));
        c.drawLine(x - sz * 0.22f, y - sz * 0.22f, x + sz * 0.2f, y - sz * 0.26f, p);
        float flap = (float) Math.sin(t * 14) * sz * 0.05f;
        c.drawLine(x - sz * 0.22f, y - sz * 0.22f, x - sz * 0.42f, y - sz * 0.12f + flap, p);
        c.drawLine(x - sz * 0.22f, y - sz * 0.22f, x - sz * 0.40f, y - sz * 0.04f - flap, p);
        p.setStyle(Paint.Style.FILL);
        c.restore();
    }

    private void drawRobot(Canvas c, float x, float y, float sz, float rot, float t, boolean powered) {
        if (sz < 2) return;
        c.save(); c.rotate(rot, x, y);
        float s = sz * 0.5f;
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        if (powered) {
            // jet flames
            float fl = s * (0.5f + 0.3f * rnd.nextFloat());
            Path f = new Path(); f.moveTo(x - s * 0.4f, y + s * 0.9f); f.lineTo(x, y + s * 0.9f + fl * 1.6f); f.lineTo(x + s * 0.4f, y + s * 0.9f); f.close();
            p.setColor(Color.rgb(255, 140, 40)); c.drawPath(f, p);
            p.setColor(Color.rgb(255, 240, 160)); c.drawCircle(x, y + s * 1.0f, s * 0.2f, p);
            // wings
            Path wl = new Path(); wl.moveTo(x - s * 0.6f, y - s * 0.4f); wl.lineTo(x - s * 1.5f, y - s * 0.9f); wl.lineTo(x - s * 1.2f, y + s * 0.2f); wl.close();
            Path wr = new Path(); wr.moveTo(x + s * 0.6f, y - s * 0.4f); wr.lineTo(x + s * 1.5f, y - s * 0.9f); wr.lineTo(x + s * 1.2f, y + s * 0.2f); wr.close();
            p.setColor(Color.rgb(150, 30, 40)); c.drawPath(wl, p); c.drawPath(wr, p);
            // shoulder cannons
            p.setColor(Color.rgb(90, 96, 110));
            c.drawRoundRect(new RectF(x - s * 1.05f, y - s * 0.75f, x - s * 0.6f, y - s * 0.35f), s * 0.08f, s * 0.08f, p);
            c.drawRoundRect(new RectF(x + s * 0.6f, y - s * 0.75f, x + s * 1.05f, y - s * 0.35f), s * 0.08f, s * 0.08f, p);
            p.setColor(RED);
            c.drawCircle(x - s * 1.05f, y - s * 0.55f, s * 0.12f, p);
            c.drawCircle(x + s * 1.05f, y - s * 0.55f, s * 0.12f, p);
        }
        p.setColor(Color.rgb(48, 58, 78)); c.drawRoundRect(new RectF(x - s * 0.7f, y - s * 0.6f, x + s * 0.7f, y + s * 0.9f), s * 0.2f, s * 0.2f, p);
        p.setColor(Color.rgb(70, 84, 110)); c.drawRoundRect(new RectF(x - s * 0.55f, y - s * 1.2f, x + s * 0.55f, y - s * 0.5f), s * 0.18f, s * 0.18f, p);
        p.setColor(powered ? RED : Color.rgb(90, 220, 255)); c.drawRoundRect(new RectF(x - s * 0.42f, y - s * 1.0f, x + s * 0.42f, y - s * 0.72f), s * 0.12f, s * 0.12f, p);
        boolean blink = ((int) (t * (powered ? 12 : 6))) % 2 == 0;
        p.setColor(blink ? Color.rgb(40, 120, 255) : Color.rgb(255, 50, 60));
        c.drawCircle(x, y - s * 1.38f, s * 0.16f, p);
        p.setColor(Color.WHITE); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(s * 0.32f); p.setTypeface(Typeface.DEFAULT_BOLD);
        c.drawText("POLIZEI", x, y + s * 0.25f, p);
        c.restore();
    }
}
