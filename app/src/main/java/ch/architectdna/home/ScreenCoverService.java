package ch.architectdna.home;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

/**
 * 📵 Runs on a phone with a damaged screen: the upper part becomes pure black and swallows every
 * touch there (no ghost taps from the broken area); you use the phone in the strip that's left.
 * Started from the tablet over USB (Handy-Spiegel → ▀ OBEN AUS), or "--ez off true" to remove it.
 */
public class ScreenCoverService extends Service {

    private View cover;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        boolean off = i != null && i.getBooleanExtra("off", false);
        float frac = i == null ? 0.67f : Math.max(0.1f, Math.min(0.9f, i.getFloatExtra("frac", 0.67f)));
        foreground();
        removeCover();
        if (off) { stopForeground(true); stopSelf(); return START_NOT_STICKY; }
        getSharedPreferences("cover", MODE_PRIVATE).edit().putFloat("frac", frac).apply();
        int h = Math.round(getResources().getDisplayMetrics().heightPixels * frac);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, h,
            Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE);
        lp.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        cover = new View(this) {
            @Override public boolean onTouchEvent(MotionEvent e) { return true; }     // broken area: every touch ends here
        };
        cover.setBackgroundColor(0xFF000000);
        try { getSystemService(WindowManager.class).addView(cover, lp); }
        catch (Exception e) { DiagLog.log("cover: " + e.getMessage()); cover = null; }
        return START_STICKY;
    }

    private void foreground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new NotificationChannel("arc_cover", "Bildschirm-Abdeckung", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0, new Intent(this, ScreenCoverService.class).putExtra("off", true),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "arc_cover") : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_line_shukr).setContentTitle("📵 Oberer Bildschirm aus").setContentText("Tippen = wieder ganz an")
            .setContentIntent(stop).setOngoing(true);
        if (Build.VERSION.SDK_INT >= 34) startForeground(7420, b.build(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(7420, b.build());
    }

    private void removeCover() {
        if (cover == null) return;
        try { getSystemService(WindowManager.class).removeView(cover); } catch (Exception ignored) { }
        cover = null;
    }

    @Override public void onDestroy() { removeCover(); super.onDestroy(); }
}
