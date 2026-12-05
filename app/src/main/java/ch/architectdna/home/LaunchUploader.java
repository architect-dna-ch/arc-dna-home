package ch.architectdna.home;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Launch (architect-dna.ch/launch): every Sunday at 21:00 the week's most-played songs, Monday 00:00 to now,
 * from this phone and the tablet's shared history, go up to the site and replace last week's list.
 * Also runs on app start if Sunday's upload was missed (until Monday noon), and on demand from the hub.
 * The upload key is made on this device the first time and never leaves it except to the site; the site
 * registers the first key it sees and accepts only that one afterwards.
 */
public class LaunchUploader extends BroadcastReceiver {

    private static final String URL_API = "https://architect-dna.ch/api/launch";

    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        Calendar k = Calendar.getInstance();
        k.set(Calendar.DAY_OF_WEEK, Calendar.SUNDAY);
        k.set(Calendar.HOUR_OF_DAY, 21); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        if (k.getTimeInMillis() <= System.currentTimeMillis()) k.add(Calendar.WEEK_OF_YEAR, 1);
        PendingIntent pi = PendingIntent.getBroadcast(c, 7021, new Intent(c, LaunchUploader.class).setAction("ch.architectdna.home.LAUNCH"),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, k.getTimeInMillis(), AlarmManager.INTERVAL_DAY * 7, pi);
    }

    @Override public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) { schedule(c); return; }
        final PendingResult r = goAsync();
        final Context app = c.getApplicationContext();
        new Thread(() -> { try { upload(app, false); } finally { r.finish(); } }, "arc-launch").start();
    }

    /** On app start: if it's Sunday after 21:00 or Monday morning and this week hasn't gone up yet. */
    static void catchUp(Context c) {
        schedule(c);
        Calendar k = Calendar.getInstance();
        int dow = k.get(Calendar.DAY_OF_WEEK), h = k.get(Calendar.HOUR_OF_DAY);
        boolean due = (dow == Calendar.SUNDAY && h >= 21) || (dow == Calendar.MONDAY && h < 12);
        if (!due) return;
        final Context app = c.getApplicationContext();
        new Thread(() -> upload(app, false), "arc-launch").start();
    }

    /** Monday 00:00 of the week to publish (on Monday morning: last week's Monday). */
    static long weekStart() {
        Calendar k = Calendar.getInstance();
        if (k.get(Calendar.DAY_OF_WEEK) == Calendar.MONDAY && k.get(Calendar.HOUR_OF_DAY) < 12) k.add(Calendar.DATE, -7);
        k.setFirstDayOfWeek(Calendar.MONDAY);
        k.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY);
        k.set(Calendar.HOUR_OF_DAY, 0); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        return k.getTimeInMillis();
    }

    /** This device's own random upload key, made once. */
    private static String key(SharedPreferences p) {
        String k = p.getString("key", "");
        if (k.length() >= 32) return k;
        byte[] b = new byte[24];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        k = sb.toString();
        p.edit().putString("key", k).apply();
        return k;
    }

    /** @return number of songs uploaded, 0 if nothing to do, -1 on error, -2 if the site belongs to another key. */
    static int upload(Context c, boolean force) {
        SharedPreferences p = c.getSharedPreferences("launch", Context.MODE_PRIVATE);
        long from = weekStart(), to = Math.min(System.currentTimeMillis(), from + 7L * 86_400_000L);
        if (!force && p.getLong("week", 0) == from) return 0;
        final Map<String, int[]> count = new HashMap<>();
        Map<String, String[]> meta = new HashMap<>();
        for (String[] e : MusicStats.history(c)) {
            if (e.length < 3) continue;
            long t;
            try { t = Long.parseLong(e[0]); } catch (NumberFormatException x) { continue; }
            if (t < from || t > to || e[1] == null || e[1].trim().isEmpty()) continue;
            String title = e[1].trim(), artist = e[2] == null ? "" : e[2].trim();
            String k = title.toLowerCase(java.util.Locale.ROOT) + "\u0001" + artist.toLowerCase(java.util.Locale.ROOT);
            int[] n = count.get(k);
            if (n == null) { n = new int[]{0}; count.put(k, n); meta.put(k, new String[]{title, artist}); }
            n[0]++;
        }
        if (count.isEmpty()) return 0;
        List<String> keys = new ArrayList<>(count.keySet());
        keys.sort((a, b) -> Integer.compare(count.get(b)[0], count.get(a)[0]));
        try {
            JSONArray arr = new JSONArray();
            for (int i = 0; i < Math.min(30, keys.size()); i++) {
                String[] m = meta.get(keys.get(i));
                arr.put(new JSONObject().put("t", m[0]).put("a", m[1]).put("n", count.get(keys.get(i))[0]));
            }
            JSONObject body = new JSONObject().put("key", key(p)).put("from", from).put("to", to).put("tracks", arr);
            HttpURLConnection h = (HttpURLConnection) new URL(URL_API).openConnection();
            h.setRequestMethod("POST");
            h.setDoOutput(true);
            h.setConnectTimeout(15000);
            h.setReadTimeout(20000);
            h.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            int code = h.getResponseCode();
            h.disconnect();
            if (code == 403) return -2;
            if (code != 200) return -1;
            if (!force) p.edit().putLong("week", from).apply();
            return arr.length();
        } catch (Exception e) {
            return -1;
        }
    }
}
