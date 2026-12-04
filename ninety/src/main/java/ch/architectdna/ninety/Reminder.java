package ch.architectdna.ninety;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.Calendar;

/** 20:30 every day: if today's three promises aren't kept yet, one short nudge. Nothing if they are. */
public class Reminder extends BroadcastReceiver {

    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        Calendar k = Calendar.getInstance();
        k.set(Calendar.HOUR_OF_DAY, 20); k.set(Calendar.MINUTE, 30); k.set(Calendar.SECOND, 0);
        if (k.getTimeInMillis() < System.currentTimeMillis()) k.add(Calendar.DATE, 1);
        PendingIntent pi = PendingIntent.getBroadcast(c, 90, new Intent(c, Reminder.class).setAction("ch.architectdna.ninety.NUDGE"),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, k.getTimeInMillis(), AlarmManager.INTERVAL_DAY, pi);
    }

    @Override
    public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) { schedule(c); return; }
        Mission m = new Mission(c);
        if (!m.started() || m.finished()) return;
        int open = 3 - m.doneToday();
        if (open <= 0) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (nm.getNotificationChannel("n90") == null) nm.createNotificationChannel(new NotificationChannel("n90", "Operation 90", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open90 = PendingIntent.getActivity(c, 0, new Intent(c, MissionActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(c, "n90").setSmallIcon(android.R.drawable.star_on)
            .setContentTitle("Tag " + m.day() + " · noch " + open + (open == 1 ? " Versprechen" : " Versprechen") + " offen")
            .setContentText("Halt dein Wort. Auch 15 Minuten zählen.")
            .setContentIntent(open90).setAutoCancel(true).build();
        nm.notify(90, n);
    }
}
