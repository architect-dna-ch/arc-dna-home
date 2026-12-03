package ch.architectdna.skip;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.KeyEvent;

/** Every N seconds: "next" to whatever music app is playing. Runs with the screen off. */
public class SkipService extends Service {
    static volatile boolean running;
    static volatile int seconds = 25, count;
    static volatile long nextAt;
    static volatile boolean held;                // "keep this song": timer paused, music keeps playing
    private android.widget.TextView bubble;
    private android.view.WindowManager wm;
    private final Handler h = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wl;

    private final Runnable skip = new Runnable() {
        @Override public void run() {
            if (!running || held) return;
            key(KeyEvent.KEYCODE_MEDIA_NEXT);
            count++;
            buzz();
            nextAt = SystemClock.elapsedRealtime() + seconds * 1000L;
            h.postDelayed(this, seconds * 1000L);
        }
    };

    @Override public int onStartCommand(Intent i, int f, int id) {
        if (i != null && "stop".equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (i != null && "hold".equals(i.getAction())) { toggleHold(); return START_NOT_STICKY; }
        if (i != null) seconds = i.getIntExtra("s", seconds);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel("skip") == null) nm.createNotificationChannel(new NotificationChannel("skip", "ARC 25", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, SkipActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, SkipService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "skip").setSmallIcon(android.R.drawable.ic_media_next)
            .setContentTitle("ARC 25 läuft").setContentText("Alle " + seconds + " s der nächste Song")
            .setContentIntent(open).setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "♥ Behalten / Weiter",
                PendingIntent.getService(this, 2, new Intent(this, SkipService.class).setAction("hold"), PendingIntent.FLAG_IMMUTABLE)).build())
            .addAction(new Notification.Action.Builder(null, "Stopp", stop).build()).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(25, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(25, n);
        if (wl == null) { wl = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "arc25:skip"); wl.acquire(3 * 60 * 60_000L); }
        h.removeCallbacks(skip);
        running = true; count = 0; held = false;
        showBubble();
        h.removeCallbacks(bubbleTick); h.post(bubbleTick);
        key(KeyEvent.KEYCODE_MEDIA_PLAY);
        nextAt = SystemClock.elapsedRealtime() + seconds * 1000L;
        h.postDelayed(skip, seconds * 1000L);
        return START_NOT_STICKY;
    }

    private void key(int code) {
        AudioManager am = getSystemService(AudioManager.class);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    private void buzz() {
        try { getSystemService(Vibrator.class).vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE)); } catch (Exception ignored) { }
    }

    /** Tap the bubble (or the notification): keep this song. Tap again: next song comes after a fresh interval. */
    void toggleHold() {
        if (!running) return;
        held = !held;
        h.removeCallbacks(skip);
        if (!held) { nextAt = SystemClock.elapsedRealtime() + seconds * 1000L; h.postDelayed(skip, seconds * 1000L); }
        buzz();
        paintBubble();
    }

    private final Runnable bubbleTick = new Runnable() {
        @Override public void run() { paintBubble(); if (running) h.postDelayed(this, 250); }
    };

    private void paintBubble() {
        if (bubble == null) return;
        if (held) { bubble.setText("♥"); bubble.getBackground().setTint(0xFF2BB673); }
        else {
            long left = Math.max(0, nextAt - SystemClock.elapsedRealtime());
            bubble.setText(String.valueOf((left + 999) / 1000));
            bubble.getBackground().setTint(0xFFE5472F);
        }
    }

    /** A small round countdown over every app. Tap = keep / continue, drag = move, long-press = stop. */
    private void showBubble() {
        if (bubble != null || Build.VERSION.SDK_INT < 26 || !android.provider.Settings.canDrawOverlays(this)) return;
        wm = getSystemService(android.view.WindowManager.class);
        float d = getResources().getDisplayMetrics().density;
        bubble = new android.widget.TextView(this);
        bubble.setTextColor(0xFFFFFFFF);
        bubble.setTextSize(20);
        bubble.setTypeface(android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.NORMAL));
        bubble.setGravity(android.view.Gravity.CENTER);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL); g.setColor(0xFFE5472F); g.setStroke(Math.round(3 * d), 0xFFFFFFFF);
        bubble.setBackground(g);
        bubble.setElevation(8 * d);
        final android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams(
            Math.round(62 * d), Math.round(62 * d),
            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
        lp.x = getResources().getDisplayMetrics().widthPixels - Math.round(78 * d);
        lp.y = Math.round(220 * d);
        final float[] start = new float[4];
        final boolean[] moved = {false};
        final Runnable longPress = () -> { if (!moved[0]) stopSelf(); };
        bubble.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    start[0] = lp.x; start[1] = lp.y; start[2] = e.getRawX(); start[3] = e.getRawY(); moved[0] = false;
                    h.postDelayed(longPress, 900);
                    return true;
                case android.view.MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - start[2], dy = e.getRawY() - start[3];
                    if (Math.abs(dx) + Math.abs(dy) > 12 * d) { moved[0] = true; h.removeCallbacks(longPress); }
                    if (moved[0]) { lp.x = Math.round(start[0] + dx); lp.y = Math.round(start[1] + dy); try { wm.updateViewLayout(bubble, lp); } catch (Exception ignored) { } }
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                    h.removeCallbacks(longPress);
                    if (!moved[0]) toggleHold();
                    return true;
                default:
                    h.removeCallbacks(longPress);
                    return true;
            }
        });
        try { wm.addView(bubble, lp); } catch (Exception e) { bubble = null; }
    }

    @Override public void onDestroy() {
        if (bubble != null && wm != null) try { wm.removeView(bubble); } catch (Exception ignored) { }
        bubble = null;
        running = false; held = false;
        h.removeCallbacksAndMessages(null);
        if (wl != null && wl.isHeld()) wl.release();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
