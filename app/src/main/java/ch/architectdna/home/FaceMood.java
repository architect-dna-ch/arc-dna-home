package ch.architectdna.home;

import android.Manifest;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;

import androidx.annotation.NonNull;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;

import com.google.android.gms.tasks.Tasks;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Stimmung without having to answer: every 15 minutes while you're actually using the tablet
 * (screen on, unlocked), the selfie camera looks for about three seconds. On-device ML Kit reads
 * only two things – how much you smile and how open your eyes are – and that becomes an estimate in
 * the Stimmung log ("📷 geschätzt: lächelnd"). No picture is kept or sent; the camera is off again
 * right after. A Dynamic-Island-style pill at the top shows when it looks and what it noted.
 * The face can't tell a bad day from a neutral one, so it never logs worse than "müde".
 */
final class FaceMood implements LifecycleOwner {

    interface Host {
        /** The camera is free (head scroll off) and the service may run it in the background. */
        boolean cameraFree();

        boolean startForeground();

        void endForeground();
    }

    static final long EVERY = 15 * 60_000L;
    private static final long LOOK_MS = 3200;

    private final Context ctx;
    private final WindowManager windows;
    private final Handler main;
    private final Host host;
    private final SharedPreferences prefs;
    private final LifecycleRegistry lifecycle = new LifecycleRegistry(this);
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private ProcessCameraProvider provider;
    private FaceDetector detector;
    private volatile boolean looking;
    private float smileSum, eyeSum;
    private int seen, frames;
    private Island island;
    // Silent look 1 min before the island: the honest face, before you know you're being looked at.
    private boolean silentRun;
    private float preSmile = -1, preEyes;
    private long preAt;
    private final Runnable visibleLook = () -> {
        if (canLook()) look(false);
        else logPreOnly();
    };

    FaceMood(Context c, WindowManager w, Handler h, Host host) {
        ctx = c;
        windows = w;
        main = h;
        this.host = host;
        prefs = c.getSharedPreferences("mood", Context.MODE_PRIVATE);
        lifecycle.setCurrentState(Lifecycle.State.CREATED);
    }

    static boolean enabled(Context c) { return c.getSharedPreferences("mood", Context.MODE_PRIVATE).getBoolean("faceAuto", true); }

    @NonNull
    @Override
    public Lifecycle getLifecycle() { return lifecycle; }

    void start() {
        main.removeCallbacks(tick);
        main.postDelayed(tick, 60_000);
    }

    void stop() {
        main.removeCallbacks(tick);
        main.removeCallbacks(visibleLook);
        finish(false);
        if (island != null) island.remove();
    }

