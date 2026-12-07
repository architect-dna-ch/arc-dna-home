package ch.architectdna.mirror;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Start screen, same app on both devices: phone = «Dieses Handy zeigen», tablet = «Handy hier anzeigen». */
public class MirrorActivity extends Activity {
    private static final int BG = 0xFF07090C, CARD = 0xFF10141A, INK = 0xFFE8EEF2, DIM = 0xFF93A1AD, CY = 0xFF3FE0D0;
    private final Handler h = new Handler(Looper.getMainLooper());
    private TextView status, accessBtn, dimBtn, autoBtn;
    private boolean autoRun;
    private EditText ip;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setBackgroundColor(BG);
        col.setPadding(dp(24), dp(48), dp(24), dp(24));
        TextView k = t(12, CY); k.setText("ARC MIRROR"); k.setLetterSpacing(.25f); k.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); col.addView(k);
        TextView h1 = t(30, INK); h1.setText("Handy aufs Tablet."); h1.setTypeface(Typeface.DEFAULT_BOLD); col.addView(h1);
        TextView sub = t(15, DIM); sub.setText("Die gleiche App auf beiden Geräten. Zuerst am Tablet starten, dann am Handy."); sub.setPadding(0, dp(8), 0, dp(20)); col.addView(sub);

        col.addView(big("🖥  Handy hier anzeigen  (Tablet)", 0xFF1C2A33, INK, v -> startActivity(new Intent(this, ViewActivity.class))), lp(14));
        col.addView(big("📱  Dieses Handy zeigen  (Handy)", CY, 0xFF04110F, v -> startPhone()), lp(14));

        accessBtn = big("", CARD, INK, v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        col.addView(accessBtn, lp(10));
        dimBtn = big("", CARD, INK, v -> startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName()))));
        col.addView(dimBtn, lp(10));

        ip = new EditText(this); ip.setHint("Tablet-Adresse (leer = automatisch suchen)"); ip.setTextColor(INK); ip.setHintTextColor(0xFF5B6874);
        ip.setSingleLine(true); ip.setText(getSharedPreferences("m", MODE_PRIVATE).getString("manual", ""));
        col.addView(ip, lp(10));
        status = t(15, DIM); status.setPadding(0, dp(16), 0, 0); col.addView(status);
        autoBtn = big("", CARD, INK, v -> {
            boolean on = !getSharedPreferences("m", MODE_PRIVATE).getBoolean("auto", false);
            getSharedPreferences("m", MODE_PRIVATE).edit().putBoolean("auto", on).apply();
            if (on) startForegroundService(new Intent(this, WatchService.class)); else stopService(new Intent(this, WatchService.class));
            paint();
        });
        col.addView(autoBtn, lp(10));
        TextView stop = big("Spiegeln stoppen", CARD, INK, v -> startService(new Intent(this, SendService.class).setAction("stop")));
        col.addView(stop, lp(16));
        setContentView(col);
        if (getSharedPreferences("m", MODE_PRIVATE).getBoolean("auto", false)) startForegroundService(new Intent(this, WatchService.class));
        if (getIntent().getBooleanExtra("auto", false) && !SendService.running) { autoRun = true; startPhone(); }
    }

    private final Runnable tick = new Runnable() { @Override public void run() { paint(); h.postDelayed(this, 700); } };
    @Override protected void onResume() { super.onResume(); h.post(tick); }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }

    private void paint() {
        boolean acc = ControlService.me != null;
        accessBtn.setText(acc ? "✓ Steuerung vom Tablet aktiv" : "Handy: Steuerung erlauben → Bedienungshilfen → ARC Mirror");
        dimBtn.setText(Settings.System.canWrite(this) ? "✓ «Dunkel» (🔅) erlaubt" : "Handy: «Dunkel» erlauben (Helligkeit auf 0)");
        status.setText(SendService.status.isEmpty() ? "" : SendService.status);
        autoBtn.setText(getSharedPreferences("m", MODE_PRIVATE).getBoolean("auto", false)
            ? "✓ Handy: automatisch per Kabel (einstecken = spiegeln + dunkel)" : "Handy: automatisch per Kabel einschalten");
    }

    private void startPhone() {
        getSharedPreferences("m", MODE_PRIVATE).edit().putString("manual", ip.getText().toString().trim()).apply();
        startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(), 7);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != 7) return;
        if (res != RESULT_OK || data == null) { SendService.say("Aufnahme nicht erlaubt"); return; }
        Intent i = new Intent(this, SendService.class).putExtra("code", res).putExtra("data", data).putExtra("ip", ip.getText().toString().trim())
            .putExtra("auto", autoRun);
        startForegroundService(i);
        SendService.say("Startet …");
        if (autoRun) { autoRun = false; moveTaskToBack(true); }
    }

    private TextView big(String s, int bg, int fg, android.view.View.OnClickListener l) {
        TextView v = t(17, fg); v.setText(s); v.setGravity(Gravity.CENTER); v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(dp(14), dp(16), dp(14), dp(16));
        GradientDrawable g = new GradientDrawable(); g.setColor(bg); g.setCornerRadius(dp(16)); v.setBackground(g);
        v.setOnClickListener(l); return v;
    }
    private LinearLayout.LayoutParams lp(int top) { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2); l.topMargin = dp(top); return l; }
    private TextView t(float sp, int c) { TextView v = new TextView(this); v.setTextSize(sp); v.setTextColor(c); return v; }
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
