package ch.architectdna.steer;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;

/**
 * ARC Steer — "Step out of your thoughts. Let your brain steer the wheel."
 *
 * One button for the moment the head spins. A short, body-first sequence takes the wheel back:
 *   1 name it      — "that's a thought, not the truth"
 *   2 breathe      — three slow breaths, longer out than in
 *   3 senses       — three things you see, two you hear, one you feel
 *   4 move         — one small physical action
 *   5 next step    — the smallest thing you can do now
 * Everything stays on the phone (SharedPreferences). No account, no network, no permissions but vibration.
 */
public class SteerActivity extends Activity {

    private final Handler main = new Handler(Looper.getMainLooper());
    private final boolean de = Locale.getDefault().getLanguage().equals("de");
    private int bg = 0xFF0E0E0D, card = 0xFF1A1A18, ink = 0xFFF4F2EC, ink2 = 0xFFA5A5A0, ink3 = 0xFF6F6E69,
        line = 0xFF2C2C2A, red = 0xFFE5472F, green = 0xFF2BD96B;
    private FrameLayout root;
    private SharedPreferences prefs;
    private int step;
    private String move;

    private String t(String en, String deText) { return de ? deText : en; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("steer", MODE_PRIVATE);
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        root = new FrameLayout(this);
        root.setBackgroundColor(bg);
        root.setFitsSystemWindows(true);
        setContentView(root);
        if (getIntent() != null && getIntent().getBooleanExtra("go", false)) start(); else home();
    }

    @Override
    protected void onNewIntent(android.content.Intent i) {
        super.onNewIntent(i);
        if (i.getBooleanExtra("go", false)) start();
    }

    @Override
    public void onBackPressed() {
        if (step > 0) { main.removeCallbacksAndMessages(null); home(); }
        else super.onBackPressed();
    }

    /* ---------------- home ---------------- */

