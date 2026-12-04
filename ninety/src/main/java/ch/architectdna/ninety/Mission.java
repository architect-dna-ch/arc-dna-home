package ch.architectdna.ninety;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** The mission's state: start date, three promises per day, people helped. All in this app's preferences. */
final class Mission {
    static final String[][] PROMISES = {
        {"KÖRPER", "Boxen oder trainieren", "auch 15 Minuten zählen"},
        {"KOPF", "45 Min lernen oder 1 Bewerbung", "eins von beiden"},
        {"BASIS", "Essen · Quetiapin · 23:00 im Bett", "das Fundament"},
    };
    static final int DAYS = 90;
    private final SharedPreferences p;
    private static final SimpleDateFormat F = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);

    Mission(Context c) { p = c.getSharedPreferences("mission", Context.MODE_PRIVATE); }

    boolean started() { return p.getLong("start", 0) > 0; }

    void start() { p.edit().putLong("start", midnight(System.currentTimeMillis())).apply(); }

    void reset() { p.edit().clear().apply(); }

    static long midnight(long t) {
        Calendar k = Calendar.getInstance(); k.setTimeInMillis(t);
        k.set(Calendar.HOUR_OF_DAY, 0); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        return k.getTimeInMillis();
    }

    /** 1 on the first day. */
    int day() {
        if (!started()) return 0;
        return (int) Math.round((midnight(System.currentTimeMillis()) - p.getLong("start", 0)) / 86_400_000.0) + 1;
    }

    boolean finished() { return day() > DAYS; }

    static String key(long t) { return F.format(new Date(t)); }

    String today() { return key(System.currentTimeMillis()); }

    int mask(String day) { return p.getInt("m_" + day, 0); }

    boolean done(int i) { return (mask(today()) & (1 << i)) != 0; }

    void toggle(int i) { p.edit().putInt("m_" + today(), mask(today()) ^ (1 << i)).apply(); }

    int doneToday() { return Integer.bitCount(mask(today())); }

    /** Day n of the mission (1-based) → 0..3 promises kept. */
    int keptOn(int n) {
        long t = p.getLong("start", 0) + (long) (n - 1) * 86_400_000L + 3_600_000L * 3;
        return Integer.bitCount(mask(key(t)));
    }

    int totalKept() { int s = 0; for (int n = 1; n <= Math.min(day(), DAYS); n++) s += keptOn(n); return s; }

    int perfectDays() { int s = 0; for (int n = 1; n <= Math.min(day(), DAYS); n++) if (keptOn(n) == 3) s++; return s; }

    /** Days in a row with all three kept (today counts once it's complete; an incomplete today doesn't break it). */
    int streak() {
        int s = 0, n = Math.min(day(), DAYS);
        if (n >= 1 && keptOn(n) < 3) n--;
        while (n >= 1 && keptOn(n) == 3) { s++; n--; }
        return s;
    }

    /** "Never twice in a row" broken: the last two full days both had a promise missed. */
    boolean twoMissed() {
        int n = Math.min(day(), DAYS + 1);
        return n >= 3 && keptOn(n - 1) < 3 && keptOn(n - 2) < 3;
    }

    // ---- people helped (one a week) ----
    List<String[]> helped() {
        List<String[]> out = new ArrayList<>();
        String raw = p.getString("helped", "");
        if (raw.isEmpty()) return out;
        for (String line : raw.split("\n")) { int t = line.indexOf('\t'); if (t > 0) out.add(new String[]{line.substring(0, t), line.substring(t + 1)}); }
        return out;
    }

    void addHelped(String what) {
        String line = new SimpleDateFormat("d.M.", Locale.ROOT).format(new Date()) + "\t" + what.replace('\n', ' ').replace('\t', ' ');
        String raw = p.getString("helped", "");
        p.edit().putString("helped", raw.isEmpty() ? line : line + "\n" + raw).apply();
    }

    int week() { return Math.max(1, (day() - 1) / 7 + 1); }
}
