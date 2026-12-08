package ch.architectdna.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;

import com.google.common.util.concurrent.ListenableFuture;

import java.util.concurrent.Executor;

/**
 * A live camera window floating over the whiteboard: drag it anywhere, pull the corner to size it,
 * tap the shutter and exactly what you see in the bubble lands on the board where the bubble is.
 * Its own LifecycleOwner, so the board can stay a plain framework Activity.
 */
final class CamBubble extends FrameLayout implements LifecycleOwner {

    interface Listener {
        /** The shot, already cropped to what the bubble showed; l/t/w/h = the bubble on screen. */
        void onShot(Bitmap shot, float l, float t, float w, float h);

        void onClose();
    }

    private final LifecycleRegistry lifecycle = new LifecycleRegistry(this);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor mainExecutor = main::post;
    private final PreviewView preview;
    private final View flash;
    private final Listener listener;
    private final float density;
    private ProcessCameraProvider provider;
    private ImageCapture capture;
    private boolean busy;

    CamBubble(Context c, Listener l) {
        super(c);
        listener = l;
        density = c.getResources().getDisplayMetrics().density;
        setBackgroundColor(Color.BLACK);
        setElevation(dp(10));
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(28)); }
        });
        setClipToOutline(true);

        preview = new PreviewView(c);
        preview.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        addView(preview, new LayoutParams(-1, -1));

        flash = new View(c);
        flash.setBackgroundColor(Color.WHITE);
        flash.setAlpha(0f);
        addView(flash, new LayoutParams(-1, -1));

        // drag anywhere on the picture
        View drag = new View(c);
        drag.setOnTouchListener(new OnTouchListener() {
            float dx, dy;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { dx = getX() - e.getRawX(); dy = getY() - e.getRawY(); return true; }
                if (e.getActionMasked() == MotionEvent.ACTION_MOVE) { moveTo(e.getRawX() + dx, e.getRawY() + dy); return true; }
                return true;
            }
        });
        addView(drag, new LayoutParams(-1, -1));

        TextView shutter = new TextView(c);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(0xF0FFFFFF);
        ring.setStroke(dp(4), 0x66000000);
        shutter.setBackground(ring);
        shutter.setOnClickListener(v -> shoot());
        LayoutParams sl = new LayoutParams(dp(64), dp(64), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        sl.bottomMargin = dp(16);
        addView(shutter, sl);

        TextView close = round("✕");
        close.setOnClickListener(v -> listener.onClose());
        LayoutParams cl = new LayoutParams(dp(40), dp(40), Gravity.TOP | Gravity.END);
        cl.topMargin = dp(12);
        cl.rightMargin = dp(12);
        addView(close, cl);

        TextView size = round("⤡");
        size.setOnTouchListener(new OnTouchListener() {
            float sx, sy, w0, h0;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { sx = e.getRawX(); sy = e.getRawY(); w0 = getWidth(); h0 = getHeight(); return true; }
                if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    View p = (View) getParent();
                    int w = (int) Math.max(dp(180), Math.min(p.getWidth() - getX(), w0 + e.getRawX() - sx));
                    int h = (int) Math.max(dp(160), Math.min(p.getHeight() - getY(), h0 + e.getRawY() - sy));
                    ViewGroupLp(w, h);
                    return true;
                }
                return true;
            }
        });
        LayoutParams zl = new LayoutParams(dp(40), dp(40), Gravity.BOTTOM | Gravity.END);
        zl.bottomMargin = dp(12);
        zl.rightMargin = dp(12);
        addView(size, zl);

        lifecycle.setCurrentState(Lifecycle.State.CREATED);
    }

    private void ViewGroupLp(int w, int h) {
        android.view.ViewGroup.LayoutParams lp = getLayoutParams();
        lp.width = w;
        lp.height = h;
        setLayoutParams(lp);
    }

    private void moveTo(float x, float y) {
        View p = (View) getParent();
        if (p == null) return;
        setX(Math.max(-getWidth() * 0.5f, Math.min(p.getWidth() - getWidth() * 0.5f, x)));
        setY(Math.max(0, Math.min(p.getHeight() - dp(80), y)));
    }

    private TextView round(String s) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextColor(Color.WHITE);
        t.setTextSize(18);
        t.setGravity(Gravity.CENTER);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(0x99000000);
        t.setBackground(d);
        return t;
    }

    @NonNull
    @Override
    public Lifecycle getLifecycle() { return lifecycle; }

    void start() {
        lifecycle.setCurrentState(Lifecycle.State.RESUMED);
        if (provider != null) { bind(); return; }
        ListenableFuture<ProcessCameraProvider> f = ProcessCameraProvider.getInstance(getContext());
        f.addListener(() -> {
            try {
                provider = f.get();
                bind();
            } catch (Exception e) {
                android.widget.Toast.makeText(getContext(), L.t("Kamera lässt sich nicht öffnen"), android.widget.Toast.LENGTH_SHORT).show();
            }
        }, mainExecutor);
    }

    private void bind() {
        if (provider == null || !lifecycle.getCurrentState().isAtLeast(Lifecycle.State.STARTED)) return;
        try {
            provider.unbindAll();
            Preview p = new Preview.Builder().build();
            p.setSurfaceProvider(preview.getSurfaceProvider());
            capture = new ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build();
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, p, capture);
        } catch (Exception e) {
            android.widget.Toast.makeText(getContext(), L.t("Kamera lässt sich nicht öffnen"), android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    /** Board paused / bubble closed: camera off (the light goes out at once). */
    void stop() {
        if (provider != null) try { provider.unbindAll(); } catch (Exception ignored) { }
        lifecycle.setCurrentState(Lifecycle.State.CREATED);
    }

    void destroy() {
        stop();
        lifecycle.setCurrentState(Lifecycle.State.DESTROYED);
    }

    private void shoot() {
        if (busy || capture == null) return;
        busy = true;
        flash.setAlpha(0.85f);
        flash.animate().alpha(0f).setDuration(260).start();
        float l = getX(), t = getY(), w = getWidth(), h = getHeight();
        capture.takePicture(mainExecutor, new ImageCapture.OnImageCapturedCallback() {
            @Override
            public void onCaptureSuccess(@NonNull ImageProxy img) {
                Bitmap out = null;
                try {
                    Bitmap raw = img.toBitmap();
                    int rot = img.getImageInfo().getRotationDegrees();
                    Matrix m = new Matrix();
                    m.postRotate(rot);
                    Bitmap up = rot == 0 ? raw : Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), m, true);
                    out = cropTo(up, w / h);
                } catch (Exception | OutOfMemoryError ignored) {
                } finally {
                    img.close();
                }
                busy = false;
                if (out != null) listener.onShot(out, l, t, w, h);
            }

            @Override
            public void onError(@NonNull ImageCaptureException e) {
                busy = false;
                android.widget.Toast.makeText(getContext(), L.t("Foto ging nicht"), android.widget.Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** Centre crop to the bubble's shape (that's what FILL_CENTER showed), at most 2048 px. */
    private static Bitmap cropTo(Bitmap b, float aspect) {
        int bw = b.getWidth(), bh = b.getHeight();
        int cw = bw, ch = Math.round(bw / aspect);
        if (ch > bh) { ch = bh; cw = Math.round(bh * aspect); }
        float k = Math.min(1f, 2048f / Math.max(cw, ch));
        Bitmap out = Bitmap.createBitmap(Math.max(1, Math.round(cw * k)), Math.max(1, Math.round(ch * k)), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.scale(k, k);
        c.drawBitmap(b, -(bw - cw) / 2f, -(bh - ch) / 2f, new Paint(Paint.FILTER_BITMAP_FLAG));
        return out;
    }

    private int dp(float v) { return Math.round(v * density); }
}