    private void home() {
        step = 0;
        main.removeCallbacksAndMessages(null);
        LinearLayout col = page();
        col.addView(label("ARC STEER"));

        TextView h = text(t("Step out.", "Raus aus\ndem Kopf."), 54, ink, true);
        h.setLetterSpacing(-0.04f);
        h.setLineSpacing(0, 0.9f);
        col.addView(h, lp(-1, -2, 28));
        TextView s = text(t("Let your brain steer the wheel.", "Lass dein Gehirn ans Steuer."), 19, ink2, false);
        col.addView(s, lp(-1, -2, 10));

        TextView go = button(t("STEP OUT  →", "RAUSSTEIGEN  →"), red, 0xFFFFFFFF);
        go.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        go.setOnClickListener(v -> start());
        col.addView(go, lp(-1, dp(92), 40));
        TextView when = text(t("When your head spins, loops or won't shut up. 90 seconds.",
            "Wenn der Kopf kreist, grübelt oder nicht still ist. 90 Sekunden."), 14, ink3, false);
        when.setGravity(Gravity.CENTER);
        col.addView(when, lp(-1, -2, 12));

        // stats
        LinearLayout stats = new LinearLayout(this);
        stats.addView(stat(String.valueOf(today()), t("TODAY", "HEUTE")), new LinearLayout.LayoutParams(0, -2, 1f));
        stats.addView(gap(10));
        stats.addView(stat(String.valueOf(streak()), t("DAYS IN A ROW", "TAGE AM STÜCK")), new LinearLayout.LayoutParams(0, -2, 1f));
        stats.addView(gap(10));
        stats.addView(stat(String.valueOf(prefs.getInt("total", 0)), t("TOTAL", "INSGESAMT")), new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(stats, lp(-1, -2, 40));

        String steps = prefs.getString("steps", "");
        if (!steps.isEmpty()) {
            col.addView(label(t("YOUR LAST NEXT STEPS", "DEINE LETZTEN NÄCHSTEN SCHRITTE")), lp(-1, -2, 34));
            for (String l : steps.split("\n", 6)) {
                if (l.isEmpty()) continue;
                int tab = l.indexOf('\t');
                TextView r = text(tab > 0 ? l.substring(tab + 1) : l, 16, ink, false);
                r.setPadding(0, dp(12), 0, dp(12));
                col.addView(r);
                if (tab > 0) {
                    TextView d = text(l.substring(0, tab), 11, ink3, false);
                    d.setTypeface(Typeface.MONOSPACE);
                    col.addView(d);
                }
                View sep = new View(this);
                sep.setBackgroundColor(line);
                col.addView(sep, lp(-1, 1, 10));
            }
        }
        TextView help = text(t("If thoughts turn to ending your life: call your local emergency number. Switzerland: 143 (talk, 24/7) · 144 (emergency).",
            "Wenn Gedanken ans Sterben gehen: Hilfe holen. Schweiz: 143 (Die Dargebotene Hand, 24/7) · 144 (Notfall)."), 12, ink3, false);
        col.addView(help, lp(-1, -2, 40));
        TextView stark = button(t("Violence in your family? → ARC Stark", "Gewalt in der Familie? → ARC Stark"), card, ink);
        stark.setOnClickListener(v -> {
            try { startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://architect-dna.ch/stark"))); }
            catch (RuntimeException ignored) { }
        });
        col.addView(stark, lp(-1, dp(52), 12));
    }

    /* ---------------- the sequence ---------------- */

    private void start() {
        buzz(30);
        nameIt();
    }

    private void nameIt() {
        step = 1;
        LinearLayout col = stepPage(1, t("NAME IT", "BENENNEN"));
        TextView a = text(t("That's a thought.", "Das ist ein Gedanke."), 40, ink, true);
        a.setLetterSpacing(-0.03f);
        col.addView(a, lp(-1, -2, 30));
        TextView b = text(t("Not the truth. Not an order.\nYou don't have to argue with it.",
            "Nicht die Wahrheit. Kein Befehl.\nDu musst nicht mit ihm diskutieren."), 19, ink2, false);
        col.addView(b, lp(-1, -2, 16));
        next(col, t("Got it", "Verstanden"), this::breathe);
    }

    private void breathe() {
        step = 2;
        LinearLayout col = stepPage(2, t("BREATHE", "ATMEN"));
        TextView hint = text(t("Follow the circle. Out longer than in.", "Folge dem Kreis. Länger aus als ein."), 17, ink2, false);
        col.addView(hint, lp(-1, -2, 20));
        final Breath br = new Breath();
        col.addView(br, lp(-1, dp(300), 20));
        final TextView skip = button(t("Skip", "Überspringen"), card, ink2);
        skip.setOnClickListener(v -> senses());
        col.addView(skip, lp(-1, dp(56), 24));
        br.run(3, this::senses);
    }

    private void senses() {
        step = 3;
        main.removeCallbacksAndMessages(null);
        LinearLayout col = stepPage(3, t("LOOK AROUND", "UMSCHAUEN"));
        TextView a = text(t("Look up from the screen.", "Schau weg vom Bildschirm."), 32, ink, true);
        col.addView(a, lp(-1, -2, 26));
        String[][] rows = {
            {"3", t("things you can see", "Dinge, die du siehst")},
            {"2", t("sounds you can hear", "Geräusche, die du hörst")},
            {"1", t("thing you can feel (feet, chair, air)", "Sache, die du spürst (Füsse, Stuhl, Luft)")},
        };
        for (String[] r : rows) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(16), dp(16), dp(16));
            row.setBackground(box(card, line, 10));
            TextView n = text(r[0], 34, red, true);
            n.setMinWidth(dp(44));
            row.addView(n);
            row.addView(text(r[1], 18, ink, false), new LinearLayout.LayoutParams(0, -2, 1f));
            col.addView(row, lp(-1, -2, 12));
        }
        next(col, t("Done looking", "Fertig geschaut"), this::moveIt);
    }

    private static final String[][] MOVES = {
        {"Stand up. 10 squats.", "Steh auf. 10 Kniebeugen."},
        {"Drink a full glass of water.", "Trink ein ganzes Glas Wasser."},
        {"Go to the window. Open it for a minute.", "Geh ans Fenster. Mach es eine Minute auf."},
        {"Shake out arms and legs for 20 seconds.", "Schüttle 20 Sekunden Arme und Beine aus."},
        {"10 push-ups. Slow.", "10 Liegestütze. Langsam."},
        {"Cold water on your face and wrists.", "Kaltes Wasser über Gesicht und Handgelenke."},
        {"Walk to the other end of the room and back, twice.", "Geh zweimal ans andere Ende des Raums und zurück."},
        {"Unclench your jaw. Drop your shoulders. Stretch up tall.", "Kiefer locker. Schultern runter. Ganz gross strecken."},
    };

    private void moveIt() {
        step = 4;
        if (move == null) move = pickMove();
        LinearLayout col = stepPage(4, t("MOVE", "BEWEGEN"));
        TextView a = text(t("Body first. Head follows.", "Erst der Körper. Der Kopf folgt."), 18, ink2, false);
        col.addView(a, lp(-1, -2, 26));
        TextView m = text(move, 36, ink, true);
        m.setLetterSpacing(-0.02f);
        col.addView(m, lp(-1, -2, 14));
        TextView other = button(t("Something else", "Etwas anderes"), card, ink2);
        other.setOnClickListener(v -> { move = pickMove(); moveIt(); });
        col.addView(other, lp(-1, dp(56), 30));
        next(col, t("Done ✓", "Erledigt ✓"), () -> { move = null; nextStep(); });
    }

