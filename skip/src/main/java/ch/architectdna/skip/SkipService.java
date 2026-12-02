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
    private final Handler h = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wl;

    private final Runnable skip = new Runnable() {
        @Override public void run() {
            if (!running) return;
            key(KeyEvent.KEYCODE_MEDIA_NEXT);
            count++;
            buzz();
            nextAt = SystemClock.elapsedRealtime() + seconds * 1000L;
            h.postDelayed(this, seconds * 1000L);
        }
    };

    @Override public int onStartCommand(Intent i, int f, int id) {
        if (i != null && "stop".equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (i != null) seconds = i.getIntExtra("s", seconds);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel("skip") == null) nm.createNotificationChannel(new NotificationChannel("skip", "ARC 25", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, SkipActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, SkipService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "skip").setSmallIcon(android.R.drawable.ic_media_next)
            .setContentTitle("ARC 25 läuft").setContentText("Alle " + seconds + " s der nächste Song")
            .setContentIntent(open).setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "Stopp", stop).build()).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(25, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(25, n);
        if (wl == null) { wl = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "arc25:skip"); wl.acquire(3 * 60 * 60_000L); }
        h.removeCallbacks(skip);
        running = true; count = 0;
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

    @Override public void onDestroy() {
        running = false;
        h.removeCallbacksAndMessages(null);
        if (wl != null && wl.isHeld()) wl.release();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
