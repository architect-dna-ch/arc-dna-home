package ch.architectdna.mirror;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.BatteryManager;
import android.os.Build;
import android.os.IBinder;

/**
 * On the phone, when «automatisch per Kabel» is on: waits quietly for a cable. Plugged into the
 * tablet (the phone then charges over USB) → mirroring starts and the phone goes dark; unplugged →
 * it stops. The tablet opens its viewer by itself when the phone is plugged in (USB attach filter).
 */
public class WatchService extends Service {
    private BroadcastReceiver rx;

    @Override public int onStartCommand(Intent i, int f, int id) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel("w") == null) nm.createNotificationChannel(new NotificationChannel("w", "ARC Mirror wartet", NotificationManager.IMPORTANCE_MIN));
        Notification n = new Notification.Builder(this, "w").setSmallIcon(android.R.drawable.ic_menu_slideshow)
            .setContentTitle("ARC Mirror").setContentText("Einstecken ins Tablet = spiegeln")
            .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MirrorActivity.class), PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(11, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(11, n);
        if (rx == null) {
            rx = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent e) {
                    if (Intent.ACTION_POWER_CONNECTED.equals(e.getAction())) {
                        Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                        int plug = b == null ? 0 : b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                        if (plug != BatteryManager.BATTERY_PLUGGED_USB || SendService.running) return;   // a wall charger is not the tablet
                        try {
                            startActivity(new Intent(c, MirrorActivity.class).putExtra("auto", true)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
                        } catch (Exception ignored) { }
                    } else if (Intent.ACTION_POWER_DISCONNECTED.equals(e.getAction()) && SendService.running) {
                        startService(new Intent(c, SendService.class).setAction("stop"));
                    }
                }
            };
            IntentFilter fl = new IntentFilter(Intent.ACTION_POWER_CONNECTED);
            fl.addAction(Intent.ACTION_POWER_DISCONNECTED);
            registerReceiver(rx, fl);
        }
        return START_STICKY;
    }

    @Override public void onDestroy() { if (rx != null) unregisterReceiver(rx); rx = null; super.onDestroy(); }
    @Override public IBinder onBind(Intent i) { return null; }

    /** Restarts the watcher after a reboot (only if switched on). */
    public static class Boot extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if (c.getSharedPreferences("m", MODE_PRIVATE).getBoolean("auto", false))
                try { c.startForegroundService(new Intent(c, WatchService.class)); } catch (Exception ignored) { }
        }
    }
}
