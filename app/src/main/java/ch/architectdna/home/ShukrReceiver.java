package ch.architectdna.home;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** 🌙 ARC Shukr's evening nudge: "3 lines for today" – only if today's look-back isn't written yet. */
public class ShukrReceiver extends BroadcastReceiver {
    static final String EVENING = "ch.architectdna.home.SHUKR_EVENING";
    private static final String CH = "arc_shukr";
    private static final int ID = 7501;

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("shukr", Context.MODE_PRIVATE); }

    static boolean on(Context c) { return prefs(c).getBoolean("remind", true); }

    static int minute(Context c) { return prefs(c).getInt("minute", 21 * 60 + 30); }

    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent p = PendingIntent.getBroadcast(c, 31, new Intent(c, ShukrReceiver.class).setAction(EVENING),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (!on(c)) { am.cancel(p); return; }
        int m = minute(c);
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, m / 60);
        cal.set(Calendar.MINUTE, m % 60);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis() + 30_000) cal.add(Calendar.DAY_OF_YEAR, 1);
        try {
            if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), p);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), p);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), p);
        }
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        String a = String.valueOf(intent.getAction());
        schedule(c);
        if (!EVENING.equals(a) || !on(c)) return;
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
        try {
            org.json.JSONObject d = new org.json.JSONObject(prefs(c).getString("days", "{}")).optJSONObject(today);
            if (d != null && !d.optString("b").isEmpty()) return;          // already written
        } catch (Exception ignored) { }
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (nm.getNotificationChannel(CH) == null)
            nm.createNotificationChannel(new NotificationChannel(CH, "ARC Shukr", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open = PendingIntent.getActivity(c, 32, new Intent(c, ShukrActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text = L.t("Ein Segen · was besser lief als befürchtet · ein kleiner Sieg. Zwei Minuten, dann schlafen.");
        nm.notify(ID, new Notification.Builder(c, CH)
            .setSmallIcon(R.drawable.ic_line_shukr)
            .setContentTitle(L.t("🌙 3 Zeilen für heute"))
            .setContentText(text)
            .setStyle(new Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build());
    }
}
