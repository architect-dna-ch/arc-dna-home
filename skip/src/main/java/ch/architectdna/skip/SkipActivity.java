package ch.architectdna.skip;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** One screen: pick seconds, big START / STOP, the countdown to the next song. */
public class SkipActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());
    private TextView big, btn, info;
    private LinearLayout chips;
    private static final int RED = 0xFFE5472F, BG = 0xFF0E0E0D, INK = 0xFFF4F2EC, DIM = 0xFF6F6E69;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setBackgroundColor(BG);
        col.setPadding(dp(24), dp(24), dp(24), dp(24));
        big = t(120, INK); big.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL)); big.setGravity(Gravity.CENTER);
        col.addView(big);
        info = t(15, DIM); info.setGravity(Gravity.CENTER);
        col.addView(info);
        chips = new LinearLayout(this); chips.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2); cl.topMargin = dp(30);
        col.addView(chips, cl);
        btn = t(28, 0xFFFFFFFF); btn.setGravity(Gravity.CENTER); btn.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, dp(110)); bl.topMargin = dp(30);
        col.addView(btn, bl);
        btn.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);
            if (SkipService.running) startService(new Intent(this, SkipService.class).setAction("stop"));
            else startForegroundService(new Intent(this, SkipService.class).putExtra("s", SkipService.seconds));
            h.postDelayed(this::paint, 200);
        });
        setContentView(col);
        paint();
    }

    private final Runnable tick = new Runnable() { @Override public void run() { paint(); h.postDelayed(this, 250); } };
    @Override protected void onResume() { super.onResume(); h.post(tick); }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }

    private void paint() {
        boolean on = SkipService.running;
        if (on) {
            long left = Math.max(0, SkipService.nextAt - SystemClock.elapsedRealtime());
            big.setText(String.valueOf((left + 999) / 1000));
            info.setText("Song " + (SkipService.count + 1) + " · alle " + SkipService.seconds + " s");
        } else {
            big.setText(String.valueOf(SkipService.seconds));
            info.setText("Sekunden pro Song · Musik-App vorher starten");
        }
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(55)); g.setColor(on ? 0xFF2A2A28 : RED);
        btn.setBackground(g);
        btn.setText(on ? "STOPP" : "START");
        chips.removeAllViews();
        for (int s : new int[]{15, 20, 25, 30, 45, 60}) {
            TextView c = t(16, s == SkipService.seconds ? 0xFFFFFFFF : INK);
            c.setText(s + "s"); c.setGravity(Gravity.CENTER); c.setPadding(0, dp(12), 0, dp(12));
            GradientDrawable cg = new GradientDrawable(); cg.setCornerRadius(dp(22));
            cg.setColor(s == SkipService.seconds ? RED : 0xFF1C1C1A); c.setBackground(cg);
            c.setOnClickListener(v -> { SkipService.seconds = s; if (SkipService.running) startForegroundService(new Intent(this, SkipService.class).putExtra("s", s)); paint(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1f); p.setMargins(dp(3), 0, dp(3), 0);
            chips.addView(c, p);
        }
    }

    private TextView t(float sp, int c) { TextView v = new TextView(this); v.setTextSize(sp); v.setTextColor(c); return v; }
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
