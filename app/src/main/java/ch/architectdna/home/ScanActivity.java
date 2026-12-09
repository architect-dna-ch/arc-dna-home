package ch.architectdna.home;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.Preview;
import androidx.camera.core.UseCaseGroup;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;

import java.io.File;
import java.util.ArrayList;

/**
 * 📷 Fullscreen scan camera for the board: the whole screen is the viewfinder, what you see is what
 * lands on the board (the photo is cut to the screen's shape). Several pages in a row, ✓ puts them on
 * the board. Tap the picture to focus there. Google's document scanner stays on a long-press of SCAN.
 */
public class ScanActivity extends Activity implements LifecycleOwner {

    static final String EXTRA_URIS = "uris";

    private final LifecycleRegistry life = new LifecycleRegistry(this);
    private PreviewView view;
    private ImageCapture capture;
    private Camera camera;
    private final ArrayList<String> shots = new ArrayList<>();
    private TextView count, flash;
    private View blink;
    private boolean flashOn;

    @NonNull @Override public Lifecycle getLifecycle() { return life; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        life.setCurrentState(Lifecycle.State.CREATED);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28)
            getWindow().getAttributes().layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        float d = getResources().getDisplayMetrics().density;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        view = new PreviewView(this);
        view.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        view.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        root.addView(view, new FrameLayout.LayoutParams(-1, -1));
        view.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_UP && camera != null) {
                camera.getCameraControl().startFocusAndMetering(new FocusMeteringAction.Builder(
                    view.getMeteringPointFactory().createPoint(e.getX(), e.getY())).build());
            }
            return true;
        });
        blink = new View(this);
        blink.setBackgroundColor(Color.WHITE);
        blink.setAlpha(0f);
        root.addView(blink, new FrameLayout.LayoutParams(-1, -1));

        // top corners: ✕ and flash
        TextView close = pill("✕", d);
        close.setOnClickListener(v -> finishWith());
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        cl.setMargins((int) (16 * d), (int) (20 * d), 0, 0);
        root.addView(close, cl);
        flash = pill("⚡ AUS", d);
        flash.setOnClickListener(v -> {
            flashOn = !flashOn;
            flash.setText(flashOn ? "⚡ AN" : "⚡ AUS");
            if (camera != null) camera.getCameraControl().enableTorch(flashOn);
        });
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        fl.setMargins(0, (int) (20 * d), (int) (16 * d), 0);
        root.addView(flash, fl);

        // bottom: page count · shutter · done
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER);
        count = pill(L.t("0 Seiten"), d);
        bar.addView(count);
        View shutter = new View(this);
        GradientDrawable sg = new GradientDrawable();
        sg.setShape(GradientDrawable.OVAL);
        sg.setColor(0xEEFFFFFF);
        sg.setStroke((int) (5 * d), 0x66000000);
        shutter.setBackground(sg);
        shutter.setOnClickListener(v -> shoot());
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams((int) (78 * d), (int) (78 * d));
        sl.setMargins((int) (28 * d), 0, (int) (28 * d), 0);
        bar.addView(shutter, sl);
        TextView done = pill(L.t("✓ FERTIG"), d);
        done.setOnClickListener(v -> finishWith());
        bar.addView(done);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bl.bottomMargin = (int) (28 * d);
        root.addView(bar, bl);
        setContentView(root);
        immersive();

        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start();
        else requestPermissions(new String[]{Manifest.permission.CAMERA}, 3);
    }

    private void immersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) immersive(); }

    @Override
    public void onRequestPermissionsResult(int r, @NonNull String[] p, @NonNull int[] g) {
        super.onRequestPermissionsResult(r, p, g);
        if (g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) start(); else finishWith();
    }

    private void start() {
        com.google.common.util.concurrent.ListenableFuture<ProcessCameraProvider> f = ProcessCameraProvider.getInstance(this);
        f.addListener(() -> {
            try {
                ProcessCameraProvider provider = f.get();
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(view.getSurfaceProvider());
                capture = new ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setTargetRotation(getWindowManager().getDefaultDisplay().getRotation())
                    .build();
                provider.unbindAll();
                // view.post: the viewport (= screen shape) is known once the PreviewView is laid out
                view.post(() -> {
                    try {
                        UseCaseGroup.Builder g = new UseCaseGroup.Builder().addUseCase(preview).addUseCase(capture);
                        if (view.getViewPort() != null) g.setViewPort(view.getViewPort());
                        camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, g.build());
                        life.setCurrentState(Lifecycle.State.RESUMED);
                    } catch (Exception e) {
                        Toast.makeText(this, L.t("Kamera geht nicht: ") + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                Toast.makeText(this, L.t("Kamera geht nicht: ") + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }, getMainExecutor());
    }

    private void shoot() {
        if (capture == null) return;
        blink.setAlpha(0.8f);
        blink.animate().alpha(0f).setDuration(260).start();
        File out = new File(getCacheDir(), "scan_" + System.currentTimeMillis() + ".jpg");
        capture.takePicture(new ImageCapture.OutputFileOptions.Builder(out).build(), getMainExecutor(),
            new ImageCapture.OnImageSavedCallback() {
                @Override public void onImageSaved(@NonNull ImageCapture.OutputFileResults r) {
                    shots.add(Uri.fromFile(out).toString());
                    count.setText(shots.size() + (shots.size() == 1 ? L.t(" Seite") : L.t(" Seiten")));
                }
                @Override public void onError(@NonNull ImageCaptureException e) {
                    Toast.makeText(ScanActivity.this, L.t("Foto ging nicht: ") + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            });
    }

    private void finishWith() {
        if (!shots.isEmpty()) setResult(RESULT_OK, new Intent().putStringArrayListExtra(EXTRA_URIS, shots));
        else setResult(RESULT_CANCELED);
        finish();
    }

    @Override public void onBackPressed() { finishWith(); }

    @Override
    protected void onDestroy() {
        life.setCurrentState(Lifecycle.State.DESTROYED);
        super.onDestroy();
    }

    private TextView pill(String s, float d) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(Color.WHITE);
        t.setTextSize(15);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setPadding((int) (16 * d), (int) (10 * d), (int) (16 * d), (int) (10 * d));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x99000000);
        g.setCornerRadius(40 * d);
        t.setBackground(g);
        return t;
    }
}
