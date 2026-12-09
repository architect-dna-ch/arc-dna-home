package ch.architectdna.home;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Random;

/**
 * 🛡 Lern-Grenze: in the learning hours (default 08:00–12:00), after 10 minutes in apps that aren't
 * learning – the Claude app and tinkering with ARC's own settings included – the screen darkens from
 * all four corners, a step every minute. When the dark meets in the middle, Buddy comes with his stick,
 * cracks the glass and shouts "Mann, zurück zum Lernen!". Learning screens (Board, Plan, Wörter, Ketchup,
 * Teams, Office …) reset the clock after a minute. Runs inside the accessibility service; nothing is logged.
 */
final class LearnGuard {
    private LearnGuard() {}

    private static final long DARK_MS = 5 * 60_000L;          // from first shade to the meeting in the middle
    private static final String[] LEARN_PKGS = {"com.microsoft.teams", "com.microsoft.office.word", "com.microsoft.office.onenote",
        "com.microsoft.office.officehubrow", "com.microsoft.office.excel", "com.microsoft.office.powerpoint", "no.mobitroll.kahoot.android",
        "com.duolingo", "com.google.android.apps.docs", "com.google.android.apps.docs.editors.docs", "com.adobe.reader", "org.moodle.moodlemobile",
        "com.quizlet.quizletandroid", "com.ankidroid", "org.wikipedia", "com.deepl.mobiletranslator", "com.google.android.calculator"};
    private static final String[] LEARN_ARC = {"BoardActivity", "SchoolActivity", "KetchupActivity", "WordsActivity", "MathActivity",
        "BuecherActivity", "FokusActivity", "ShukrActivity", "CalmActivity"};
    private static final String[] NEUTRAL = {"com.android.systemui", "com.android.settings", "com.google.android.dialer", "com.android.dialer",
        "com.google.android.apps.messaging", "com.android.camera", "com.android.deskclock", "com.google.android.deskclock"};

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static AccessibilityService svc;
    private static long distractSince, learnSince, snoozeUntil;
    private static int kind;                                   // 0 neutral, 1 learning, 2 distracting
    private static Shade shade;
    private static boolean snoozed;                            // one "5 more minutes" until you learn again

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("guard", Context.MODE_PRIVATE); }
    static boolean on(Context c) { return prefs(c).getBoolean("on", true); }
    static int limitMin(Context c) { return prefs(c).getInt("limit", 10); }
    static int fromMin(Context c) { return prefs(c).getInt("from", 8 * 60); }
    static int toMin(Context c) { return prefs(c).getInt("to", 12 * 60); }

    private static boolean inHours(Context c) {
        Calendar k = Calendar.getInstance();
        int m = k.get(Calendar.HOUR_OF_DAY) * 60 + k.get(Calendar.MINUTE), a = fromMin(c), b = toMin(c);
        return a <= b ? m >= a && m < b : m >= a || m < b;
    }

    /** A real app or ARC screen came to the front. */
    static void front(AccessibilityService s, String pkg, String cls) {
        svc = s;
        int k = classify(s, pkg, cls);
        long now = SystemClock.elapsedRealtime();
        if (k == 2 && kind != 2) { if (distractSince == 0) distractSince = now; learnSince = 0; }
        if (k == 1 && kind != 1) learnSince = now;
        if (k != 2) hide();                                    // left the distraction: the shade goes at once
        kind = k;
        main.removeCallbacks(tick);
        main.postDelayed(tick, 1000);
    }

    private static int classify(Context c, String pkg, String cls) {
        if (pkg.equals(c.getPackageName())) {
            if (cls == null) return 0;
            for (String a : LEARN_ARC) if (cls.endsWith(a)) return 1;
            if (cls.endsWith("MainActivity")) return 0;        // the home screen itself: neither
            return 2;                                          // ARC tinkering counts as not learning
        }
        for (String p : LEARN_PKGS) if (pkg.equals(p)) return 1;
        for (String p : NEUTRAL) if (pkg.equals(p)) return 0;
        return 2;
    }

    /* ☕ Pausen-Wecker: 45 min on the screen (learning or not) → "steh auf". 5 min off the screen = a real break. */
    private static final long BLOCK_MS = 45 * 60_000L, REST_MS = 5 * 60_000L, NAG_MS = 10 * 60_000L;
    private static long blockStart, lastActive, lastNag;

    static boolean breaksOn(Context c) { return prefs(c).getBoolean("breaks", true); }

    private static void breakTick(long now) {
        android.os.PowerManager pm = svc.getSystemService(android.os.PowerManager.class);
        boolean active = pm != null && pm.isInteractive() && kind != 0;
        if (!active) return;
        if (blockStart == 0 || now - lastActive > REST_MS) { blockStart = now; lastNag = 0; }   // rested: a fresh block
        lastActive = now;
        if (!breaksOn(svc) || now - blockStart < BLOCK_MS || (lastNag != 0 && now - lastNag < NAG_MS)) return;
        boolean again = lastNag != 0;
        lastNag = now;
        int mins = (int) ((now - blockStart) / 60_000);
        android.app.NotificationManager nm = svc.getSystemService(android.app.NotificationManager.class);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new android.app.NotificationChannel("arc_pause", "Pausen-Wecker", android.app.NotificationManager.IMPORTANCE_HIGH));
        android.app.Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new android.app.Notification.Builder(svc, "arc_pause") : new android.app.Notification.Builder(svc);
        b.setSmallIcon(R.drawable.ic_line_shukr)
            .setContentTitle(again ? L.t("☕ Immer noch dran – jetzt wirklich Pause") : L.t("☕ ") + mins + L.t(" Min um – Pause!"))
            .setContentText(L.t("Aufstehen, Wasser trinken, raus oder ans Fenster. 10 Min weg vom Bildschirm."))
            .setAutoCancel(true);
        try { nm.notify(7411, b.build()); } catch (Exception ignored) { }
    }

    private static final Runnable tick = new Runnable() {
        @Override public void run() {
            if (svc == null) return;
            long now = SystemClock.elapsedRealtime();
            breakTick(now);
            if (kind == 1 && learnSince > 0 && now - learnSince > 60_000) { distractSince = 0; snoozed = false; }   // a real minute of learning resets
            if (!on(svc) || !inHours(svc) || kind != 2 || distractSince == 0 || now < snoozeUntil) {
                hide();
                if (on(svc) || breaksOn(svc)) main.postDelayed(this, 15_000);
                return;
            }
            long over = now - distractSince - limitMin(svc) * 60_000L;
            if (over >= 0) {
                show();
                // a step every minute: 0.2, 0.4 … 1.0
                float step = Math.min(1f, (over / 60_000 + 1) / (float) (DARK_MS / 60_000));
                shade.target(step);
            }
            main.postDelayed(this, 5_000);
        }
    };

    private static WindowManager.LayoutParams lp(boolean touch) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | (touch ? 0 : WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
            PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        if (!touch) lp.alpha = 0.8f;                           // ≤ 0.8: touches pass through to the app below
        if (Build.VERSION.SDK_INT >= 30) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            lp.setFitInsetsTypes(0);
        }
        return lp;
    }

    private static void show() {
        if (shade != null || svc == null) return;
        shade = new Shade(svc);
        try { svc.getSystemService(WindowManager.class).addView(shade, lp(false)); }
        catch (Exception e) { shade = null; DiagLog.log("guard overlay: " + e.getClass().getSimpleName()); }
    }

    static void hide() {
        if (shade == null || svc == null) return;
        try { svc.getSystemService(WindowManager.class).removeView(shade); } catch (Exception ignored) { }
        shade = null;
    }

    private static void backToLearning() {
        hide();
        distractSince = 0;
        snoozed = false;
        Intent i = new Intent(svc, BoardActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { svc.startActivity(i); } catch (Exception e) { svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME); }
    }

    private static void snooze() {
        hide();
        snoozeUntil = SystemClock.elapsedRealtime() + 5 * 60_000L;
        distractSince = SystemClock.elapsedRealtime() - limitMin(svc) * 60_000L;   // after 5 min it starts again, darker fast
    }

    /** The darkness from the corners, then Buddy, the stick and the crack. */
    private static final class Shade extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), ink = new Paint(Paint.ANTI_ALIAS_FLAG), txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float f, target;
        private long buddyAt;
        private final List<Path> cracks = new ArrayList<>();
        private final Random rnd = new Random();
        private final float d;
        private final android.graphics.RectF back = new android.graphics.RectF(), later = new android.graphics.RectF(),
            lock = new android.graphics.RectF(), shot = new android.graphics.RectF();
        private boolean touchable;

        Shade(Context c) {
            super(c);
            d = c.getResources().getDisplayMetrics().density;
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeCap(Paint.Cap.ROUND);
            ink.setStrokeJoin(Paint.Join.ROUND);
            txt.setTextAlign(Paint.Align.CENTER);
            txt.setFakeBoldText(true);
        }

        void target(float t) {
            if (t > target) { target = t; invalidate(); }
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), half = (float) Math.hypot(w, h) / 2;
            if (f < target) { f = Math.min(target, f + 0.006f); postInvalidateOnAnimation(); }
            // the dark creeps in from all four corners: a vignette whose clear middle shrinks to nothing
            float clear = Math.max(0.001f, 1 - f);
            p.setShader(new RadialGradient(w / 2, h / 2, half, new int[]{0x00000000, 0x00000000, 0xB0140C08, 0xFF000000},
                new float[]{0, clear * 0.62f, Math.min(0.999f, clear * 0.62f + 0.22f), 1}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            if (f >= 0.999f) {
                if (buddyAt == 0) buddyAt = SystemClock.uptimeMillis();
                buddy(c, w, h, SystemClock.uptimeMillis() - buddyAt);
            }
        }

        private static float ease(float x) { x = Math.max(0, Math.min(1, x)); return 1 - (1 - x) * (1 - x) * (1 - x); }

        private void buddy(Canvas c, float w, float h, long t) {
            c.drawColor(0xF2000000);
            final long HIT = 1300;
            // a short shake right after the hit
            float shake = t > HIT && t < HIT + 280 ? (float) Math.sin(t * 0.25) * 7 * d * (1 - (t - HIT) / 280f) : 0;
            c.save();
            c.translate(shake, -shake * 0.5f);
            float k = Math.min(w, h) / (520 * d);                               // Buddy scales with the screen
            float fx = w * 0.7f, fy = h * 0.74f;                                 // where his feet stand
            float bx = w + 160 * d - (w + 160 * d - fx) * ease(t / 900f);       // walks in from the right
            float step = t < 900 ? (float) Math.sin(t * 0.03) : 0;              // little steps while walking
            float bob = t > HIT + 600 ? (float) Math.sin((t - HIT) * 0.006) * 3 * d : 0;
            float u = 1 * k * d;
            float hipY = fy - 70 * u + bob, neckY = fy - 150 * u + bob, headY = fy - 182 * u + bob;
            // impact point: up and left of him, under the headline
            float ix = w * 0.5f, iy = h * 0.46f;
            if (t >= HIT && cracks.isEmpty()) crack(ix, iy, Math.max(w, h));
            // cracks first, so text and Buddy stay readable on top
            float grow = ease((t - HIT) / 420f);
            if (grow > 0) {
                for (int i = 0; i < cracks.size(); i++) {
                    android.graphics.PathMeasure pm = new android.graphics.PathMeasure(cracks.get(i), false);
                    Path part = new Path();
                    pm.getSegment(0, pm.getLength() * grow, part, true);
                    boolean ring = i >= spokes;
                    ink.setColor(ring ? 0x99FFFFFF : 0xE6FFFFFF);
                    ink.setStrokeWidth((ring ? 1.2f : 2.2f) * d);
                    c.drawPath(part, ink);
                }
                if (t < HIT + 260) {                                             // white flash at the hit
                    p.setColor(Color.argb((int) (200 * (1 - (t - HIT) / 260f)), 255, 255, 255));
                    c.drawCircle(ix, iy, 40 * d * (1 + (t - HIT) / 130f), p);
                }
            }
            // ---- Buddy ----
            ink.setColor(0xFFF2EDE4);
            ink.setStrokeWidth(6 * u);
            c.drawLine(bx, hipY, bx - 26 * u - step * 10 * u, fy, ink);           // legs
            c.drawLine(bx, hipY, bx + 26 * u + step * 10 * u, fy, ink);
            c.drawLine(bx, neckY, bx, hipY, ink);                               // body
            c.drawLine(bx, neckY + 18 * u, bx + 34 * u, neckY + 60 * u, ink);    // free arm on the hip
            c.drawLine(bx + 34 * u, neckY + 60 * u, bx + 8 * u, hipY - 8 * u, ink);
            p.setColor(0xFFF2EDE4);
            c.drawCircle(bx, headY, 30 * u, p);                                 // head
            ink.setColor(0xFF1B1613);
            ink.setStrokeWidth(4 * u);
            c.drawLine(bx - 16 * u, headY - 12 * u, bx - 5 * u, headY - 6 * u, ink);   // angry brows
            c.drawLine(bx + 4 * u, headY - 6 * u, bx + 15 * u, headY - 12 * u, ink);
            p.setColor(0xFF1B1613);
            c.drawCircle(bx - 9 * u, headY + 1 * u, 3.2f * u, p);               // eyes
            c.drawCircle(bx + 9 * u, headY + 1 * u, 3.2f * u, p);
            if (t > HIT) { p.setColor(0xFF1B1613); c.drawOval(bx - 7 * u, headY + 10 * u, bx + 7 * u, headY + 22 * u, p); }   // shouting
            else c.drawLine(bx - 8 * u, headY + 15 * u, bx + 8 * u, headY + 13 * u, ink);
            // the stick arm: raised, then a fast swing to the impact point, a small bounce back
            float shx = bx, shy = neckY + 16 * u;
            double toHit = Math.atan2(iy - shy, ix - shx);
            double up = toHit + Math.toRadians(95);
            double a;
            if (t < 900) a = up;
            else if (t < HIT) a = up + (toHit - up) * ease((t - 900) / 400f);
            else a = toHit + Math.toRadians(8) * Math.sin(Math.min(1, (t - HIT) / 500f) * Math.PI) ;
            float elx = shx + (float) Math.cos(a) * 48 * u, ely = shy + (float) Math.sin(a) * 48 * u;
            ink.setColor(0xFFF2EDE4);
            ink.setStrokeWidth(6 * u);
            c.drawLine(shx, shy, elx, ely, ink);
            float reach = (float) Math.hypot(ix - elx, iy - ely);
            float tipX = elx + (float) Math.cos(a) * reach, tipY = ely + (float) Math.sin(a) * reach;
            ink.setColor(0xFF9C6A3A);
            ink.setStrokeWidth(10 * u);
            c.drawLine(elx, ely, tipX, tipY, ink);                               // the stick
            ink.setColor(0xFFC98A4B);
            ink.setStrokeWidth(4 * u);
            c.drawLine(elx, ely, tipX, tipY, ink);                               // its highlight
            c.restore();
            if (t > HIT + 150) {
                float pop = ease((t - HIT - 150) / 250f);
                float cx = w / 2;
                txt.setShadowLayer(14 * d, 0, 0, 0xFF000000);
                txt.setColor(0xFFFFFFFF);
                txt.setTextSize(30 * d * (0.8f + 0.2f * pop));
                c.drawText(L.t("MANN,"), cx, h * 0.17f, txt);
                txt.setTextSize(50 * d * (0.8f + 0.2f * pop));
                txt.setColor(0xFFFF6B4A);
                c.drawText(L.t("ZURÜCK ZUM LERNEN!"), cx, h * 0.17f + 58 * d, txt);
                txt.setTextSize(16 * d);
                txt.setColor(0xFFCFC9BE);
                c.drawText(L.t("Du entwickelst schon wieder statt zu lernen? 😉"), cx, h * 0.17f + 92 * d, txt);
                txt.clearShadowLayer();
                // buttons
                float bw = 280 * d, bh = 58 * d, top = h - 170 * d;
                back.set(cx - bw / 2, top, cx + bw / 2, top + bh);
                p.setColor(0x55C9402F);
                c.drawRoundRect(back.left - 6 * d, back.top - 6 * d, back.right + 6 * d, back.bottom + 6 * d, bh, bh, p);
                p.setColor(0xFFC9402F);
                c.drawRoundRect(back, bh / 2, bh / 2, p);
                txt.setColor(0xFFFFFFFF);
                txt.setTextSize(19 * d);
                c.drawText(L.t("📚 ZURÜCK ZUM LERNEN"), cx, top + bh * 0.63f, txt);
                if (!snoozed) {
                    later.set(cx - 100 * d, top + bh + 14 * d, cx + 100 * d, top + bh * 2);
                    txt.setColor(0xFF8F8A80);
                    txt.setTextSize(14 * d);
                    c.drawText(L.t("noch 5 Min (einmal)"), cx, later.centerY() + 5 * d, txt);
                }
                // lock and screenshot always stay reachable (the shade catches every touch now)
                txt.setTextSize(15 * d);
                float sy2 = 40 * d, sw = 130 * d, sh = 44 * d;
                lock.set(w - sw * 2 - 30 * d, sy2, w - sw - 22 * d, sy2 + sh);
                shot.set(w - sw - 14 * d, sy2, w - 14 * d, sy2 + sh);
                p.setColor(0xCC2A2622);
                c.drawRoundRect(lock, sh / 2, sh / 2, p);
                c.drawRoundRect(shot, sh / 2, sh / 2, p);
                txt.setColor(0xFFFFFFFF);
                c.drawText(L.t("🔒 SPERREN"), lock.centerX(), lock.centerY() + 5 * d, txt);
                c.drawText(L.t("📸 FOTO"), shot.centerX(), shot.centerY() + 5 * d, txt);
                if (!touchable) {                                // now it needs an answer
                    touchable = true;
                    try { svc.getSystemService(WindowManager.class).updateViewLayout(this, lp(true)); } catch (Exception ignored) { }
                }
            }
            postInvalidateOnAnimation();                         // Buddy keeps breathing while you decide
        }

        private int spokes;

        /** A spider-web crack: jagged spokes from the hit, joined by broken rings. */
        private void crack(float x, float y, float size) {
            spokes = 9 + rnd.nextInt(3);
            float[][] pts = new float[spokes][];
            for (int i = 0; i < spokes; i++) {
                Path pth = new Path();
                pth.moveTo(x, y);
                double a = i * Math.PI * 2 / spokes + rnd.nextFloat() * 0.4;
                float px = x, py = y, len = size * (0.22f + rnd.nextFloat() * 0.3f);
                pts[i] = new float[14];
                for (int s = 1; s <= 7; s++) {
                    a += (rnd.nextFloat() - 0.5) * 0.35;
                    px += (float) Math.cos(a) * len / 7;
                    py += (float) Math.sin(a) * len / 7;
                    pth.lineTo(px, py);
                    pts[i][2 * (s - 1)] = px;
                    pts[i][2 * (s - 1) + 1] = py;
                }
                cracks.add(pth);
            }
            for (int ring : new int[]{0, 2, 4}) {                // rings at three distances, with gaps
                for (int i = 0; i < spokes; i++) {
                    if (rnd.nextInt(4) == 0) continue;
                    int j = (i + 1) % spokes;
                    Path r = new Path();
                    r.moveTo(pts[i][2 * ring], pts[i][2 * ring + 1]);
                    float mx = (pts[i][2 * ring] + pts[j][2 * ring]) / 2 + (rnd.nextFloat() - 0.5f) * 14 * d;
                    float my = (pts[i][2 * ring + 1] + pts[j][2 * ring + 1]) / 2 + (rnd.nextFloat() - 0.5f) * 14 * d;
                    r.lineTo(mx, my);
                    r.lineTo(pts[j][2 * ring], pts[j][2 * ring + 1]);
                    cracks.add(r);
                }
            }
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (!touchable || e.getActionMasked() != MotionEvent.ACTION_UP) return true;
            if (Build.VERSION.SDK_INT >= 28 && lock.contains(e.getX(), e.getY())) { svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN); return true; }
            if (Build.VERSION.SDK_INT >= 28 && shot.contains(e.getX(), e.getY())) { svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT); return true; }
            if (back.contains(e.getX(), e.getY())) backToLearning();
            else if (!snoozed && later.contains(e.getX(), e.getY())) { snoozed = true; snooze(); }
            return true;
        }
    }
}
