package ch.architectdna.frei;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Random;

/**
 * ARC Frei. A craving is a wave: it rises, peaks and falls within minutes. One button starts 10 minutes
 * with one thing to do instead. Free days count up; a slip resets nothing but the counter — no shame.
 * Your own reasons stay on top. Everything stays in this app.
 */
public class FreiActivity extends Activity {

    private static final int BG = 0xFF0B110E, CARD = 0xFF142019, LINE = 0xFF22332A, INK = 0xFFEFF5F0, INK2 = 0xFFA3B5AA,
        INK3 = 0xFF6B7F72, GREEN = 0xFF2BB673, RED = 0xFFE5472F;
    private static final String[] INSTEAD = {
        "20 Liegestütze. Jetzt.", "Raus. 10 Minuten gehen, Handy in der Tasche.", "Kalt duschen.", "Schreib einem Freund irgendwas.",
        "Boxsack: 3 Runden à 1 Minute.", "Ein Glas Wasser, dann 10 tiefe Atemzüge.", "Zimmer verlassen. Küche, Balkon, Treppenhaus.",
        "Leg das Handy in einen anderen Raum.", "Schreib auf, was du gerade wirklich fühlst: allein? wütend? leer?"};
    private static final long WAVE_MS = 10 * 60_000L;
    private final Handler h = new Handler(Looper.getMainLooper());
    private SharedPreferences p;
    private LinearLayout col;
    private long waveEnd;
    private String task = "";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        p = getSharedPreferences("frei", MODE_PRIVATE);
        if (p.getLong("since", 0) == 0) p.edit().putLong("since", System.currentTimeMillis()).apply();
        ScrollView sv = new ScrollView(this); sv.setBackgroundColor(BG);
        col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(22), dp(28), dp(22), dp(40));
        sv.addView(col); setContentView(sv);
        render();
    }

    private final Runnable tick = new Runnable() { @Override public void run() { render(); if (SystemClock.elapsedRealtime() < waveEnd) h.postDelayed(this, 1000); } };

    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }
    @Override protected void onResume() { super.onResume(); if (SystemClock.elapsedRealtime() < waveEnd) h.post(tick); }

    private long days() { return (System.currentTimeMillis() - p.getLong("since", System.currentTimeMillis())) / 86_400_000L; }

    private void render() {
        col.removeAllViews();
        col.addView(mono("ARC FREI", GREEN, 12));
        long d = days();
        TextView big = text(String.valueOf(d), INK, 88, true);
        col.addView(big, lp(4));
        col.addView(mono(d == 1 ? "TAG FREI" : "TAGE FREI", INK3, 12), lp(0));
        int best = Math.max(p.getInt("best", 0), (int) d);
        if (best > p.getInt("best", 0)) p.edit().putInt("best", best).apply();
        col.addView(text("Rekord: " + best + " Tage · " + p.getInt("waves", 0) + " Wellen überstanden", INK2, 14, false), lp(8));

        String reasons = p.getString("reasons", "");
        if (!reasons.isEmpty()) {
            TextView r = text(reasons, INK, 17, true);
            r.setPadding(dp(16), dp(14), dp(16), dp(14));
            r.setBackground(box(CARD, GREEN, 14));
            col.addView(r, lp(22));
        }

        long left = waveEnd - SystemClock.elapsedRealtime();
        if (left > 0) {
            col.addView(mono("— DIE WELLE GEHT VORBEI", GREEN, 11), lp(28));
            TextView t = text(String.format(java.util.Locale.ROOT, "%d:%02d", left / 60000, (left / 1000) % 60), INK, 64, true);
            col.addView(t, lp(4));
            TextView todo = text(task, INK, 22, true);
            col.addView(todo, lp(8));
            col.addView(text("Das Verlangen steigt, erreicht die Spitze und fällt. Du musst nur durch die Welle durch.", INK2, 15, false), lp(10));
            TextView other = button("Etwas anderes", CARD, INK2);
            other.setOnClickListener(v -> { task = pick(); render(); });
            col.addView(other, lpH(dp(52), 14));
            TextView done = button("Geschafft ✓", GREEN, 0xFF0B110E);
            done.setOnClickListener(v -> finishWave());
            col.addView(done, lpH(dp(58), 10));
        } else {
            TextView sos = button("VERLANGEN GERADE", RED, 0xFFFFFFFF);
            sos.setTextSize(20);
            sos.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
                waveEnd = SystemClock.elapsedRealtime() + WAVE_MS; task = pick(); h.post(tick);
            });
            col.addView(sos, lpH(dp(84), 28));
            col.addView(text("Ein Tipp, 10 Minuten, eine Sache stattdessen.", INK3, 13, false), lp(8));
        }

        col.addView(mono("— DEINE GRÜNDE", INK3, 11), lp(30));
        final EditText in = new EditText(this);
        in.setText(reasons);
        in.setHint("Warum du frei sein willst. Z. B.: «Ich will echte Nähe, keine Leere danach.»");
        in.setTextColor(INK); in.setHintTextColor(INK3); in.setTextSize(15);
        in.setBackground(box(CARD, LINE, 12)); in.setPadding(dp(14), dp(12), dp(14), dp(12));
        in.setMinLines(2);
        in.setImeOptions(EditorInfo.IME_ACTION_DONE); in.setRawInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        in.setOnEditorActionListener((v, id, e) -> { p.edit().putString("reasons", in.getText().toString().trim()).apply(); render(); return true; });
        col.addView(in, lp(8));

        TextView slip = mono("Rückfall? Zähler neu starten, ohne Scham", INK3, 10);
        slip.setPadding(0, dp(14), 0, dp(14));
        slip.setOnClickListener(v -> {
            if (!"1".equals(slip.getTag())) { slip.setTag("1"); slip.setText("Sicher? Nochmals tippen. Ein Rückfall löscht nicht, was du gelernt hast."); return; }
            p.edit().putLong("since", System.currentTimeMillis()).apply(); render();
        });
        col.addView(slip, lp(24));
    }

    private void finishWave() {
        waveEnd = 0; h.removeCallbacks(tick);
        p.edit().putInt("waves", p.getInt("waves", 0) + 1).apply();
        col.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        render();
    }

    private String pick() { String n; do { n = INSTEAD[new Random().nextInt(INSTEAD.length)]; } while (n.equals(task)); return n; }

    private TextView button(String s, int fill, int ink) {
        TextView t = text(s, ink, 17, true); t.setGravity(Gravity.CENTER); t.setBackground(box(fill, fill == CARD ? LINE : fill, 30)); return t;
    }
    private TextView text(String s, int c, float sp, boolean bold) {
        TextView t = new TextView(this); t.setText(s); t.setTextColor(c); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(Typeface.create(bold ? "sans-serif-black" : "sans-serif", Typeface.NORMAL)); return t;
    }
    private TextView mono(String s, int c, float sp) { TextView t = text(s, c, sp, false); t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); t.setLetterSpacing(0.18f); return t; }
    private GradientDrawable box(int fill, int stroke, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(fill); g.setCornerRadius(dp(r)); g.setStroke(dp(1.5f), stroke); return g; }
    private LinearLayout.LayoutParams lp(int top) { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2); l.topMargin = dp(top); return l; }
    private LinearLayout.LayoutParams lpH(int h2, int top) { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, h2); l.topMargin = dp(top); return l; }
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