    private String pickMove() {
        String[] m;
        do { m = MOVES[new Random().nextInt(MOVES.length)]; } while (de ? m[1].equals(move) : m[0].equals(move));
        return de ? m[1] : m[0];
    }

    private void nextStep() {
        step = 5;
        LinearLayout col = stepPage(5, t("NEXT STEP", "NÄCHSTER SCHRITT"));
        TextView a = text(t("What's the smallest thing you can do now?", "Was ist das Kleinste, das du jetzt tun kannst?"), 30, ink, true);
        col.addView(a, lp(-1, -2, 26));
        final EditText in = new EditText(this);
        in.setHint(t("e.g. open the email, eat something, go outside", "z. B. Mail öffnen, etwas essen, rausgehen"));
        in.setTextColor(ink);
        in.setHintTextColor(ink3);
        in.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        in.setBackground(box(card, line, 10));
        in.setPadding(dp(16), dp(16), dp(16), dp(16));
        in.setSingleLine(true);
        in.setImeOptions(EditorInfo.IME_ACTION_DONE);
        col.addView(in, lp(-1, -2, 18));
        Runnable finish = () -> {
            hideKeys(in);
            finishRun(in.getText().toString().trim());
        };
        in.setOnEditorActionListener((v, id, e) -> { finish.run(); return true; });
        next(col, t("Take the wheel", "Ans Steuer"), finish);
    }

    private void finishRun(String next) {
        step = 6;
        String day = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
        SharedPreferences.Editor e = prefs.edit();
        e.putInt("total", prefs.getInt("total", 0) + 1);
        e.putInt("today", day.equals(prefs.getString("day", "")) ? prefs.getInt("today", 0) + 1 : 1);
        e.putString("day", day);
        String days = prefs.getString("days", "");
        if (!days.contains(day)) {
            days = day + "," + days;
            if (days.length() > 11 * 400) days = days.substring(0, 11 * 400);
            e.putString("days", days);
        }
        if (!next.isEmpty()) {
            String when = new SimpleDateFormat("d.M. HH:mm", Locale.ROOT).format(new Date());
            String all = when + "\t" + next.replace('\n', ' ').replace('\t', ' ') + "\n" + prefs.getString("steps", "");
            String[] keep = all.split("\n");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(5, keep.length); i++) sb.append(keep[i]).append('\n');
            e.putString("steps", sb.toString());
        }
        e.apply();
        buzz(60);

