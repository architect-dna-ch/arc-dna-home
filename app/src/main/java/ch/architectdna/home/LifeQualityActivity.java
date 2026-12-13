package ch.architectdna.home;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * ARC Life Quality: one question, two opinions. Type it once on a calm overlay; it opens Claude on the
 * left and Gemini on the right (split screen) with your text already in both. With ARC's accessibility
 * helper on, both are sent for you too.
 */
public class LifeQualityActivity extends Activity {
    static final String CLAUDE = "com.anthropic.claude";
    static final String[] GEMINI = {"com.google.android.apps.bard", "com.google.android.googlequicksearchbox"};
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final Pattern SEND = Pattern.compile("(?i)^(send|send message|senden|nachricht senden|absenden|submit|envoyer|prompt senden)$");

    private SharedPreferences prefs;
    private EditText input;
    private LinearLayout recent;
    private TextView autoChip;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("lifequality", MODE_PRIVATE);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        boolean night = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
            == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        int card = night ? 0xFF1C1C1A : 0xFFFAFAF8, ink = night ? 0xFFEDEDE8 : 0xFF1A1A1A, ink2 = night ? 0xFFA5A5A0 : 0xFF5A5A58,
            line = night ? 0xFF2C2C2A : 0xFFE0E0D8, rust = night ? 0xFFD9472F : 0xFFB5271E;

