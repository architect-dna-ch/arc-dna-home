package ch.architectdna.strom;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;

import java.util.Calendar;

/**
 * Sits quietly in the background. When a charger goes in, it measures for 5 minutes: how many percent came in
 * and how much current flows. Too little (less than 2 % in 5 min, or under 500 mA) and you're not in the school
 * hours → strong vibration + a notification, so you swap cable or plug before you leave with an empty phone.
 */
public class StromService extends Service {
    static final long CHECK_MS = 5 * 60_000L;
    static volatile boolean charging;
    static volatile long since;           // elapsedRealtime when plugged in
    static volatile int startLevel = -1;
    private final Handler h = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wl;
    private long sumMa; private int samples;

    private final BroadcastReceiver power = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_POWER_CONNECTED.equals(i.getAction())) plugged();
            else if (Intent.ACTION_POWER_DISCONNECTED.equals(i.getAction())) unplugged();
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel("watch") == null)
            nm.createNotificationChannel(new NotificationChannel("watch", "Wacht übers Laden", NotificationManager.IMPORTANCE_MIN));
        if (nm.getNotificationChannel("slow") == null) {
            NotificationChannel ch = new NotificationChannel("slow", "Lädt zu langsam", NotificationManager.IMPORTANCE_HIGH);
            ch.enableVibration(true); ch.setVibrationPattern(new long[]{0, 600, 250, 600, 250, 900});
            nm.createNotificationChannel(ch);
        }
        IntentFilter f = new IntentFilter(Intent.ACTION_POWER_CONNECTED); f.addAction(Intent.ACTION_POWER_DISCONNECTED);
        registerReceiver(power, f);
    }

    @Override public int onStartCommand(Intent i, int fl, int id) {
        Notification n = new Notification.Builder(this, "watch").setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle("ARC Strom wacht").setContentText("Prüft 5 Minuten nach dem Einstecken, ob genug Strom kommt")
            .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, StromActivity.class), PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(7, n);
        if (isCharging(this) && !charging) plugged();       // already plugged in when the app starts
        return START_STICKY;
    }

    static boolean isCharging(Context c) {
        Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }
    static int level(Context c) { return c.getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY); }

    /** Charging current in mA (positive = into the battery). Phones report µA or mA, either sign; normalised here. */
    static int currentMa(Context c) {
        int v = c.getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        if (v == Integer.MIN_VALUE || v == 0) return 0;
        int ma = Math.abs(v) > 20_000 ? Math.abs(v) / 1000 : Math.abs(v);
        return ma;
    }

    private void plugged() {
        charging = true; since = SystemClock.elapsedRealtime(); startLevel = level(this);
        sumMa = 0; samples = 0;
        h.removeCallbacksAndMessages(null);
        if (wl == null) wl = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "arcstrom:check");
        if (!wl.isHeld()) wl.acquire(CHECK_MS + 60_000L);
        h.postDelayed(sample, 20_000);
        h.postDelayed(this::check, CHECK_MS);
    }

    private void unplugged() {
        charging = false; startLevel = -1;
        h.removeCallbacksAndMessages(null);
        if (wl != null && wl.isHeld()) wl.release();
    }

    private final Runnable sample = new Runnable() {
        @Override public void run() {
            if (!charging) return;
            int ma = currentMa(StromService.this);
            if (ma > 0) { sumMa += ma; samples++; }
            h.postDelayed(this, 20_000);
        }
    };

    private void check() {
        h.removeCallbacks(sample);
        if (wl != null && wl.isHeld()) wl.release();
        if (!charging) return;
        int now = level(this), gain = now - startLevel;
        int avgMa = samples > 0 ? (int) (sumMa / samples) : 0;
        boolean nearlyFull = startLevel >= 90;                       // phones slow down on purpose near 100 %
        boolean slowByPercent = gain < 2;
        boolean slowByCurrent = avgMa > 0 && avgMa < 500;
        boolean slow = !nearlyFull && (slowByPercent || slowByCurrent) && !(avgMa >= 900);
        boolean school = inSchool(this);
        log(this, startLevel, now, avgMa, slow, school);
        if (slow && !school) warn(now, gain, avgMa);
    }

    private void warn(int now, int gain, int avgMa) {
        try { getSystemService(Vibrator.class).vibrate(VibrationEffect.createWaveform(new long[]{0, 600, 250, 600, 250, 900}, -1)); } catch (Exception ignored) { }
        String why = "+" + gain + " % in 5 Min" + (avgMa > 0 ? " · " + avgMa + " mA" : "") + ". Kabel oder Stecker wechseln.";
        Notification n = new Notification.Builder(this, "slow").setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("⚡ Lädt zu langsam (" + now + " %)").setContentText(why)
            .setStyle(new Notification.BigTextStyle().bigText(why + "\nBeim Laden nicht zocken oder streamen, das frisst den Strom."))
            .setContentIntent(PendingIntent.getActivity(this, 1, new Intent(this, StromActivity.class), PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true).build();
        getSystemService(NotificationManager.class).notify(8, n);
    }

    /** School hours from the app (default Mon–Fri 8–16). Outside them it warns. */
    static boolean inSchool(Context c) {
        SharedPreferences p = c.getSharedPreferences("s", MODE_PRIVATE);
        if (!p.getBoolean("school", true)) return false;
        Calendar k = Calendar.getInstance();
        int d = k.get(Calendar.DAY_OF_WEEK);
        if (d == Calendar.SATURDAY || d == Calendar.SUNDAY) return false;
        int h = k.get(Calendar.HOUR_OF_DAY);
        return h >= p.getInt("from", 8) && h < p.getInt("to", 16);
    }

    /** Last 20 checks: time|from%|to%|mA|slow|school */
    static void log(Context c, int from, int to, int ma, boolean slow, boolean school) {
        SharedPreferences p = c.getSharedPreferences("s", MODE_PRIVATE);
        String line = System.currentTimeMillis() + "|" + from + "|" + to + "|" + ma + "|" + (slow ? 1 : 0) + "|" + (school ? 1 : 0);
        String all = line + "\n" + p.getString("log", "");
        String[] a = all.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(20, a.length); i++) if (!a[i].isEmpty()) sb.append(a[i]).append('\n');
        p.edit().putString("log", sb.toString()).apply();
    }

    @Override public void onDestroy() {
        try { unregisterReceiver(power); } catch (Exception ignored) { }
        unplugged();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
