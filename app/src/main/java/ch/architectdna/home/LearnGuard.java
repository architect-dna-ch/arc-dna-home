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
            // four soft black discs growing from the corners
            float r = Math.max(1, f * half * 1.08f);
            float[][] corners = {{0, 0}, {w, 0}, {0, h}, {w, h}};
            for (float[] k : corners) {
                p.setShader(new RadialGradient(k[0], k[1], r, new int[]{0xFF000000, 0xF0000000, 0x00000000}, new float[]{0, 0.78f, 1}, Shader.TileMode.CLAMP));
                c.drawCircle(k[0], k[1], r, p);
            }
            p.setShader(null);
            if (f >= 0.999f) {
                if (buddyAt == 0) buddyAt = SystemClock.uptimeMillis();
                buddy(c, w, h, SystemClock.uptimeMillis() - buddyAt);
            }
        }

        private void buddy(Canvas c, float w, float h, long t) {
            c.drawColor(0xF0000000);
            float cx = w / 2, cy = h / 2;
            // Buddy walks in from the right (0–900 ms), swings (900–1300), hit → crack, then shouts
            float in = Math.min(1, t / 900f);
            float bx = w + 120 * d - (w + 120 * d - (cx + 150 * d)) * (1 - (1 - in) * (1 - in)), by = cy + 70 * d;
            float swing = t < 900 ? -60 : t < 1300 ? -60 + 150 * (t - 900) / 400f : 90;
            ink.setColor(0xFFF2EDE4);
            ink.setStrokeWidth(5 * d);
            c.drawCircle(bx, by - 120 * d, 26 * d, ink);                         // head
            ink.setStrokeWidth(4 * d);
            c.drawLine(bx - 9 * d, by - 126 * d, bx - 3 * d, by - 122 * d, ink);  // angry brows
            c.drawLine(bx + 9 * d, by - 126 * d, bx + 3 * d, by - 122 * d, ink);
            c.drawLine(bx - 8 * d, by - 106 * d, bx + 8 * d, by - 108 * d, ink);  // mouth
            ink.setStrokeWidth(5 * d);
            c.drawLine(bx, by - 94 * d, bx, by - 20 * d, ink);                    // body
            c.drawLine(bx, by - 20 * d, bx - 22 * d, by + 40 * d, ink);           // legs
            c.drawLine(bx, by - 20 * d, bx + 22 * d, by + 40 * d, ink);
            c.drawLine(bx, by - 74 * d, bx + 26 * d, by - 46 * d, ink);           // back arm
            // the stick arm
            double a = Math.toRadians(180 + swing);
            float hx = bx - 20 * d, hy = by - 70 * d;
            float sx = hx + (float) Math.cos(a) * 34 * d, sy = hy + (float) Math.sin(a) * 34 * d;
            c.drawLine(bx, by - 74 * d, hx, hy, ink);
            ink.setColor(0xFFC98A4B);
            ink.setStrokeWidth(8 * d);
            float ex = sx + (float) Math.cos(a) * 120 * d, ey = sy + (float) Math.sin(a) * 120 * d;
            c.drawLine(sx, sy, ex, ey, ink);
            if (t >= 1250 && cracks.isEmpty()) crack(ex, ey);
            ink.setColor(0xFFFFFFFF);
            ink.setStrokeWidth(2 * d);
            float grow = Math.min(1, Math.max(0, (t - 1250) / 350f));
            for (Path pth : cracks) {
                android.graphics.PathMeasure pm = new android.graphics.PathMeasure(pth, false);
                Path part = new Path();
                pm.getSegment(0, pm.getLength() * grow, part, true);
                c.drawPath(part, ink);
            }
            if (t > 1500) {
                float pop = Math.min(1, (t - 1500) / 250f);
                txt.setColor(0xFFFFFFFF);
                txt.setTextSize(44 * d * (0.7f + 0.3f * pop));
                c.drawText(L.t("MANN,"), cx - 40 * d, cy - 190 * d, txt);
                c.drawText(L.t("ZURÜCK ZUM LERNEN!"), cx - 40 * d, cy - 130 * d, txt);
                txt.setTextSize(16 * d);
                txt.setColor(0xFFB9B4AA);
                c.drawText(L.t("Du entwickelst schon wieder statt zu lernen? 😉"), cx - 40 * d, cy - 96 * d, txt);
                // buttons
                float bw = 250 * d, bh = 54 * d, top = h - 170 * d;
                back.set(cx - bw / 2, top, cx + bw / 2, top + bh);
                p.setColor(0xFFC9402F);
                c.drawRoundRect(back, bh / 2, bh / 2, p);
                txt.setColor(0xFFFFFFFF);
                txt.setTextSize(18 * d);
                c.drawText(L.t("📚 ZURÜCK ZUM LERNEN"), cx, top + bh * 0.63f, txt);
                if (!snoozed) {
                    later.set(cx - 90 * d, top + bh + 14 * d, cx + 90 * d, top + bh * 2);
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
            if (t < 2000) postInvalidateOnAnimation();
        }

        private void crack(float x, float y) {
            int n = 7 + rnd.nextInt(3);
            for (int i = 0; i < n; i++) {
                Path pth = new Path();
                pth.moveTo(x, y);
                double a = i * Math.PI * 2 / n + rnd.nextFloat() * 0.5;
                float px = x, py = y, len = (140 + rnd.nextInt(220)) * d;
                for (int s = 1; s <= 6; s++) {
                    a += (rnd.nextFloat() - 0.5) * 0.6;
                    px += (float) Math.cos(a) * len / 6;
                    py += (float) Math.sin(a) * len / 6;
                    pth.lineTo(px, py);
                }
                cracks.add(pth);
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
