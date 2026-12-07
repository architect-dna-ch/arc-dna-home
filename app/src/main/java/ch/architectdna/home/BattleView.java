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
 * ⚔ Anime battle on the whiteboard: the fox against the Robo-Police. Black cinema bars, a VS splash,
 * power-up auras, dashes with speed lines, clashes with impact frames and screen shake, a beam
 * struggle in the middle, and a KO. Different every time (random winner and moves). Tap = skip.
 */
final class BattleView extends View {
    interface Done { void done(); }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random();
    private final Drawable fox;
    private final Done done;
    private final long born = SystemClock.uptimeMillis();
    private final boolean foxWins;
    private final float clashPoint;                // where the beams meet in the struggle, 0..1 drift
    private final String foxMove, robotMove;
    private long lastBuzz;
    private static final float T_BARS = 0.6f, T_VS = 2.4f, T_POWER = 4.2f, T_DASH = 7.2f, T_BEAM = 10.6f, T_KO = 13.2f, T_END = 15.0f;

    BattleView(Context c, Drawable fox, Done done) {
        super(c);
        this.fox = fox;
        this.done = done;
        foxWins = rnd.nextBoolean();
        clashPoint = 0.5f;
        String[] fm = {"FUCHSFEUER-KLAUE!", "SCHWEIF-WIRBELSTURM!", "NEUN-SCHWÄNZE-STOSS!", "TINTEN-TORNADO!"};
        String[] rm = {"RADIERGUMMI-KANONE!", "BLAULICHT-BLITZ!", "PARAGRAPH-STRAHL!", "ROBO-OMEGA-PULS!"};
        foxMove = fm[rnd.nextInt(fm.length)];
        robotMove = rm[rnd.nextInt(rm.length)];
        setClickable(true);
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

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

    @Override protected void onDraw(Canvas c) {
        float t = (SystemClock.uptimeMillis() - born) / 1000f;
        if (t > T_END) { finish(); return; }
        float w = getWidth(), h = getHeight(), cy = h * 0.55f;
        float sz = Math.min(w, h) * 0.22f;

        // screen shake on impacts
        float shake = 0;
        if (t > T_DASH - 0.9f && t < T_DASH) shake = dp(10) * (1 - seg(t, T_DASH - 0.9f, T_DASH));
        if (t > T_BEAM - 0.4f && t < T_BEAM + 0.5f) shake = dp(14);
        c.save();
        if (shake > 0) c.translate((rnd.nextFloat() - 0.5f) * shake, (rnd.nextFloat() - 0.5f) * shake);

        // dim the board a little so the fight pops
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb((int) (150 * seg(t, 0, T_BARS) * (1 - seg(t, T_KO + 1.2f, T_END))), 8, 8, 14));
        c.drawRect(-50, -50, w + 50, h + 50, p);

        // fighter positions
        float foxX, robX;
        float inK = ease(seg(t, T_BARS, T_VS));
        foxX = -sz + (w * 0.22f + sz) * inK;
        robX = w + sz - (w * 0.22f + sz) * inK;
        boolean dash = t > T_POWER && t < T_DASH;
        if (dash) {
            // three exchanges: rush in, clash in the middle, bounce back
            float local = (t - T_POWER) / (T_DASH - T_POWER) * 3f;
            float ph = local - (int) local;
            float rush = ph < 0.45f ? ease(ph / 0.45f) : 1 - ease((ph - 0.45f) / 0.55f);
            foxX = w * 0.22f + (w * 0.5f - sz * 0.55f - w * 0.22f) * rush;
            robX = w * 0.78f - (w * 0.78f - (w * 0.5f + sz * 0.55f)) * rush;
            if (ph > 0.42f && ph < 0.55f) { impact(c, w * 0.5f, cy, sz * (1.6f + rnd.nextFloat()), t); buzz(40, 200); }
            speedLines(c, w, h, cy, rush);
        }

        // KO: loser flies off and spins
        float koK = seg(t, T_KO - 1.0f, T_KO + 0.6f);
        float foxY = cy, robY = cy, foxRot = 0, robRot = 0;
        if (t > T_KO - 1.0f) {
            if (foxWins) { robX += koK * w * 0.6f; robY -= (float) Math.sin(koK * Math.PI) * h * 0.35f; robRot = koK * 720; }
            else { foxX -= koK * w * 0.6f; foxY -= (float) Math.sin(koK * Math.PI) * h * 0.35f; foxRot = -koK * 720; }
        }

        // power-up auras
        if (t > T_VS && t < T_KO) {
            float pk = seg(t, T_VS, T_POWER);
            aura(c, foxX, foxY, sz, Color.rgb(255, 120, 30), pk, t);
            aura(c, robX, robY, sz, Color.rgb(60, 140, 255), pk, t + 0.4f);
        }

        // beam struggle
        if (t > T_DASH && t < T_KO - 0.8f) {
            float bk = seg(t, T_DASH, T_DASH + 0.5f);
            float drift = (float) Math.sin((t - T_DASH) * 2.6f) * 0.08f;
            float push = seg(t, T_BEAM - 0.6f, T_KO - 1.0f) * (foxWins ? 0.35f : -0.35f);
            float meet = foxX + (robX - foxX) * (clashPoint + drift + push);
            beam(c, foxX + sz * 0.4f, meet, foxY, sz * 0.38f * bk, Color.rgb(255, 150, 40), t);
            beam(c, meet, robX - sz * 0.4f, robY, sz * 0.38f * bk, Color.rgb(80, 170, 255), t + 1);
            impact(c, meet, cy, sz * (1.1f + 0.3f * (float) Math.sin(t * 30)), t);
            if (bk >= 1) buzz(25, 120);
            shout(c, foxMove, w * 0.25f, h * 0.2f, Color.rgb(255, 150, 40), seg(t, T_DASH, T_DASH + 0.4f), -6);
            shout(c, robotMove, w * 0.75f, h * 0.2f + dp(46), Color.rgb(80, 170, 255), seg(t, T_DASH + 0.6f, T_DASH + 1.0f), 5);
        }

        // fighters
        drawFox(c, foxX, foxY, sz, foxRot);
        drawRobot(c, robX, robY, sz, robRot, t);

        c.restore();

        // cinema bars
        float bar = h * 0.11f * ease(seg(t, 0, T_BARS)) * (1 - ease(seg(t, T_KO + 1.0f, T_END)));
        p.setShader(null); p.setColor(Color.BLACK);
        c.drawRect(0, 0, w, bar, p);
        c.drawRect(0, h - bar, w, h, p);

        // VS splash
        if (t > T_BARS && t < T_POWER) {
            float a = seg(t, T_BARS, T_BARS + 0.3f) * (1 - seg(t, T_POWER - 0.4f, T_POWER));
            vs(c, w, h, a);
        }
        // KO + winner
        if (t > T_KO - 0.2f) {
            float a = seg(t, T_KO - 0.2f, T_KO + 0.1f) * (1 - seg(t, T_END - 0.5f, T_END));
            if (t < T_KO + 0.15f) { p.setColor(Color.argb((int) (230 * a), 255, 255, 255)); c.drawRect(0, 0, w, h, p); buzz(220, 255); }
            big(c, "K.O.!", w / 2, h * 0.42f, Math.min(w, h) * 0.22f, Color.rgb(255, 60, 50), a, -4);
            big(c, foxWins ? "FUCHS GEWINNT" : "ROBO-POLIZEI GEWINNT", w / 2, h * 0.42f + Math.min(w, h) * 0.17f,
                Math.min(w, h) * 0.07f, Color.WHITE, a, 0);
        }
        // skip hint
        p.setShader(null); p.setTextAlign(Paint.Align.RIGHT); p.setTypeface(Typeface.MONOSPACE);
        p.setTextSize(dp(11)); p.setColor(Color.argb(150, 255, 255, 255));
        c.drawText("TIPPEN = ÜBERSPRINGEN", w - dp(14), h - dp(14), p);
        postInvalidateOnAnimation();
    }