        LinearLayout col = page();
        col.addView(label("ARC STEER"));
        TextView h = text(t("Back at\nthe wheel.", "Zurück\nam Steuer."), 54, green, true);
        h.setLetterSpacing(-0.04f);
        h.setLineSpacing(0, 0.9f);
        col.addView(h, lp(-1, -2, 30));
        if (!next.isEmpty()) {
            col.addView(text(t("Now:", "Jetzt:"), 16, ink3, false), lp(-1, -2, 26));
            col.addView(text(next, 26, ink, true), lp(-1, -2, 4));
        }
        TextView a = text(t("The thought may come back. That's normal. You know the way out now.",
            "Der Gedanke kommt vielleicht wieder. Das ist normal. Du kennst jetzt den Weg raus."), 16, ink2, false);
        col.addView(a, lp(-1, -2, 26));
        TextView home = button(t("Done", "Fertig"), red, 0xFFFFFFFF);
        home.setOnClickListener(v -> home());
        col.addView(home, lp(-1, dp(64), 34));
    }

    /* ---------------- breathing circle ---------------- */

    private final class Breath extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private long t0;
        private int cycles;
        private Runnable done;
        private static final long IN = 4000, HOLD = 1000, OUT = 6000, CYCLE = IN + HOLD + OUT;
        private int lastPhase = -1;

        Breath() { super(SteerActivity.this); }

        void run(int n, Runnable onDone) {
            cycles = n;
            done = onDone;
            t0 = SystemClock.uptimeMillis();
            postInvalidateOnAnimation();
        }

        @Override protected void onDraw(Canvas c) {
            if (done == null) return;
            long el = SystemClock.uptimeMillis() - t0;
            if (el >= CYCLE * cycles) { Runnable d = done; done = null; main.post(d); return; }
            long in = el % CYCLE;
            int phase = in < IN ? 0 : in < IN + HOLD ? 1 : 2;
            if (phase != lastPhase) { lastPhase = phase; buzz(phase == 2 ? 25 : 15); }
            float f = phase == 0 ? in / (float) IN : phase == 1 ? 1f : 1f - (in - IN - HOLD) / (float) OUT;
            f = (float) (0.5 - 0.5 * Math.cos(Math.PI * f));          // ease
            float cx = getWidth() / 2f, cy = getHeight() / 2f, max = Math.min(cx, cy) * 0.95f, r = max * (0.35f + 0.65f * f);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(2));
            p.setColor(line);
            c.drawCircle(cx, cy, max, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor((0x40 << 24) | (red & 0xFFFFFF));
            c.drawCircle(cx, cy, r, p);
            p.setColor(red);
            c.drawCircle(cx, cy, r * 0.82f, p);
            p.setColor(0xFFFFFFFF);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(dp(22));
            p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            String w = phase == 0 ? t("in", "ein") : phase == 1 ? t("hold", "halten") : t("out", "aus");
            c.drawText(w, cx, cy + dp(8), p);
            p.setTextSize(dp(12));
            p.setColor(ink3);
            p.setTypeface(Typeface.MONOSPACE);
            c.drawText((el / CYCLE + 1) + " / " + cycles, cx, getHeight() - dp(4), p);
            postInvalidateOnAnimation();
        }
    }

    /* ---------------- helpers ---------------- */

    private LinearLayout page() {
        root.removeAllViews();
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(24), dp(20), dp(24), dp(40));
        sv.addView(col);
        root.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        return col;
    }

    private LinearLayout stepPage(int n, String name) {
        LinearLayout col = page();
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = label(n + " / 5 · " + name);
        head.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView x = text("✕", 20, ink2, false);
        x.setPadding(dp(16), dp(4), 0, dp(4));
        x.setOnClickListener(v -> home());
        head.addView(x);
        col.addView(head);
        LinearLayout bar = new LinearLayout(this);
        for (int i = 1; i <= 5; i++) {
            View seg = new View(this);
            seg.setBackground(box(i <= n ? red : line, i <= n ? red : line, 2));
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, dp(4), 1f);
            if (i > 1) sl.leftMargin = dp(5);
            bar.addView(seg, sl);
        }
        col.addView(bar, lp(-1, -2, 14));
        return col;
    }

    private void next(LinearLayout col, String label, Runnable r) {
        View spacer = new View(this);
        col.addView(spacer, new LinearLayout.LayoutParams(-1, 0, 1f));
        TextView b = button(label, red, 0xFFFFFFFF);
        b.setOnClickListener(v -> { buzz(20); r.run(); });
        col.addView(b, lp(-1, dp(64), 30));
    }

    private View stat(String n, String l) {
        LinearLayout s = new LinearLayout(this);
        s.setOrientation(LinearLayout.VERTICAL);
        s.setGravity(Gravity.CENTER);
        s.setPadding(dp(8), dp(16), dp(8), dp(14));
        s.setBackground(box(card, line, 10));
        TextView a = text(n, 32, ink, true);
        a.setGravity(Gravity.CENTER);
        s.addView(a);
        TextView b = text(l, 10, ink3, false);
        b.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        b.setLetterSpacing(0.12f);
        b.setGravity(Gravity.CENTER);
        s.addView(b);
        return s;
    }

    private int today() {
        String day = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
        return day.equals(prefs.getString("day", "")) ? prefs.getInt("today", 0) : 0;
    }

    private int streak() {
        String days = prefs.getString("days", "");
        java.util.Calendar c = java.util.Calendar.getInstance();
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        int n = 0;
        if (!days.contains(f.format(c.getTime()))) c.add(java.util.Calendar.DATE, -1);   // today not yet: the streak still counts until midnight
        while (days.contains(f.format(c.getTime()))) { n++; c.add(java.util.Calendar.DATE, -1); }
        return n;
    }

    private TextView label(String s) {
        TextView t = text(s, 11, red, false);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        t.setLetterSpacing(0.24f);
        return t;
    }

    private TextView text(String s, float sp, int colour, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(colour);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        return t;
    }

    private TextView button(String s, int fill, int colour) {
        TextView b = text(s, 17, colour, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(box(fill, fill == card ? line : fill, 32));
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setSingleLine(true);
        return b;
    }

    private GradientDrawable box(int fill, int stroke, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(r));
        g.setStroke(dp(1), stroke);
        return g;
    }

    private View gap(int w) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(w), 1));
        return v;
    }

    private LinearLayout.LayoutParams lp(int w, int h, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = dp(topDp);
        return p;
    }

    private void hideKeys(View v) {
        try { ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(), 0); }
        catch (RuntimeException ignored) { }
    }

    private void buzz(long ms) {
        try {
            Vibrator v = getSystemService(Vibrator.class);
            if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (RuntimeException ignored) { }
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
