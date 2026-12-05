package ch.architectdna.strom;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** One screen: live charging speed, the 5-minute verdict, school hours, last checks. */
public class StromActivity extends Activity {
    private static final int BG = 0xFF0E0F11, CARD = 0xFF1A1B1E, INK = 0xFFF4F2EC, DIM = 0xFF7C7A74, Y = 0xFFF5C518, RED = 0xFFE5472F, OK = 0xFF2BB673;
    private final Handler h = new Handler(Looper.getMainLooper());
    private TextView big, sub, verdict, school, logV, toggle;
    private SharedPreferences p;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = getSharedPreferences("s", MODE_PRIVATE);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        if (p.getBoolean("on", true)) startForegroundService(new Intent(this, StromService.class));

        ScrollView sv = new ScrollView(this); sv.setBackgroundColor(BG);
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setPadding(dp(22), dp(40), dp(22), dp(30));
        sv.addView(col);
        TextView k = t(12, Y); k.setText("ARC STROM"); k.setLetterSpacing(.25f); k.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); col.addView(k);
        big = t(64, INK); big.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL)); col.addView(big);
        sub = t(15, DIM); col.addView(sub);
        verdict = t(17, INK); verdict.setPadding(dp(16), dp(14), dp(16), dp(14)); verdict.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(-1, -2); vl.topMargin = dp(20); col.addView(verdict, vl);

        TextView sh = t(12, DIM); sh.setText("SCHULE · DORT KEIN ALARM (MO–FR)"); sh.setLetterSpacing(.15f); sh.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2); sl.topMargin = dp(28); col.addView(sh, sl);
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.topMargin = dp(10); col.addView(row, rl);
        row.addView(chip("− von", v -> bump("from", -1)), w());
        row.addView(chip("+ von", v -> bump("from", 1)), w());
        row.addView(chip("− bis", v -> bump("to", -1)), w());
        row.addView(chip("+ bis", v -> bump("to", 1)), w());
        school = t(16, INK); school.setPadding(0, dp(10), 0, 0); col.addView(school);
        school.setOnClickListener(v -> { p.edit().putBoolean("school", !p.getBoolean("school", true)).apply(); paint(); });

        toggle = t(17, 0xFF000000); toggle.setGravity(Gravity.CENTER); toggle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, dp(56)); tl.topMargin = dp(24); col.addView(toggle, tl);
        toggle.setOnClickListener(v -> {
            boolean on = !p.getBoolean("on", true); p.edit().putBoolean("on", on).apply();
            if (on) startForegroundService(new Intent(this, StromService.class)); else stopService(new Intent(this, StromService.class));
            paint();
        });

        TextView lh = t(12, DIM); lh.setText("LETZTE CHECKS"); lh.setLetterSpacing(.15f); lh.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2); ll.topMargin = dp(28); col.addView(lh, ll);
        logV = t(14, INK); logV.setTypeface(Typeface.MONOSPACE); logV.setLineSpacing(0, 1.35f); logV.setPadding(0, dp(8), 0, 0); col.addView(logV);
        setContentView(sv);
    }

    private final Runnable tick = new Runnable() { @Override public void run() { paint(); h.postDelayed(this, 2000); } };
    @Override protected void onResume() { super.onResume(); h.post(tick); }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }

    private void bump(String key, int d) {
        int from = p.getInt("from", 8), to = p.getInt("to", 16);
        if (key.equals("from")) from = Math.max(0, Math.min(to - 1, from + d)); else to = Math.max(from + 1, Math.min(24, to + d));
        p.edit().putInt("from", from).putInt("to", to).apply(); paint();
    }

    private void paint() {
        int lvl = StromService.level(this), ma = StromService.currentMa(this);
        boolean ch = StromService.isCharging(this);
        big.setText(lvl + " %");
        sub.setText(ch ? "Lädt · " + (ma > 0 ? ma + " mA" : "Strom unbekannt") : "Nicht eingesteckt");
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(14));
        if (ch && StromService.charging && StromService.startLevel >= 0) {
            long left = Math.max(0, StromService.CHECK_MS - (SystemClock.elapsedRealtime() - StromService.since));
            int gain = lvl - StromService.startLevel;
            if (left > 0) { verdict.setText("Misst … noch " + (left / 60000) + ":" + String.format(Locale.ROOT, "%02d", (left / 1000) % 60) + " · bisher +" + gain + " %"); g.setColor(CARD); verdict.setTextColor(INK); }
            else { boolean slow = gain < 2 && StromService.startLevel < 90; verdict.setText(slow ? "⚡ Zu langsam: +" + gain + " % in 5 Min. Kabel/Stecker wechseln." : "✓ Lädt gut: +" + gain + " % in " + ((SystemClock.elapsedRealtime() - StromService.since) / 60000) + " Min"); g.setColor(slow ? RED : OK); verdict.setTextColor(0xFFFFFFFF); }
        } else if (ch) { verdict.setText(ma > 0 ? (ma < 500 ? "Wenig Strom: " + ma + " mA" : "Strom fliesst: " + ma + " mA") : "Lädt"); g.setColor(CARD); verdict.setTextColor(INK); }
        else { verdict.setText("Einstecken – nach 5 Minuten weisst du, ob's reicht."); g.setColor(CARD); verdict.setTextColor(DIM); }
        verdict.setBackground(g);
        boolean sOn = p.getBoolean("school", true);
        school.setText(sOn ? "Schule " + p.getInt("from", 8) + ":00–" + p.getInt("to", 16) + ":00" + (StromService.inSchool(this) ? " · jetzt (still)" : "") + "   [antippen = aus]"
            : "Schulzeit aus · warnt immer   [antippen = an]");
        boolean on = p.getBoolean("on", true);
        GradientDrawable tg = new GradientDrawable(); tg.setCornerRadius(dp(28)); tg.setColor(on ? 0xFF2A2B2E : Y); toggle.setBackground(tg);
        toggle.setTextColor(on ? INK : 0xFF000000);
        toggle.setText(on ? "Wacht · ausschalten" : "Einschalten");
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat f = new SimpleDateFormat("EE dd.MM HH:mm", Locale.GERMAN);
        for (String l : p.getString("log", "").split("\n")) {
            String[] a = l.split("\\|"); if (a.length < 6) continue;
            int gain = Integer.parseInt(a[2]) - Integer.parseInt(a[1]);
            sb.append(f.format(new Date(Long.parseLong(a[0])))).append("  ").append(gain >= 0 ? "+" : "").append(gain).append("%")
              .append(a[3].equals("0") ? "" : "  " + a[3] + "mA").append(a[4].equals("1") ? (a[5].equals("1") ? "  langsam (Schule)" : "  ⚡ LANGSAM") : "  ok").append('\n');
        }
        logV.setText(sb.length() > 0 ? sb.toString() : "Noch keine. Einstecken, 5 Minuten warten.");
    }

    private TextView chip(String s, android.view.View.OnClickListener l) {
        TextView c = t(14, INK); c.setText(s); c.setGravity(Gravity.CENTER); c.setPadding(0, dp(10), 0, dp(10));
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(20)); g.setColor(CARD); c.setBackground(g); c.setOnClickListener(l); return c;
    }
    private LinearLayout.LayoutParams w() { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1f); l.setMargins(dp(3), 0, dp(3), 0); return l; }
    private TextView t(float sp, int c) { TextView v = new TextView(this); v.setTextSize(sp); v.setTextColor(c); return v; }
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
