package ch.architectdna.ninety;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * OPERATION 90 — one mission, like in a film.
 * Three promises a day (body, head, basics); one person helped per week; milestones at day 30, 60, 90.
 * Every kept promise is proof: I can rely on myself.
 */
public class MissionActivity extends Activity {

    private static final int BG = 0xFF0B0B0C, CARD = 0xFF161617, LINE = 0xFF2A2A2C, INK = 0xFFF2EFE8, INK2 = 0xFFA9A49A,
        INK3 = 0xFF6F6A63, RED = 0xFFE5472F, GREEN = 0xFF2BB673;
    private Mission m;
    private LinearLayout col;
    private boolean armedReset;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        m = new Mission(this);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(22), dp(28), dp(22), dp(48));
        sv.addView(col);
        setContentView(sv);
        Reminder.schedule(this);
    }

    @Override protected void onResume() { super.onResume(); render(); }

    private void render() {
        col.removeAllViews();
        if (!m.started()) { briefing(); return; }
        if (m.finished()) { finale(); return; }

        TextView op = mono("OPERATION 90", RED, 12);
        op.setOnLongClickListener(v -> { resetFlow(); return true; });
        col.addView(op);
        int d = m.day();
        TextView day = text("TAG " + d, INK, 64, true);
        day.setLetterSpacing(-0.03f);
        col.addView(day, lp(-1, -2, 6));
        col.addView(mono("VON 90 · NOCH " + (Mission.DAYS - d) + " TAGE", INK3, 11), lp(-1, -2, 0));
        Grid g = new Grid();
        col.addView(g, lp(-1, dp(104), 18));

        if (m.twoMissed()) {
            TextView w = text("Zwei Tage in Folge verpasst. Nie ein drittes Mal. Heute zählt.", 0xFFFFFFFF, 15, true);
            w.setPadding(dp(16), dp(14), dp(16), dp(14));
            w.setBackground(box(RED, RED, 14));
            col.addView(w, lp(-1, -2, 18));
        }

        col.addView(mono("— BEFEHLE FÜR HEUTE", INK3, 11), lp(-1, -2, 26));
        for (int i = 0; i < 3; i++) col.addView(order(i), lp(-1, -2, 10));
        int kept = m.doneToday();
        TextView st = text(kept == 3 ? "Alle drei gehalten. Du kannst dich auf dich verlassen." : kept + " von 3 gehalten.", kept == 3 ? GREEN : INK2, 15, kept == 3);
        col.addView(st, lp(-1, -2, 12));

        LinearLayout stats = new LinearLayout(this);
        stats.addView(stat(String.valueOf(m.streak()), "TAGE AM STÜCK"), new LinearLayout.LayoutParams(0, -2, 1f));
        stats.addView(gap()); stats.addView(stat(String.valueOf(m.perfectDays()), "PERFEKTE TAGE"), new LinearLayout.LayoutParams(0, -2, 1f));
        stats.addView(gap()); stats.addView(stat(String.valueOf(m.totalKept()), "VERSPRECHEN"), new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(stats, lp(-1, -2, 22));

        weekly();
        milestones();
    }

    /* ---------------- briefing ---------------- */

    private void briefing() {
        col.setGravity(Gravity.CENTER_VERTICAL);
        col.addView(mono("— MISSION BRIEFING", RED, 12));
        TextView h = text("OPERATION\n90", INK, 58, true);
        h.setLetterSpacing(-0.03f); h.setLineSpacing(0, 0.9f);
        col.addView(h, lp(-1, -2, 10));
        col.addView(text("In 90 Tagen bist du ein Mann, der sein Wort an sich selbst hält – und der jemand anderen aus dem Dreck gezogen hat.", INK2, 17, false), lp(-1, -2, 18));
        String[] lines = {"Jeden Tag: drei Versprechen. Körper, Kopf, Basis.",
            "Jede Woche: einer Person helfen.",
            "Nie zweimal hintereinander verpassen.",
            "Tag 30 · Tag 60 · Tag 90."};
        for (String l : lines) {
            TextView t = text("▸  " + l, INK, 16, false);
            col.addView(t, lp(-1, -2, 10));
        }
        TextView go = text("MISSION STARTEN", 0xFFFFFFFF, 20, true);
        go.setGravity(Gravity.CENTER);
        go.setBackground(box(RED, RED, 34));
        go.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.CONFIRM); m.start(); col.setGravity(Gravity.NO_GRAVITY); render(); });
        col.addView(go, lp(-1, dp(68), 34));
        col.addView(mono("Tag 1 ist heute.", INK3, 11), lp(-1, -2, 10));
    }

    /* ---------------- today's orders ---------------- */

    private View order(final int i) {
        final boolean on = m.done(i);
        LinearLayout c = new LinearLayout(this);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        c.setBackground(box(on ? 0xFF13251C : CARD, on ? GREEN : LINE, 16));
        TextView mark = text(on ? "✓" : String.valueOf(i + 1), on ? GREEN : INK3, 26, true);
        mark.setGravity(Gravity.CENTER);
        c.addView(mark, new LinearLayout.LayoutParams(dp(40), -2));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(12), 0, 0, 0);
        t.addView(mono(Mission.PROMISES[i][0], on ? GREEN : RED, 10));
        TextView a = text(Mission.PROMISES[i][1], on ? INK2 : INK, 18, true);
        t.addView(a);
        t.addView(text(Mission.PROMISES[i][2], INK3, 13, false));
        c.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        c.setOnClickListener(v -> {
            v.performHapticFeedback(on ? HapticFeedbackConstants.VIRTUAL_KEY : HapticFeedbackConstants.CONFIRM);
            m.toggle(i);
            render();
        });
        return c;
    }

    /* ---------------- weekly: one person ---------------- */

    private void weekly() {
        col.addView(mono("— WOCHE " + m.week() + " · EINER PERSON HELFEN", INK3, 11), lp(-1, -2, 30));
        List<String[]> h = m.helped();
        boolean thisWeek = h.size() >= m.week();
        TextView s = text(thisWeek ? "Erledigt diese Woche. Du bist einer der starken Menschen." : "Erklär jemandem etwas, hilf bei einer Bewerbung, zeig jemandem ARC Stark.", thisWeek ? GREEN : INK2, 15, thisWeek);
        col.addView(s, lp(-1, -2, 8));
        final EditText in = new EditText(this);
        in.setHint("Wem hast du geholfen? Womit?");
        in.setTextColor(INK); in.setHintTextColor(INK3); in.setTextSize(16);
        in.setSingleLine(true); in.setImeOptions(EditorInfo.IME_ACTION_DONE);
        in.setBackground(box(CARD, LINE, 12));
        in.setPadding(dp(14), dp(12), dp(14), dp(12));
        in.setOnEditorActionListener((v, id, e) -> {
            String txt = in.getText().toString().trim();
            if (!txt.isEmpty()) {
                m.addHelped(txt);
                try { getSystemService(InputMethodManager.class).hideSoftInputFromWindow(in.getWindowToken(), 0); } catch (Exception ignored) { }
                in.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
                render();
            }
            return true;
        });
        col.addView(in, lp(-1, -2, 10));
        for (int i = 0; i < Math.min(5, h.size()); i++) {
            TextView r = text(h.get(i)[0] + "  ·  " + h.get(i)[1], INK2, 14, false);
            r.setSingleLine(true); r.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(r, lp(-1, -2, 8));
        }
        if (h.size() > 0) col.addView(mono(h.size() + (h.size() == 1 ? " MENSCH" : " MENSCHEN") + " GEHOLFEN", GREEN, 11), lp(-1, -2, 10));
    }

    /* ---------------- milestones ---------------- */

    private void milestones() {
        col.addView(mono("— MEILENSTEINE", INK3, 11), lp(-1, -2, 30));
        String[][] ms = {
            {"30", "Kein Versprechen zweimal hintereinander verpasst."},
            {"60", "Ein Vorstellungsgespräch bei einer Bank oder Versicherung."},
            {"90", "Job oder Praktikum. Stärker im Körper. 12 Menschen geholfen."},
        };
        for (String[] x : ms) {
            int at = Integer.parseInt(x[0]);
            boolean reached = m.day() >= at;
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(14), dp(12), dp(14), dp(12));
            r.setBackground(box(CARD, reached ? GREEN : LINE, 12));
            TextView n = text("TAG " + x[0], reached ? GREEN : RED, 14, true);
            n.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            r.addView(n, new LinearLayout.LayoutParams(dp(80), -2));
            r.addView(text(x[1], reached ? INK2 : INK, 14, false), new LinearLayout.LayoutParams(0, -2, 1f));
            col.addView(r, lp(-1, -2, 8));
        }
        col.addView(mono("Lang auf «OPERATION 90» drücken = neu starten", INK3, 9), lp(-1, -2, 28));
    }

    /* ---------------- finale ---------------- */

    private void finale() {
        col.addView(mono("— MISSION ERFÜLLT", GREEN, 12));
        TextView h = text("90 TAGE.", INK, 64, true);
        col.addView(h, lp(-1, -2, 8));
        col.addView(text(m.totalKept() + " Versprechen gehalten · " + m.perfectDays() + " perfekte Tage · "
            + m.helped().size() + " Menschen geholfen.", INK2, 17, false), lp(-1, -2, 14));
        col.addView(text("Du bist vom Boden aufgestanden. Hast dein Wort gehalten. Hast anderen die Hand gereicht. Niemand hat dir das geschenkt. Du hast es gebaut.", INK, 19, true), lp(-1, -2, 22));
        TextView again = text("NÄCHSTE MISSION", 0xFFFFFFFF, 18, true);
        again.setGravity(Gravity.CENTER);
        again.setBackground(box(RED, RED, 32));
        again.setOnClickListener(v -> { m.reset(); render(); });
        col.addView(again, lp(-1, dp(62), 30));
    }

    private void resetFlow() {
        if (!armedReset) {
            armedReset = true;
            android.widget.Toast.makeText(this, "Nochmals lang drücken = Mission neu starten", android.widget.Toast.LENGTH_SHORT).show();
            col.postDelayed(() -> armedReset = false, 4000);
            return;
        }
        armedReset = false;
        m.reset();
        render();
    }

    /* ---------------- the 90-day grid ---------------- */

    private final class Grid extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Grid() { super(MissionActivity.this); }
        @Override protected void onDraw(Canvas c) {
            int cols = 15, rows = 6;
            float gap = dp(4), w = (getWidth() - gap * (cols - 1)) / cols, h = (getHeight() - gap * (rows - 1)) / rows, r = dp(3);
            int today = m.day();
            for (int i = 0; i < Mission.DAYS; i++) {
                int n = i + 1, k = n <= today ? m.keptOn(n) : -1;
                p.setStyle(Paint.Style.FILL);
                p.setColor(k < 0 ? 0xFF1A1A1B : k == 3 ? GREEN : k == 0 ? (n < today ? 0xFF3A1A16 : 0xFF2A2A2C) : 0xFF7A3A2A);
                float x = (i % cols) * (w + gap), y = (i / cols) * (h + gap);
                c.drawRoundRect(x, y, x + w, y + h, r, r, p);
                if (n == today) {
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setColor(INK);
                    c.drawRoundRect(x, y, x + w, y + h, r, r, p);
                }
            }
        }
    }

    /* ---------------- helpers ---------------- */

    private View stat(String n, String l) {
        LinearLayout s = new LinearLayout(this);
        s.setOrientation(LinearLayout.VERTICAL);
        s.setGravity(Gravity.CENTER);
        s.setPadding(dp(6), dp(14), dp(6), dp(12));
        s.setBackground(box(CARD, LINE, 12));
        TextView a = text(n, INK, 28, true); a.setGravity(Gravity.CENTER); s.addView(a);
        TextView b = mono(l, INK3, 9); b.setGravity(Gravity.CENTER); s.addView(b);
        return s;
    }

    private View gap() { View v = new View(this); v.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1)); return v; }

    private TextView text(String s, int c, float sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextColor(c); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(Typeface.create(bold ? "sans-serif-black" : "sans-serif", Typeface.NORMAL));
        return t;
    }

    private TextView mono(String s, int c, float sp) {
        TextView t = text(s, c, sp, false);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        t.setLetterSpacing(0.2f);
        return t;
    }

    private GradientDrawable box(int fill, int stroke, int r) {
        GradientDrawable g = new GradientDrawable(); g.setColor(fill); g.setCornerRadius(dp(r)); g.setStroke(dp(1.5f), stroke); return g;
    }

    private LinearLayout.LayoutParams lp(int w, int h, int top) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h); p.topMargin = dp(top); return p; }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
