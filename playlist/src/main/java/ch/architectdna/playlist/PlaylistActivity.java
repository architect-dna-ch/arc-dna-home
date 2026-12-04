package ch.architectdna.playlist;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * ARC Playlist: anger and pain in three phases — let it out (the bag), process it, come down.
 * Tap a song: it plays in YouTube Music. "▶ Nächster" plays the next one in the phase. Add your own.
 */
public class PlaylistActivity extends Activity {

    private static final int BG = 0xFF0E0E0D, CARD = 0xFF1A1A18, LINE = 0xFF2C2C2A, INK = 0xFFF2EFE8, INK2 = 0xFFA9A49A, INK3 = 0xFF6F6A63;
    private static final String YT = "com.google.android.apps.youtube.music";
    static final String[][] PHASES = {
        {"RAUSLASSEN", "Fürs Training. Nicht vor der Schule.", "E5472F"},
        {"VERARBEITEN", "Den Schmerz anhören, nicht wegdrücken.", "E0A532"},
        {"RUNTERKOMMEN", "Zum Schluss. Atmen.", "4C7DFF"},
    };
    static final String[][] DEFAULTS = {
        {"Eminem – Till I Collapse", "Kordhell – Murder In My Mind", "INTERWORLD – Metamorphosis", "Linkin Park – Faint", "Rage Against the Machine – Killing in the Name"},
        {"NF – Let You Down", "NF – The Search", "Linkin Park – Numb", "Linkin Park – In the End", "Eminem – Mockingbird", "XXXTENTACION – Jocelyn Flores", "Sezen Aksu – Gidiyorum"},
        {"Hans Zimmer – Time", "Ludovico Einaudi – Experience", "Max Richter – On the Nature of Daylight"},
    };
    private SharedPreferences p;
    private int phase;
    private LinearLayout col;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        p = getSharedPreferences("pl", MODE_PRIVATE);
        phase = p.getInt("phase", 0);
        ScrollView sv = new ScrollView(this); sv.setBackgroundColor(BG);
        col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(26), dp(20), dp(40));
        sv.addView(col);
        setContentView(sv);
        render();
    }

    private String[] songs(int ph) {
        String raw = p.getString("songs" + ph, null);
        if (raw == null) return DEFAULTS[ph];
        return raw.isEmpty() ? new String[0] : raw.split("\n");
    }

    private void saveSongs(int ph, String[] s) { p.edit().putString("songs" + ph, TextUtils.join("\n", s)).apply(); }

    private void render() {
        col.removeAllViews();
        int acc = 0xFF000000 | Integer.parseInt(PHASES[phase][2], 16);
        col.addView(mono("ARC PLAYLIST · WUT & SCHMERZ", INK3, 11));
        LinearLayout tabs = new LinearLayout(this);
        for (int i = 0; i < 3; i++) {
            final int k = i;
            int a = 0xFF000000 | Integer.parseInt(PHASES[i][2], 16);
            TextView t = text((i + 1) + "\n" + PHASES[i][0], i == phase ? 0xFFFFFFFF : INK2, 11, true);
            t.setGravity(Gravity.CENTER); t.setPadding(0, dp(12), 0, dp(12));
            t.setBackground(box(i == phase ? a : CARD, i == phase ? a : LINE, 14));
            t.setOnClickListener(v -> { phase = k; p.edit().putInt("phase", k).apply(); render(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f); if (i > 0) lp.leftMargin = dp(8);
            tabs.addView(t, lp);
        }
        col.addView(tabs, lp(14));
        col.addView(text(PHASES[phase][1], INK2, 15, false), lp(12));

        final String[] s = songs(phase);
        final int cur = Math.min(p.getInt("idx" + phase, -1), s.length - 1);
        TextView next = text(cur < 0 ? "▶  Phase starten" : "▶  Nächster Song", 0xFFFFFFFF, 20, true);
        next.setGravity(Gravity.CENTER);
        next.setBackground(box(acc, acc, 30));
        next.setOnClickListener(v -> { if (s.length == 0) return; play(phase, (cur + 1) % s.length); });
        col.addView(next, lpH(dp(64), 16));

        for (int i = 0; i < s.length; i++) {
            final int k = i;
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(14), dp(14), dp(10), dp(14));
            r.setBackground(box(i == cur ? 0xFF26221C : CARD, i == cur ? acc : LINE, 12));
            TextView n = text(i == cur ? "♪" : String.valueOf(i + 1), i == cur ? acc : INK3, 15, true);
            r.addView(n, new LinearLayout.LayoutParams(dp(30), -2));
            TextView t = text(s[i], INK, 16, i == cur);
            t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END);
            r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView x = text("✕", INK3, 15, false); x.setPadding(dp(12), 0, dp(4), 0);
            x.setOnClickListener(v -> {
                String[] out = new String[s.length - 1];
                for (int a = 0, b2 = 0; a < s.length; a++) if (a != k) out[b2++] = s[a];
                saveSongs(phase, out); render();
            });
            r.addView(x);
            r.setOnClickListener(v -> play(phase, k));
            col.addView(r, lp(8));
        }

        final EditText add = new EditText(this);
        add.setHint("+ Song hinzufügen (Künstler – Titel)");
        add.setTextColor(INK); add.setHintTextColor(INK3); add.setTextSize(15);
        add.setSingleLine(true); add.setImeOptions(EditorInfo.IME_ACTION_DONE);
        add.setBackground(box(CARD, LINE, 12)); add.setPadding(dp(14), dp(12), dp(14), dp(12));
        add.setOnEditorActionListener((v, id, e) -> {
            String t = add.getText().toString().trim();
            if (t.isEmpty()) return true;
            String[] out = new String[s.length + 1];
            System.arraycopy(s, 0, out, 0, s.length); out[s.length] = t;
            saveSongs(phase, out); render();
            return true;
        });
        col.addView(add, lp(14));
        TextView reset = mono("Standardliste wiederherstellen", INK3, 10);
        reset.setOnClickListener(v -> { p.edit().remove("songs" + phase).remove("idx" + phase).apply(); render(); });
        col.addView(reset, lp(18));
    }

    private void play(int ph, int i) {
        String[] s = songs(ph);
        if (i < 0 || i >= s.length) return;
        p.edit().putInt("idx" + ph, i).apply();
        String q = s[i].replace("–", " ").replace("-", " ");
        Intent in = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .putExtra(android.app.SearchManager.QUERY, q)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            .setPackage(YT).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(in); }
        catch (Exception e) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://music.youtube.com/search?q=" + android.net.Uri.encode(q))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (Exception e2) { Toast.makeText(this, "YouTube Music nicht gefunden", Toast.LENGTH_SHORT).show(); }
        }
        col.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        render();
    }

    private TextView text(String s, int c, float sp, boolean bold) {
        TextView t = new TextView(this); t.setText(s); t.setTextColor(c); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(Typeface.create(bold ? "sans-serif-black" : "sans-serif", Typeface.NORMAL)); return t;
    }
    private TextView mono(String s, int c, float sp) { TextView t = text(s, c, sp, false); t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); t.setLetterSpacing(0.18f); return t; }
    private GradientDrawable box(int fill, int stroke, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(fill); g.setCornerRadius(dp(r)); g.setStroke(dp(1.5f), stroke); return g; }
    private LinearLayout.LayoutParams lp(int top) { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2); l.topMargin = dp(top); return l; }
    private LinearLayout.LayoutParams lpH(int h, int top) { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, h); l.topMargin = dp(top); return l; }
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
