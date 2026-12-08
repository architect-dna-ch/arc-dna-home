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
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * ARC Plan's structure for you: exams from the school calendar announced 14, 7, 3 and 1 days before and
 * on the morning itself (07:00), and every evening (18:30) one small block: "20 min for the next exam".
 * Tapping ▶ starts a 20-minute countdown in the notification; finishing it grows a streak.
 */
public class ExamReceiver extends BroadcastReceiver {
    private static final String CH_EXAM = "arc_exams", CH_LEARN = "arc_learn";
    static final String MORNING = "ch.architectdna.home.EXAM_MORNING", EVENING = "ch.architectdna.home.EXAM_EVENING",
        START = "ch.architectdna.home.LEARN_START", DONE = "ch.architectdna.home.LEARN_DONE";
    private static final int ID_EXAM = 7401, ID_LEARN = 7402, ID_TIMER = 7403;
    private static final long BLOCK = 20 * 60_000L;

    static boolean enabled(Context c) { return prefs(c).getBoolean("examAlarm", true); }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("school", Context.MODE_PRIVATE); }

    /** Arms the next 07:00 and 18:30 (again after every firing, boot and update). */
    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent m = pi(c, MORNING, 1), e = pi(c, EVENING, 2);
        if (!enabled(c)) { am.cancel(m); am.cancel(e); return; }
        set(am, next(7, 0), m);
        set(am, next(18, 30), e);
    }

    private static void set(AlarmManager am, long at, PendingIntent p) {
        try {
            if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
        } catch (SecurityException ex) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
        }
    }

    private static long next(int h, int min) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, h);
        c.set(Calendar.MINUTE, min);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= System.currentTimeMillis() + 30_000) c.add(Calendar.DAY_OF_YEAR, 1);
        return c.getTimeInMillis();
    }

    private static PendingIntent pi(Context c, String action, int code) {
        return PendingIntent.getBroadcast(c, code, new Intent(c, ExamReceiver.class).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        String a = String.valueOf(intent.getAction());
        if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) { schedule(ctx); return; }
        if (START.equals(a)) { startBlock(ctx, intent.getStringExtra("what")); return; }
        if (DONE.equals(a)) { doneBlock(ctx); return; }
        if (!MORNING.equals(a) && !EVENING.equals(a)) return;
        schedule(ctx);
        if (!enabled(ctx)) return;
        PendingResult r = goAsync();
        new Thread(() -> {
            try {
                if (MORNING.equals(a)) SchoolActivity.fetch(ctx, 8_000);      // fresh calendar before announcing
                List<SchoolActivity.Ev> exams = upcoming(ctx, 15);
                if (MORNING.equals(a)) morning(ctx, exams); else evening(ctx, exams);
            } catch (Exception e) {
                DiagLog.log("exam alarm: " + e.getClass().getSimpleName());
            } finally {
                r.finish();
            }
        }, "arc-exam-alarm").start();
    }

    private static List<SchoolActivity.Ev> upcoming(Context c, int days) {
        long now = System.currentTimeMillis(), until = now + days * 86_400_000L;
        List<SchoolActivity.Ev> out = new ArrayList<>();
        for (SchoolActivity.Ev e : SchoolActivity.load(c)) if (e.end > now && e.start < until && SchoolActivity.isExam(e)) out.add(e);
        return out;
    }

    /** The school's short codes ("E-BM2…", "MAT-…") as subject names. */
    static String subject(SchoolActivity.Ev e) {
        String t = e.title.trim();
        String code = t.contains("-") ? t.substring(0, t.indexOf('-')).toUpperCase(Locale.ROOT) : "";
        switch (code) {
            case "E": return L.t("Englisch");
            case "D": return L.t("Deutsch");
            case "F": return L.t("Französisch");
            case "MAT": case "M": return L.t("Mathematik");
            case "FRW": return L.t("Finanz- und Rechnungswesen");
            case "WR": return L.t("Wirtschaft und Recht");
            case "GE": case "G": return L.t("Geschichte");
            case "IKA": return "IKA";
            default: return t.length() > 40 ? t.substring(0, 40) + "…" : t;
        }
    }

    private static void morning(Context c, List<SchoolActivity.Ev> exams) {
        StringBuilder b = new StringBuilder();
        String title = null;
        SimpleDateFormat day = new SimpleDateFormat("EEE d.M., HH:mm", Locale.GERMAN), hm = new SimpleDateFormat("HH:mm", Locale.GERMAN);
        for (SchoolActivity.Ev e : exams) {
            int d = SchoolActivity.daysLeft(e.start);
            String s = subject(e);
            if (d == 0) {
                if (title == null) title = L.t("Heute Prüfung: ") + s + (e.allDay ? "" : L.t(" um ") + hm.format(e.start));
                b.append("📝 ").append(L.t("heute")).append(": ").append(s).append(e.allDay ? "" : " · " + hm.format(e.start))
                    .append(e.where.isEmpty() ? "" : " · " + e.where).append('\n');
            } else if (d == 1 || d == 3 || d == 7 || d == 14) {
                if (title == null) title = (d == 1 ? L.t("Morgen: ") : L.t("In ") + d + L.t(" Tagen: ")) + s;
                b.append("📅 ").append(d == 1 ? L.t("morgen") : L.t("in ") + d + L.t(" Tagen")).append(": ").append(s)
                    .append(" · ").append(day.format(e.start)).append('\n');
            }
        }
        if (title == null) return;
        if (b.indexOf("\n") == b.length() - 1 && b.indexOf("📝") == 0) b.append(L.t("Du schaffst das. Atmen, lesen, dann schreiben."));
        notify(c, CH_EXAM, L.t("Prüfungen"), ID_EXAM, title, b.toString().trim(), null);
    }

    private static void evening(Context c, List<SchoolActivity.Ev> exams) {
        SchoolActivity.Ev next = null;
        for (SchoolActivity.Ev e : exams) if (SchoolActivity.daysLeft(e.start) >= 1) { next = e; break; }
        if (next == null) return;
        int d = SchoolActivity.daysLeft(next.start);
        String s = subject(next);
        int streak = streak(c);
        String text = (d == 1 ? L.t("Prüfung morgen") : L.t("Prüfung in ") + d + L.t(" Tagen"))
            + (streak > 0 ? " · 🔥 " + streak + (streak == 1 ? L.t(" Tag") : L.t(" Tage")) : "")
            + L.t("\nNur 20 Minuten. Eine Sache. Dann ist gut.");
        Intent go = new Intent(c, ExamReceiver.class).setAction(START).putExtra("what", s);
        PendingIntent start = PendingIntent.getBroadcast(c, 3, go, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        notify(c, CH_LEARN, L.t("20 min Lernen"), ID_LEARN, L.t("20 min für ") + s, text,
            new Notification.Action.Builder(null, L.t("▶ 20 MIN STARTEN"), start).build());
    }

    private static void startBlock(Context c, String what) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(ID_LEARN);
        long end = System.currentTimeMillis() + BLOCK;
        prefs(c).edit().putLong("learnEnd", end).putString("learnWhat", what == null ? "" : what).apply();
        channel(c, CH_LEARN, L.t("20 min Lernen"));
        Notification n = new Notification.Builder(c, CH_LEARN)
            .setSmallIcon(R.drawable.ic_line_school)
            .setContentTitle(L.t("📖 Lernen: ") + (what == null ? "" : what))
            .setContentText(L.t("Handy weg, nur das. Ich melde mich, wenn's vorbei ist."))
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setWhen(end)
            .setShowWhen(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open(c))
            .build();
        if (nm != null) nm.notify(ID_TIMER, n);
        set(c.getSystemService(AlarmManager.class), end, pi(c, DONE, 4));
    }

    private static void doneBlock(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(ID_TIMER);
        SharedPreferences p = prefs(c);
        if (p.getLong("learnEnd", 0) == 0) return;
        long today = dayNo(System.currentTimeMillis()), last = p.getLong("learnDay", -1);
        int streak = last == today ? p.getInt("learnStreak", 1) : last == today - 1 ? p.getInt("learnStreak", 0) + 1 : 1;
        p.edit().putLong("learnEnd", 0).putLong("learnDay", today).putInt("learnStreak", streak)
            .putInt("learnTotal", p.getInt("learnTotal", 0) + 1).apply();
        notify(c, CH_LEARN, L.t("20 min Lernen"), ID_LEARN, L.t("✓ 20 min geschafft"),
            "🔥 " + streak + (streak == 1 ? L.t(" Tag") : L.t(" Tage in Folge")) + L.t(". Genau so baut man es auf."), null);
    }

    static int streak(Context c) {
        SharedPreferences p = prefs(c);
        long last = p.getLong("learnDay", -1), today = dayNo(System.currentTimeMillis());
        return last >= today - 1 ? p.getInt("learnStreak", 0) : 0;
    }

    private static long dayNo(long t) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        return c.get(Calendar.YEAR) * 400L + c.get(Calendar.DAY_OF_YEAR);
    }

    private static PendingIntent open(Context c) {
        Intent i = new Intent(c, SchoolActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, 5, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void channel(Context c, String id, String name) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(id) == null)
            nm.createNotificationChannel(new NotificationChannel(id, name, NotificationManager.IMPORTANCE_DEFAULT));
    }

    private static void notify(Context c, String ch, String chName, int id, String title, String text, Notification.Action action) {
        channel(c, ch, chName);
        Notification.Builder b = new Notification.Builder(c, ch)
            .setSmallIcon(R.drawable.ic_line_school)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(new Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open(c));
        if (action != null) b.addAction(action);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(id, b.build());
    }
}