    private void vs(Canvas c, float w, float h, float a) {
        // diagonal split: orange left, blue right, VS in the middle
        Path l = new Path(); l.moveTo(0, h * 0.3f); l.lineTo(w * 0.56f, h * 0.3f); l.lineTo(w * 0.44f, h * 0.7f); l.lineTo(0, h * 0.7f); l.close();
        Path r = new Path(); r.moveTo(w * 0.56f, h * 0.3f); r.lineTo(w, h * 0.3f); r.lineTo(w, h * 0.7f); r.lineTo(w * 0.44f, h * 0.7f); r.close();
        p.setShader(null);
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
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(size * 0.12f); p.setColor(Color.argb((int) (255 * a), 10, 10, 16));
        c.drawText(s, x, y, p);
        p.setStyle(Paint.Style.FILL); p.setColor((color & 0x00FFFFFF) | ((int) (255 * a) << 24));
        c.drawText(s, x, y, p);
        c.restore();
    }

    private void shout(Canvas c, String s, float x, float y, int color, float k, float skew) {
        if (k <= 0) return;
        float sc = 0.6f + 0.4f * ease(k) + (k < 1 ? 0.25f * (1 - k) : 0);
        big(c, s, x, y, dp(30) * sc, color, Math.min(1, k * 2), skew);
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

    private void beam(Canvas c, float x0, float x1, float y, float th, int col, float t) {
        if (th <= 0 || x1 <= x0) return;
        float wob = th * (0.85f + 0.15f * (float) Math.sin(t * 40));
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, y - wob, 0, y + wob, new int[]{col & 0x00FFFFFF | 0x60000000, Color.WHITE, col & 0x00FFFFFF | 0x60000000}, null, Shader.TileMode.CLAMP));
        c.drawRoundRect(new RectF(x0, y - wob, x1, y + wob), wob, wob, p);
        p.setShader(null);
    }

    private void impact(Canvas c, float x, float y, float r, float t) {
        // jagged starburst, black outline, white core: the classic impact frame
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
    }

    private void drawFox(Canvas c, float x, float y, float sz, float rot) {
        c.save(); c.rotate(rot, x, y);
        if (fox != null) {
            int s = (int) sz;
            fox.setBounds((int) (x - s / 2f), (int) (y - s / 2f), (int) (x + s / 2f), (int) (y + s / 2f));
            fox.draw(c);
        } else {
            p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(Color.rgb(240, 120, 40)); c.drawCircle(x, y, sz * 0.4f, p);
        }
        // headband: every anime hero has one
        p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(sz * 0.05f); p.setColor(Color.rgb(220, 30, 40));
        c.drawLine(x - sz * 0.22f, y - sz * 0.22f, x + sz * 0.2f, y - sz * 0.26f, p);
        c.drawLine(x - sz * 0.22f, y - sz * 0.22f, x - sz * 0.42f, y - sz * 0.12f, p);
        c.restore();
    }

    private void drawRobot(Canvas c, float x, float y, float sz, float rot, float t) {
        c.save(); c.rotate(rot, x, y);
        float s = sz * 0.5f;
        p.setShader(null); p.setStyle(Paint.Style.FILL);
        p.setColor(Color.rgb(48, 58, 78)); c.drawRoundRect(new RectF(x - s * 0.7f, y - s * 0.6f, x + s * 0.7f, y + s * 0.9f), s * 0.2f, s * 0.2f, p);
        p.setColor(Color.rgb(70, 84, 110)); c.drawRoundRect(new RectF(x - s * 0.55f, y - s * 1.2f, x + s * 0.55f, y - s * 0.5f), s * 0.18f, s * 0.18f, p);
        p.setColor(Color.rgb(90, 220, 255)); c.drawRoundRect(new RectF(x - s * 0.42f, y - s * 1.0f, x + s * 0.42f, y - s * 0.72f), s * 0.12f, s * 0.12f, p);
        boolean blink = ((int) (t * 6)) % 2 == 0;
        p.setColor(blink ? Color.rgb(40, 120, 255) : Color.rgb(255, 50, 60));
        c.drawCircle(x, y - s * 1.38f, s * 0.16f, p);
        p.setColor(Color.WHITE); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(s * 0.32f); p.setTypeface(Typeface.DEFAULT_BOLD);
        c.drawText("POLIZEI", x, y + s * 0.25f, p);
        c.restore();
    }
}