        // a soft dimmed backdrop; tap outside the card to leave
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0x99000000);
        root.setOnClickListener(v -> finish());

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(20), dp(22), dp(18));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(card);
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), line);
        box.setBackground(bg);
        box.setElevation(dp(16));
        box.setClickable(true);

        LinearLayout labelRow = new LinearLayout(this);
        labelRow.setGravity(Gravity.CENTER_VERTICAL);
        View dash = new View(this);
        dash.setBackgroundColor(rust);
        labelRow.addView(dash, new LinearLayout.LayoutParams(dp(22), dp(2)));
        TextView label = mono(10, ink2);
        label.setText(L.t("EINE FRAGE · ZWEI MEINUNGEN"));
        label.setLetterSpacing(0.22f);
        label.setPadding(dp(10), 0, 0, 0);
        labelRow.addView(label);
        box.addView(labelRow);

        TextView title = new TextView(this);
        title.setText("ARC Life Quality");
        title.setTextColor(ink);
        title.setTextSize(28);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setLetterSpacing(-0.04f);
        title.setPadding(0, dp(4), 0, dp(2));
        box.addView(title);
        TextView sub = new TextView(this);
        sub.setText(L.t("Claude links, Gemini rechts – dein Text in beiden."));
        sub.setTextColor(ink2);
        sub.setTextSize(14);
        box.addView(sub);

        input = new EditText(this);
        input.setHint(L.t("Was beschäftigt dich?"));
        input.setTextColor(ink);
        input.setHintTextColor(ink2);
        input.setTextSize(18);
        input.setMinLines(4);
        input.setMaxLines(9);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable ib = new GradientDrawable();
        ib.setColor(night ? 0xFF141413 : 0xFFFFFFFF);
        ib.setCornerRadius(dp(14));
        ib.setStroke(dp(1), line);
        input.setBackground(ib);
        input.setText(prefs.getString("draft", ""));
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(-1, -2);
        il.setMargins(0, dp(16), 0, dp(12));
        box.addView(input, il);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        autoChip = mono(12, ink);
        autoChip.setPadding(dp(14), dp(10), dp(14), dp(10));
        autoChip.setOnClickListener(v -> {
            prefs.edit().putBoolean("autoSend", !prefs.getBoolean("autoSend", true)).apply();
            paintAuto(line, rust, ink);
        });
        paintAuto(line, rust, ink);
        row.addView(autoChip);
        row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView go = new TextView(this);
        go.setText(L.t("⇄  FRAGEN"));
        go.setTextColor(Color.WHITE);
        go.setTextSize(15);
        go.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        go.setPadding(dp(22), dp(13), dp(22), dp(13));
        GradientDrawable gb = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFFD39A5C, 0xFFB0793F, 0xFF7C5228});
        gb.setCornerRadius(dp(26));
        go.setBackground(gb);
        go.setOnClickListener(v -> ask(input.getText().toString().trim()));
        row.addView(go);
        box.addView(row);

        TextView rl = mono(10, ink2);
        rl.setText(L.t("ZULETZT"));
        rl.setLetterSpacing(0.22f);
        rl.setPadding(0, dp(18), 0, dp(6));
        box.addView(rl);
        recent = new LinearLayout(this);
        recent.setOrientation(LinearLayout.VERTICAL);
        ScrollView rs = new ScrollView(this);
        rs.addView(recent);
        box.addView(rs, new LinearLayout.LayoutParams(-1, dp(150)));
        fillRecent(ink, line);

        int w = Math.min(getResources().getDisplayMetrics().widthPixels - dp(32), dp(640));
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(w, -2, Gravity.CENTER);
        root.addView(box, bl);
        setContentView(root);
        input.requestFocus();
        input.postDelayed(() -> {
            InputMethodManager im = getSystemService(InputMethodManager.class);
            if (im != null) im.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        }, 250);
    }

    @Override protected void onPause() {
        super.onPause();
        if (input != null) prefs.edit().putString("draft", input.getText().toString()).apply();
    }

    private void paintAuto(int line, int rust, int ink) {
        boolean on = prefs.getBoolean("autoSend", true);
        autoChip.setText(on ? L.t("⏎ AUTO-SENDEN: AN") : L.t("⏎ AUTO-SENDEN: AUS"));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(18));
        g.setColor(on ? rust : 0);
        g.setStroke(dp(1), on ? rust : line);
        autoChip.setBackground(g);
        autoChip.setTextColor(on ? Color.WHITE : ink);
    }

    private void fillRecent(int ink, int line) {
        recent.removeAllViews();
        JSONArray a = history();
        for (int i = 0; i < a.length(); i++) {
            String q = a.optString(i);
            TextView t = new TextView(this);
            t.setText(q);
            t.setTextColor(ink);
            t.setTextSize(14);
            t.setMaxLines(2);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setPadding(0, dp(8), 0, dp(8));
            t.setOnClickListener(v -> { input.setText(q); input.setSelection(q.length()); });
            recent.addView(t);
            View d = new View(this);
            d.setBackgroundColor(line);
            recent.addView(d, new LinearLayout.LayoutParams(-1, 1));
        }
    }

    private JSONArray history() {
        try { return new JSONArray(prefs.getString("history", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private void remember(String q) {
        JSONArray a = history(), out = new JSONArray();
        out.put(q);
        for (int i = 0; i < a.length() && out.length() < 12; i++) if (!q.equals(a.optString(i))) out.put(a.optString(i));
        prefs.edit().putString("history", out.toString()).apply();
    }

    /* ---------- the hand-off ---------- */

    private void ask(String q) {
        if (q.isEmpty()) { Toast.makeText(this, L.t("Erst etwas schreiben"), Toast.LENGTH_SHORT).show(); return; }
        remember(q);
        prefs.edit().putString("draft", "").apply();
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("ARC Life Quality", q));   // in case an app ignores the hand-over
        String gem = installed(GEMINI);
        boolean hasClaude = installed(new String[]{CLAUDE}) != null;
        if (gem == null && !hasClaude) { Toast.makeText(this, L.t("Weder Claude noch Gemini installiert"), Toast.LENGTH_LONG).show(); return; }
        // Gemini beside us first (split screen), then Claude takes our half: Claude left · Gemini right.
        if (gem != null) {
            Intent g = handOver(gem, q);
            g.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            try { startActivity(g); } catch (RuntimeException e) { Toast.makeText(this, "Gemini: " + e.getMessage(), Toast.LENGTH_SHORT).show(); }
        }
        H.postDelayed(() -> {
            if (hasClaude) {
                Intent c = handOver(CLAUDE, q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { startActivity(c); } catch (RuntimeException e) { Toast.makeText(this, "Claude: " + e.getMessage(), Toast.LENGTH_SHORT).show(); }
            }
            if (prefs.getBoolean("autoSend", true)) autoSend(q, gem);
            finish();
        }, gem != null ? 900 : 0);
    }

    /** The app's own share target with the text filled in; else just open the app (text is on the clipboard). */
    private Intent handOver(String pkg, String q) {
        Intent s = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, q).setPackage(pkg);
        if (!getPackageManager().queryIntentActivities(s, 0).isEmpty()) return s;
        Intent l = getPackageManager().getLaunchIntentForPackage(pkg);
        Toast.makeText(this, L.t("Text kopiert – in der App einfügen"), Toast.LENGTH_SHORT).show();
        return l != null ? l : s;
    }

    private String installed(String[] pkgs) {
        for (String p : pkgs) {
            try { getPackageManager().getPackageInfo(p, 0); return p; } catch (PackageManager.NameNotFoundException ignored) { }
        }
        return null;
    }

    /* ---------- ⏎ press "send" in both apps (needs ARC's accessibility helper) ---------- */

    private void autoSend(String q, String gem) {
        if (ScrollAssistService.instance == null) {
            Toast.makeText(getApplicationContext(), L.t("Auto-Senden braucht die ARC-Bedienungshilfe – Text steht bereit, nur noch senden"), Toast.LENGTH_LONG).show();
            return;
        }
        List<String> pkgs = new ArrayList<>();
        if (installed(new String[]{CLAUDE}) != null) pkgs.add(CLAUDE);
        if (gem != null) pkgs.add(gem);
        tryPress(pkgs, 0);
    }

    private static void tryPress(List<String> pkgs, int round) {
        H.postDelayed(() -> {
            ScrollAssistService s = ScrollAssistService.instance;
            if (s == null) return;
            List<String> left = new ArrayList<>();
            for (String p : pkgs) if (!press(s, p)) left.add(p);
            if (!left.isEmpty() && round < 7) tryPress(left, round + 1);
        }, 1200);
    }

    private static boolean press(ScrollAssistService s, String pkg) {
        try {
            for (AccessibilityWindowInfo w : s.getWindows()) {
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null || root.getPackageName() == null || !pkg.contentEquals(root.getPackageName())) continue;
                ArrayDeque<AccessibilityNodeInfo> q = new ArrayDeque<>();
                q.add(root);
                int seen = 0;
                while (!q.isEmpty() && seen++ < 1500) {
                    AccessibilityNodeInfo n = q.poll();
                    CharSequence d = n.getContentDescription(), t = n.getText();
                    String label = d != null ? d.toString().trim() : t != null ? t.toString().trim() : "";
                    if (!label.isEmpty() && SEND.matcher(label).matches() && n.isEnabled()) {
                        AccessibilityNodeInfo c = n;
                        while (c != null && !c.isClickable()) c = c.getParent();
                        if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
                    }
                    for (int i = 0; i < n.getChildCount(); i++) { AccessibilityNodeInfo ch = n.getChild(i); if (ch != null) q.add(ch); }
                }
            }
        } catch (RuntimeException ignored) { }
        return false;
    }

    private TextView mono(int sp, int col) {
        TextView t = new TextView(this);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(sp);
        t.setTextColor(col);
        return t;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