    /** Screen came on / unlocked: if a look is overdue, do it soon. */
    void poke() {
        main.removeCallbacks(tick);
        main.postDelayed(tick, 20_000);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            main.removeCallbacks(this);
            long since = System.currentTimeMillis() - prefs.getLong("faceAt", 0);
            if (since < EVERY - 30_000) { main.postDelayed(this, EVERY - since); return; }
            if (canLook()) look(true);
            main.postDelayed(this, canLook() || looking ? EVERY : 2 * 60_000);
        }
    };

    private boolean canLook() {
        if (!enabled(ctx) || looking) return false;
        if (ctx.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return false;
        PowerManager pm = ctx.getSystemService(PowerManager.class);
        if (pm != null && !pm.isInteractive()) return false;
        android.app.KeyguardManager km = ctx.getSystemService(android.app.KeyguardManager.class);
        if (km != null && km.isKeyguardLocked()) return false;
        if (LowPower.active(ctx)) return false;
        return host.cameraFree();
    }

    private void look(boolean silent) {
        if (!host.startForeground()) { DiagLog.log("face mood: no foreground"); return; }
        looking = true;
        silentRun = silent;
        smileSum = 0;
        eyeSum = 0;
        seen = 0;
        frames = 0;
        if (!silent) {
            if (island == null) island = new Island();
            island.reading();
        }
        if (detector == null) detector = FaceDetection.getClient(new FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.2f)
            .build());
        ListenableFuture<ProcessCameraProvider> f = ProcessCameraProvider.getInstance(ctx);
        f.addListener(() -> {
            if (!looking) return;
            try {
                provider = f.get();
                ImageAnalysis a = new ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build();
                a.setAnalyzer(exec, this::analyze);
                provider.unbindAll();
                lifecycle.setCurrentState(Lifecycle.State.RESUMED);
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, a);
                main.postDelayed(() -> finish(true), LOOK_MS);
            } catch (Exception e) {
                DiagLog.log("face mood camera: " + e.getClass().getSimpleName());
                finish(false);
            }
        }, main::post);
    }

    private void analyze(ImageProxy proxy) {
        if (!looking) { proxy.close(); return; }
        int rot = proxy.getImageInfo().getRotationDegrees();
        Bitmap frame;
        try { frame = proxy.toBitmap(); } finally { proxy.close(); }
        if (rot != 0) {
            Matrix m = new Matrix();
            m.postRotate(rot);
            frame = Bitmap.createBitmap(frame, 0, 0, frame.getWidth(), frame.getHeight(), m, true);
        }
        try {
            List<Face> faces = Tasks.await(detector.process(InputImage.fromBitmap(frame, 0)));
            frames++;
            Face best = null;
            for (Face fc : faces) if (best == null || fc.getBoundingBox().width() > best.getBoundingBox().width()) best = fc;
            if (best != null && best.getSmilingProbability() != null) {
                float l = best.getLeftEyeOpenProbability() == null ? 0.8f : best.getLeftEyeOpenProbability();
                float r = best.getRightEyeOpenProbability() == null ? 0.8f : best.getRightEyeOpenProbability();
                synchronized (this) {
                    smileSum += best.getSmilingProbability();
                    eyeSum += (l + r) / 2;
                    seen++;
                }
            }
        } catch (Exception ignored) {
        } finally {
            frame.recycle();
        }
    }

    private void finish(boolean judge) {
        if (!looking) return;
        looking = false;
        if (provider != null) try { provider.unbindAll(); } catch (Exception ignored) { }
        lifecycle.setCurrentState(Lifecycle.State.CREATED);
        host.endForeground();
        prefs.edit().putLong("faceAt", System.currentTimeMillis()).apply();
        if (!judge) { if (island != null && !silentRun) island.remove(); return; }
        float smile, eyes;
        int n;
        synchronized (this) { n = seen; smile = n == 0 ? 0 : smileSum / n; eyes = n == 0 ? 0 : eyeSum / n; }
        if (silentRun) {                                   // keep it quiet; the island comes in a minute
            preSmile = n < 2 ? -1 : smile;
            preEyes = eyes;
            preAt = System.currentTimeMillis();
            DiagLog.log("face mood silent: " + (n < 2 ? "no face" : "smile " + Math.round(smile * 100)));
            main.removeCallbacks(visibleLook);
            main.postDelayed(visibleLook, 60_000);
            return;
        }
        boolean pre = preSmile >= 0 && System.currentTimeMillis() - preAt < 4 * 60_000;
        if (n < 2 && pre) { logPreOnly(); island.result("👀", L.t("kein Gesicht gesehen"), false); return; }
        if (n < 2) {
            DiagLog.log("face mood: no face (" + frames + " frames)");
            if (island != null) island.result("👀", L.t("kein Gesicht gesehen"), false);
            return;
        }
        String[] cue = estimate(smile, eyes);
        String[] still = pre ? estimate(preSmile, preEyes) : cue;   // the mood counts the unwatched face
        try {
            JSONObject o = new JSONObject().put("at", System.currentTimeMillis()).put("m", Integer.parseInt(still[2]))
                .put("auto", true).put("cue", Math.round(smile * 100));
            if (pre) o.put("face", Math.round(preSmile * 100)).put("n", L.t("📷 still: ") + still[0] + L.t(" · auf Abruf: ") + cue[0]);
            else o.put("face", Math.round(smile * 100)).put("n", L.t("📷 geschätzt: ") + cue[0]);
            append(o);
        } catch (Exception ignored) { }
        preSmile = -1;
        DiagLog.log("face mood: smile " + Math.round(smile * 100) + " eyes " + Math.round(eyes * 100) + " → " + cue[0]);
        if (island != null) island.result(cue[1], pre ? L.t("vorher ") + still[0] + " → " + cue[0] : cue[0] + L.t(" · notiert"), true);
    }

    /** The island couldn't come (screen off, camera busy): the silent look still counts. */
    private void logPreOnly() {
        if (preSmile < 0 || System.currentTimeMillis() - preAt > 4 * 60_000) return;
        String[] still = estimate(preSmile, preEyes);
        try {
            append(new JSONObject().put("at", preAt).put("m", Integer.parseInt(still[2])).put("auto", true)
                .put("face", Math.round(preSmile * 100)).put("n", L.t("📷 still: ") + still[0]));
        } catch (Exception ignored) { }
        preSmile = -1;
    }

    private void append(JSONObject o) {
        JSONArray log;
        try { log = new JSONArray(prefs.getString("log", "[]")); } catch (Exception e) { log = new JSONArray(); }
        log.put(o);
        prefs.edit().putString("log", log.toString()).apply();
    }

    /** {label, emoji, mood 1..5}. Smiling is readable, sadness isn't – so 2 ("müde") is the floor. */
    static String[] estimate(float smile, float eyes) {
        if (smile >= 0.8f) return new String[]{L.t("strahlend"), "😄", "5"};
        if (smile >= 0.45f) return new String[]{L.t("lächelnd"), "🙂", "4"};
        if (eyes < 0.35f) return new String[]{L.t("müde"), "😕", "2"};
        return new String[]{L.t("neutral"), "😐", "3"};
    }

    /* ---------------- the island ---------------- */

    /** A black pill at the top centre that grows out of the camera, says what it does, and shrinks away. */
    private final class Island extends View {
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), fg = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d = ctx.getResources().getDisplayMetrics().density;
        private final WindowManager.LayoutParams lp;
        private String emoji = "", line = "";
        private boolean added, readingNow;
        private float w;
        private ValueAnimator anim;
        private final RectF r = new RectF();

        Island() {
            super(ctx);
            bg.setColor(0xFF000000);
            fg.setColor(0xFFFFFFFF);
            fg.setTextSize(15 * d);
            fg.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            dot.setColor(0xFF34C759);
            lp = new WindowManager.LayoutParams((int) (40 * d), (int) (38 * d),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = (int) (8 * d);
            if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }

        void reading() {
            readingNow = true;
            emoji = "";
            line = L.t("Stimmung …");
            show();
            grow(fg.measureText(line) + 64 * d);
        }

        void result(String e, String text, boolean ok) {
            readingNow = false;
            emoji = e;
            line = text;
            dot.setColor(ok ? 0xFF34C759 : 0xFF8E8E93);
            show();
            grow(fg.measureText(line) + 80 * d);
            main.postDelayed(() -> grow(0), 4200);
        }

        private void show() {
            if (added) return;
            try {
                windows.addView(this, lp);
                added = true;
                w = 38 * d;
            } catch (RuntimeException e) {
                DiagLog.log("face island: " + e.getMessage());
            }
        }

        void remove() {
            if (anim != null) anim.cancel();
            if (added) try { windows.removeView(this); } catch (RuntimeException ignored) { }
            added = false;
        }

        private void grow(float target) {
            if (!added) return;
            if (anim != null) anim.cancel();
            boolean closing = target <= 0;
            anim = ValueAnimator.ofFloat(w, closing ? 38 * d : target);
            anim.setDuration(closing ? 280 : 420);
            if (!closing) anim.setInterpolator(new OvershootInterpolator(1.4f));
            anim.addUpdateListener(a -> {
                w = (float) a.getAnimatedValue();
                lp.width = (int) Math.ceil(w);
                if (added) try { windows.updateViewLayout(this, lp); } catch (RuntimeException ignored) { }
                invalidate();
            });
            anim.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) { if (closing) remove(); }
            });
            anim.start();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                try {
                    ctx.startActivity(new Intent(ctx, MoodActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (RuntimeException ignored) { }
                grow(0);
            }
            return true;
        }

        @Override
        protected void onDraw(Canvas c) {
            float h = getHeight();
            r.set(0, 0, getWidth(), h);
            c.drawRoundRect(r, h / 2, h / 2, bg);
            float open = Math.max(0, Math.min(1, (getWidth() - 60 * d) / (80 * d)));
            // the green "camera on" dot, pulsing while it looks
            float pulse = readingNow ? (float) (0.6 + 0.4 * Math.sin(SystemClock.uptimeMillis() / 160.0)) : 1f;
            dot.setAlpha((int) (255 * pulse));
            c.drawCircle(getWidth() - h / 2, h / 2, 4.5f * d, dot);
            if (open > 0) {
                fg.setAlpha((int) (255 * open));
                float x = h * 0.45f;
                if (!emoji.isEmpty()) {
                    c.drawText(emoji, x, h / 2 + fg.getTextSize() * 0.36f, fg);
                    x += fg.measureText(emoji) + 8 * d;
                }
                c.save();
                c.clipRect(0, 0, getWidth() - h * 0.8f, h);
                c.drawText(line, x, h / 2 + fg.getTextSize() * 0.36f, fg);
                c.restore();
            }
            if (readingNow) postInvalidateOnAnimation();
        }
    }
}
