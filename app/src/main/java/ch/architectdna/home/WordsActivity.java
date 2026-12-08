package ch.architectdna.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.TextPaint;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ARC Wörter – words from your own reading that you want to keep and actually use.
 * Not flashcards: a word is caught in its book sentence, made yours with a sentence you write
 * yourself, recalled by hand (you produce it, not pick it) on a spaced schedule, and finally used
 * once in real life. A word you have used is the word you keep.
 */
public class WordsActivity extends Activity {

    private static final String API = "https://architect-dna.ch/api/words";
    /** Days until the next recall, by box: new → 1 day, then 3, 7, 21, 60, 150. */
    private static final int[] GAP = {1, 3, 7, 21, 60, 150};
    private static final Pattern WORD = Pattern.compile("[\\p{L}][\\p{L}'’\\-]*");
    private static final int GREEN = 0xFF1E9E57, RED = 0xFFD32F2F;

    static final class W {
        String id = "", word = "", lemma = "", meaning = "", sentence = "", book = "", mine = "";
        int box, reps, lapses;
        long due, added, usedDay = -1;
        boolean used;

        JSONObject json() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id).put("word", word).put("lemma", lemma).put("meaning", meaning).put("sentence", sentence)
                    .put("book", book).put("mine", mine).put("box", box).put("reps", reps).put("lapses", lapses)
                    .put("due", due).put("added", added).put("usedDay", usedDay).put("used", used);
            } catch (Exception ignored) { }
            return o;
        }

        static W from(JSONObject o) {
            W w = new W();
            w.id = o.optString("id");
            w.word = o.optString("word");
            w.lemma = o.optString("lemma");
            w.meaning = o.optString("meaning");
            w.sentence = o.optString("sentence");
            w.book = o.optString("book");
            w.mine = o.optString("mine");
            w.box = o.optInt("box");
            w.reps = o.optInt("reps");
            w.lapses = o.optInt("lapses");
            w.due = o.optLong("due");
            w.added = o.optLong("added");
            w.usedDay = o.optLong("usedDay", -1);
            w.used = o.optBoolean("used");
            return w;
        }
    }

    private SharedPreferences prefs;
    private int bg, card, line, ink, ink2, ink3, accent;
    private LinearLayout col, body;
    private ScrollView scroll;
    private String tab = "heute";
    private final List<W> words = new ArrayList<>();
    private final Handler main = new Handler(Looper.getMainLooper());

    // review session
    private List<W> queue;
    private int qi;
    private boolean checked, lastOk, showTip;
    private String lastRead = "", lastNote = "";
    private final Set<String> requeued = new HashSet<>();
    private int undoBox, undoLapses;
    private long undoDue;
    private boolean busy;

    // capture
    private String capWord, capSentence = "", capMeaning = "", capMine = "", capLemma = "";
    private JSONArray page;
    private boolean reading;
    private EditText meaningField;
    private TextView lemmaPill;
    private Uri photoUri;

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        prefs = getSharedPreferences("words", MODE_PRIVATE);
        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int[] pl = Themes.current(getSharedPreferences("home", MODE_PRIVATE)).pal(night);
        bg = pl[Themes.BG] | 0xFF000000;
        ink = pl[Themes.INK];
        ink2 = pl[Themes.INK2];
        ink3 = pl[Themes.INK3];
        accent = pl[Themes.ACCENT];
        card = pl[Themes.PANEL] | 0xFF000000;
        line = pl[Themes.LINE];
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        getWindow().getDecorView();
        if (android.graphics.Color.luminance(bg) > 0.5f && android.os.Build.VERSION.SDK_INT >= 30 && getWindow().getInsetsController() != null) {
            int bits = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            getWindow().getInsetsController().setSystemBarsAppearance(bits, bits);
        }
        tab = prefs.getString("tab", "heute");
        try { page = new JSONArray(prefs.getString("page", "[]")); } catch (Exception e) { page = new JSONArray(); }

        scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(44), dp(20), dp(36));
        col.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(dp(20), in.getSystemWindowInsetTop() + dp(16), dp(20), in.getSystemWindowInsetBottom() + dp(24));
            return in;
        });
        scroll.addView(col);
        setContentView(scroll);

        load();
        render();
    }

    @Override
    public void onBackPressed() {
        if (queue != null) { queue = null; render(); return; }
        if (capWord != null) { capWord = null; render(); return; }
        super.onBackPressed();
    }

    /* ================= storage ================= */

    private File store() { return new File(getFilesDir(), "words.json"); }

    private void load() {
        words.clear();
        try {
            File f = store();
            if (!f.exists()) return;
            JSONArray a = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) words.add(W.from(o));
            }
        } catch (Exception ignored) { }
    }

    private void persist() {
        JSONArray a = new JSONArray();
        for (W w : words) a.put(w.json());
        File tmp = new File(getFilesDir(), "words.json.tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(a.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) { return; }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(store());
    }

    static long today() {
        Calendar c = Calendar.getInstance();
        return (c.getTimeInMillis() + c.get(Calendar.ZONE_OFFSET) + c.get(Calendar.DST_OFFSET)) / 86_400_000L;
    }

    private List<W> dueList() {
        long t = today();
        List<W> out = new ArrayList<>();
        for (W w : words) if (w.due <= t) out.add(w);
        Collections.sort(out, (a, b) -> a.due != b.due ? Long.compare(a.due, b.due) : Integer.compare(a.box, b.box));
        return out;
    }

    /* ================= layout ================= */

    private void render() {
        col.removeAllViews();
        meaningField = null;
        lemmaPill = null;

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView tag = mono(11, accent);
        tag.setText(L.t("— ARC WÖRTER"));
        tag.setLetterSpacing(0.2f);
        head.addView(tag, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView x = pill("✕", false);
        x.setOnClickListener(v -> finish());
        head.addView(x);
        col.addView(head);

        TextView title = text(32, ink, true);
        title.setText(L.t("Wörter, die bleiben"));
        title.setLetterSpacing(-0.03f);
        title.setPadding(0, dp(10), 0, dp(4));
        col.addView(title);
        int used = 0;
        for (W w : words) if (w.used) used++;
        TextView stat = mono(12, ink3);
        stat.setText(words.size() + " " + L.t("Wörter") + " · " + dueList().size() + " " + L.t("fällig") + " · " + used + " " + L.t("benutzt"));
        stat.setPadding(0, 0, 0, dp(10));
        col.addView(stat);

        if (queue == null) {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout tabs = new LinearLayout(this);
            String[][] all = {{"heute", L.t("HEUTE")}, {"fang", L.t("FANG")}, {"liste", L.t("WÖRTER")}};
            for (String[] t : all) {
                TextView b = pill(t[1], t[0].equals(tab));
                b.setOnClickListener(v -> {
                    tab = t[0];
                    prefs.edit().putString("tab", tab).apply();
                    render();
                });
                tabs.addView(b, lp(-2, -2, 0, 0, dp(8), 0));
            }
            hs.addView(tabs);
            col.addView(hs, lp(-1, -2, 0, dp(8), 0, dp(14)));
        }

        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        col.addView(body);
        if (queue != null) review();
        else if ("fang".equals(tab)) capture();
        else if ("liste".equals(tab)) list();
        else home();
    }

    /* ================= HEUTE ================= */

    private void home() {
        W w = wordOfDay();
        LinearLayout c = cardBox();
        c.addView(label(L.t("WORT DES TAGES")));
        if (w == null) {
            c.addView(hint(words.isEmpty()
                ? L.t("Noch leer. Unter FANG eine Buchseite fotografieren, das Wort antippen, das dich anspricht, und einen eigenen Satz dazu schreiben.")
                : L.t("Sobald du ein Wort einmal aus dem Kopf gewusst hast, kommt es hier dran: heute einmal echt benutzen.")));
        } else {
            TextView big = text(30, accent, true);
            big.setText(w.word);
            c.addView(big);
            if (!w.meaning.isEmpty()) {
                TextView m = text(15, ink2, false);
                m.setText(w.meaning);
                c.addView(m);
            }
            TextView mine = text(16, ink, false);
            mine.setText(quote(w.mine, w));
            mine.setPadding(0, dp(10), 0, dp(4));
            c.addView(mine);
            c.addView(hint(L.t("Benutz es heute einmal echt: in einer Nachricht, im Gespräch, im Unterricht. Ein Wort, das du einmal benutzt hast, gehört dir.")));
            LinearLayout r = new LinearLayout(this);
            TextView done = pill(L.t("✓ heute benutzt"), true);
            done.setOnClickListener(v -> markUsed(w));
            r.addView(done, lp(-2, -2, 0, 0, dp(8), 0));
            TextView other = pill(L.t("↻ anderes"), false);
            other.setOnClickListener(v -> {
                prefs.edit().putInt("wotdSkip", prefs.getInt("wotdSkip", 0) + 1).remove("wotdDay").apply();
                render();
            });
            r.addView(other);
            c.addView(r, lp(-1, -2, 0, dp(4), 0, dp(4)));
        }
        body.addView(c);

        LinearLayout r = cardBox();
        r.addView(label(L.t("AUS DEM KOPF SCHREIBEN")));
        List<W> due = dueList();
        if (!due.isEmpty()) {
            TextView n = text(26, ink, true);
            n.setText(due.size() + " " + (due.size() == 1 ? L.t("Wort") : L.t("Wörter")) + " " + L.t("fällig"));
            r.addView(n);
            r.addView(hint(L.t("Du siehst deinen eigenen Satz mit einer Lücke und schreibst das Wort von Hand hinein. Etwa eine Minute pro Wort.")));
            TextView go = button(L.t("Los →"));
            go.setOnClickListener(v -> startReview(due));
            r.addView(go, lp(-1, dp(52), 0, dp(4), 0, dp(6)));
        } else {
            long next = Long.MAX_VALUE;
            for (W w2 : words) next = Math.min(next, w2.due);
            r.addView(hint(words.isEmpty() ? L.t("Hier erscheinen deine Wörter, sobald sie fällig sind.")
                : L.t("Für heute erledigt.") + " " + L.t("Nächstes") + ": " + dayText(next) + "."));
        }
        body.addView(r, lp(-1, -2, 0, dp(14), 0, 0));
    }

    private W wordOfDay() {
        List<W> cand = new ArrayList<>();
        for (W w : words) if (w.box >= 1 && !w.used) cand.add(w);
        if (cand.isEmpty()) return null;
        long t = today();
        if (prefs.getLong("wotdDay", -1) == t) {
            String id = prefs.getString("wotdId", "");
            for (W w : cand) if (w.id.equals(id)) return w;
        }
        Collections.sort(cand, (a, b) -> a.id.compareTo(b.id));
        int k = (int) ((t + prefs.getInt("wotdSkip", 0)) % cand.size());
        W w = cand.get(k);
        prefs.edit().putLong("wotdDay", t).putString("wotdId", w.id).apply();
        return w;
    }

    private void markUsed(W w) {
        w.used = true;
        w.usedDay = today();
        w.box = Math.min(w.box + 1, GAP.length - 1);
        w.due = today() + GAP[w.box];
        persist();
        prefs.edit().remove("wotdDay").apply();
        Toast.makeText(this, L.t("Stark. «") + w.word + L.t("» gehört jetzt dir."), Toast.LENGTH_LONG).show();
        render();
    }

    /* ================= review ================= */

    private void startReview(List<W> due) {
        queue = new ArrayList<>(due);
        Collections.shuffle(queue);
        qi = 0;
        checked = false;
        showTip = false;
        requeued.clear();
        render();
        scroll.scrollTo(0, 0);
    }

    private void review() {
        if (qi >= queue.size()) {
            LinearLayout c = cardBox();
            TextView t = text(26, ink, true);
            t.setText(L.t("Fertig ✓"));
            c.addView(t);
            c.addView(hint(L.t("Morgen kommen nur die Wörter, die wieder dran sind. Was du heute gewusst hast, kommt erst in ein paar Tagen.")));
            TextView back = button(L.t("Zurück"));
            back.setOnClickListener(v -> { queue = null; render(); });
            c.addView(back, lp(-1, dp(52), 0, dp(6), 0, dp(6)));
            body.addView(c);
            return;
        }
        W w = queue.get(qi);
        String[] gap = gap(w);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView prog = mono(12, ink3);
        prog.setText((qi + 1) + " / " + queue.size());
        top.addView(prog, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView stop = pill(L.t("Beenden"), false);
        stop.setOnClickListener(v -> { queue = null; render(); });
        top.addView(stop);
        body.addView(top, lp(-1, -2, 0, 0, 0, dp(10)));

        LinearLayout c = cardBox();
        c.addView(label(L.t("DEIN SATZ")));
        TextView s = text(22, ink, false);
        s.setLineSpacing(0, 1.2f);
        if (gap != null) {
            SpannableStringBuilder sb = new SpannableStringBuilder(gap[0]);
            int at = gap[0].indexOf("_____");
            if (checked && at >= 0) {
                sb.replace(at, at + 5, gap[1]);
                sb.setSpan(new ForegroundColorSpan(lastOk ? GREEN : accent), at, at + gap[1].length(), 0);
                sb.setSpan(new StyleSpan(Typeface.BOLD), at, at + gap[1].length(), 0);
            }
            s.setText(sb);
        } else {
            s.setText(w.mine.isEmpty() ? L.t("(kein eigener Satz)") : w.mine);
        }
        c.addView(s);
        if (gap == null || showTip || checked) {
            TextView m = text(15, ink2, false);
            m.setText((gap == null ? L.t("Gesucht: ") : "") + w.meaning + (showTip && !checked && gap != null && !gap[1].isEmpty() ? "  ·  " + gap[1].charAt(0) + "…" : ""));
            m.setPadding(0, dp(8), 0, 0);
            c.addView(m);
        } else {
            TextView tip = pill(L.t("Tipp"), false);
            tip.setOnClickListener(v -> { showTip = true; render(); });
            c.addView(tip, lp(-2, -2, 0, dp(10), 0, 0));
        }
        body.addView(c);

        if (!checked) {
            LinearLayout p = cardBox();
            p.addView(label(L.t("SCHREIB DAS FEHLENDE WORT")));
            InkPad pad = new InkPad(this, ink, dp(3));
            pad.setBackground(box(bg, line, 8));
            p.addView(pad, lp(-1, dp(170), 0, dp(8), 0, 0));
            EditText typed = field(L.t("… oder tippen"));
            typed.setVisibility(prefs.getBoolean("typing", false) ? View.VISIBLE : View.GONE);
            p.addView(typed, lp(-1, -2, 0, dp(8), 0, 0));
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            TextView clear = pill(L.t("Löschen"), false);
            clear.setOnClickListener(v -> { pad.clear(); typed.setText(""); });
            r.addView(clear, lp(-2, -2, 0, 0, dp(8), 0));
            TextView kb = pill("⌨", false);
            kb.setOnClickListener(v -> {
                boolean on = typed.getVisibility() != View.VISIBLE;
                typed.setVisibility(on ? View.VISIBLE : View.GONE);
                prefs.edit().putBoolean("typing", on).apply();
                if (on) typed.requestFocus();
            });
            r.addView(kb, lp(-2, -2, 0, 0, dp(8), 0));
            View sp = new View(this);
            r.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));
            TextView skip = pill(L.t("Weiss nicht"), false);
            skip.setOnClickListener(v -> grade(w, gap, "", true));
            r.addView(skip);
            p.addView(r, lp(-1, -2, 0, dp(10), 0, 0));
            TextView check = button(busy ? L.t("Liest deine Schrift …") : L.t("Prüfen"));
            check.setOnClickListener(v -> {
                if (busy) return;
                String t = typed.getText().toString().trim();
                if (!t.isEmpty()) { grade(w, gap, t, false); return; }
                String img = pad.jpeg();
                if (img == null) { Toast.makeText(this, L.t("Schreib zuerst das Wort ins Feld."), Toast.LENGTH_SHORT).show(); return; }
                busy = true;
                check.setText(L.t("Liest deine Schrift …"));
                call(post("schrift", "image", img), o -> {
                    busy = false;
                    grade(w, gap, o.optString("text").trim(), false);
                }, err -> {
                    busy = false;
                    check.setText(L.t("Prüfen"));
                    typed.setVisibility(View.VISIBLE);
                    Toast.makeText(this, L.t("Schrift lesen ging nicht – tipp das Wort ein.") + " (" + err + ")", Toast.LENGTH_LONG).show();
                });
            });
            p.addView(check, lp(-1, dp(52), 0, dp(12), 0, dp(4)));
            body.addView(p, lp(-1, -2, 0, dp(14), 0, 0));
        } else {
            LinearLayout r = cardBox();
            TextView verdict = text(22, lastOk ? GREEN : RED, true);
            verdict.setText(lastOk ? L.t("✓ Gewusst") : L.t("✗ Noch nicht"));
            r.addView(verdict);
            if (!lastRead.isEmpty()) {
                TextView you = text(15, ink2, false);
                you.setText(L.t("Du: ") + lastRead);
                r.addView(you);
            }
            if (!lastNote.isEmpty()) {
                TextView n = text(15, accent, false);
                n.setText(lastNote);
                r.addView(n);
            }
            TextView sol = text(20, ink, true);
            sol.setText(w.word + (!w.lemma.isEmpty() && !w.lemma.equalsIgnoreCase(w.word) ? "  (" + w.lemma + ")" : ""));
            sol.setPadding(0, dp(10), 0, 0);
            r.addView(sol);
            if (!w.sentence.isEmpty()) {
                TextView b = text(14, ink2, false);
                b.setText(quote("📖 " + w.sentence + (w.book.isEmpty() ? "" : " — " + w.book), w));
                b.setPadding(0, dp(8), 0, 0);
                r.addView(b);
            }
            r.addView(hint(lastOk ? L.t("Wieder dran in ") + GAP[w.box] + " " + L.t("Tagen.") : L.t("Kommt gleich nochmal und morgen wieder.")));
            LinearLayout acts = new LinearLayout(this);
            if (!lastOk) {
                TextView fix = pill(L.t("Doch gewusst"), false);
                fix.setOnClickListener(v -> overrule(w));
                acts.addView(fix, lp(-2, -2, 0, 0, dp(8), 0));
            }
            r.addView(acts);
            TextView next = button(L.t("Weiter →"));
            next.setOnClickListener(v -> { qi++; checked = false; showTip = false; render(); scroll.scrollTo(0, 0); });
            r.addView(next, lp(-1, dp(52), 0, dp(12), 0, dp(4)));
            body.addView(r, lp(-1, -2, 0, dp(14), 0, 0));
        }
    }

    private void grade(W w, String[] gap, String read, boolean gaveUp) {
        String answer = gap != null ? gap[1] : w.word;
        lastRead = read;
        lastNote = "";
        boolean ok = false;
        if (!gaveUp && !read.isEmpty()) {
            String r = norm(read);
            for (String c : new String[]{answer, w.word, w.lemma}) {
                if (c == null || c.isEmpty()) continue;
                String n = norm(c);
                if (r.equals(n)) { ok = true; lastNote = ""; break; }
                if (n.length() >= 5 && lev(r, n) <= 1) { ok = true; lastNote = L.t("Fast – achte auf die Schreibweise: ") + c; }
            }
        }
        undoBox = w.box;
        undoDue = w.due;
        undoLapses = w.lapses;
        apply(w, ok);
        lastOk = ok;
        checked = true;
        render();
    }

    private void apply(W w, boolean ok) {
        w.reps++;
        if (ok) {
            w.box = Math.min(w.box + 1, GAP.length - 1);
            w.due = today() + GAP[w.box];
        } else {
            w.lapses++;
            w.box = 0;
            w.due = today() + 1;
            if (requeued.add(w.id)) queue.add(w);
        }
        persist();
    }

    private void overrule(W w) {
        w.box = undoBox;
        w.due = undoDue;
        w.lapses = undoLapses;
        w.reps--;
        for (int i = queue.size() - 1; i > qi; i--) if (queue.get(i) == w) { queue.remove(i); break; }
        requeued.remove(w.id);
        apply(w, true);
        lastOk = true;
        lastNote = "";
        render();
    }

    /** Your sentence with the word blanked out, and the form that was blanked. */
    static String[] gap(W w) {
        String mine = w.mine;
        if (mine.isEmpty()) return null;
        for (String phrase : new String[]{w.word, w.lemma}) {
            if (phrase == null || !phrase.trim().contains(" ")) continue;
            int i = mine.toLowerCase(Locale.ROOT).indexOf(phrase.trim().toLowerCase(Locale.ROOT));
            if (i >= 0) {
                int e = i + phrase.trim().length();
                return new String[]{mine.substring(0, i) + "_____" + mine.substring(e), mine.substring(i, e)};
            }
        }
        Matcher m = WORD.matcher(mine);
        int bs = -1, be = -1, best = 0;
        while (m.find()) {
            int sc = score(m.group(), w.word, w.lemma);
            if (sc > best) { best = sc; bs = m.start(); be = m.end(); }
        }
        if (bs < 0) return null;
        return new String[]{mine.substring(0, bs) + "_____" + mine.substring(be), mine.substring(bs, be)};
    }

    private static int score(String token, String word, String lemma) {
        String a = norm(token);
        int best = 0;
        for (String c : new String[]{word, lemma}) {
            if (c == null || c.trim().isEmpty() || c.trim().contains(" ")) continue;
            String b = norm(c);
            if (a.equals(b)) return 1000;
            int p = 0;
            while (p < a.length() && p < b.length() && a.charAt(p) == b.charAt(p)) p++;
            if (p >= 4 && p >= Math.min(a.length(), b.length()) - 3) best = Math.max(best, p);
        }
        return best;
    }

    static String norm(String s) {
        return s.toLowerCase(Locale.ROOT).replace("ß", "ss").replaceAll("[^\\p{L}]", "");
    }

    private static int lev(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++)
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }

    /** Text with the word itself in bold accent colour. */
    private CharSequence quote(String text, W w) {
        SpannableStringBuilder sb = new SpannableStringBuilder(text);
        Matcher m = WORD.matcher(text);
        while (m.find()) {
            if (score(m.group(), w.word, w.lemma) > 0) {
                sb.setSpan(new ForegroundColorSpan(accent), m.start(), m.end(), 0);
                sb.setSpan(new StyleSpan(Typeface.BOLD), m.start(), m.end(), 0);
            }
        }
        return sb;
    }

    /* ================= FANG ================= */

    private void capture() {
        if (capWord != null) capturePanel();

        LinearLayout c = cardBox();
        c.addView(label(L.t("AUS DEM BUCH")));
        EditText book = field(L.t("Buch oder Text (optional)"));
        book.setText(prefs.getString("book", ""));
        book.addTextChangedListener(watcher(t -> prefs.edit().putString("book", t).apply()));
        c.addView(book, lp(-1, -2, 0, dp(6), 0, dp(10)));
        LinearLayout r = new LinearLayout(this);
        TextView cam = pill(L.t("📷 Seite fotografieren"), true);
        cam.setOnClickListener(v -> takePhoto());
        r.addView(cam, lp(-2, -2, 0, 0, dp(8), 0));
        TextView pick = pill(L.t("🖼 Bild"), false);
        pick.setOnClickListener(v -> pickImage());
        r.addView(pick, lp(-2, -2, 0, 0, dp(8), 0));
        TextView type = pill(L.t("⌨ Wort tippen"), false);
        type.setOnClickListener(v -> openCapture("", ""));
        r.addView(type);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(r);
        c.addView(hs);
        body.addView(c, lp(-1, -2, 0, capWord != null ? dp(14) : 0, 0, 0));

        if (reading) {
            body.addView(hint(L.t("Liest die Seite …")));
        } else if (page != null && page.length() > 0) {
            LinearLayout p = cardBox();
            LinearLayout h = new LinearLayout(this);
            h.setGravity(Gravity.CENTER_VERTICAL);
            TextView l = label(L.t("TIPP DAS WORT AN, DAS DICH ANSPRICHT"));
            h.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView drop = pill("✕", false);
            drop.setOnClickListener(v -> { page = new JSONArray(); prefs.edit().remove("page").apply(); render(); });
            h.addView(drop);
            p.addView(h);
            TextView tv = text(19, ink, false);
            tv.setLineSpacing(0, 1.35f);
            tv.setText(pageText());
            tv.setMovementMethod(LinkMovementMethod.getInstance());
            tv.setHighlightColor(0x33000000 | (accent & 0xFFFFFF));
            p.addView(tv, lp(-1, -2, 0, dp(8), 0, dp(6)));
            body.addView(p, lp(-1, -2, 0, dp(14), 0, 0));
        } else if (capWord == null) {
            body.addView(hint(L.t("So geht's: Seite fotografieren → das Wort antippen, das dich anspricht → einen eigenen Satz dazu schreiben, über dein Leben, so wie du reden würdest. Dein Satz macht das Wort zu deinem.")));
        }
    }

    private CharSequence pageText() {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        Set<String> have = new HashSet<>();
        for (W w : words) { have.add(norm(w.word)); if (!w.lemma.isEmpty()) have.add(norm(w.lemma)); }
        for (int i = 0; i < page.length(); i++) {
            String sentence = page.optString(i);
            int base = sb.length();
            sb.append(sentence).append(' ');
            Matcher m = WORD.matcher(sentence);
            while (m.find()) {
                final String token = m.group();
                if (token.length() < 2) continue;
                int a = base + m.start(), e = base + m.end();
                boolean known = have.contains(norm(token));
                boolean sel = capWord != null && token.equals(capWord) && sentence.equals(capSentence);
                sb.setSpan(new ClickableSpan() {
                    @Override public void onClick(View v) { openCapture(token, sentence); }
                    @Override public void updateDrawState(TextPaint ds) { ds.setColor(known ? accent : ink); ds.setUnderlineText(false); }
                }, a, e, 0);
                if (sel) sb.setSpan(new BackgroundColorSpan(0x44000000 | (accent & 0xFFFFFF)), a, e, 0);
            }
        }
        return sb;
    }

    private void openCapture(String word, String sentence) {
        for (W w : words) {
            if (!word.isEmpty() && (norm(w.word).equals(norm(word)) || norm(w.lemma).equals(norm(word)))) {
                Toast.makeText(this, "«" + w.word + "» " + L.t("ist schon in deiner Liste."), Toast.LENGTH_SHORT).show();
                return;
            }
        }
        capWord = word;
        capSentence = sentence;
        capMeaning = "";
        capMine = "";
        capLemma = "";
        render();
        scroll.post(() -> scroll.smoothScrollTo(0, 0));
        if (!word.isEmpty()) explain();
    }

    private void explain() {
        String w = capWord;
        if (w == null || w.trim().isEmpty()) return;
        if (meaningField != null && meaningField.getText().length() == 0) meaningField.setHint(L.t("KI erklärt …"));
        call(post("erklaeren", "word", w.trim(), "sentence", capSentence), o -> {
            if (capWord == null || !capWord.equals(w)) return;
            String tr = o.optString("translation"), mean = o.optString("meaning"), reg = o.optString("register");
            String text = (tr.isEmpty() ? "" : tr + " – ") + mean + (reg.isEmpty() || "neutral".equals(reg) ? "" : " (" + reg + ")");
            capLemma = o.optString("lemma");
            if (capMeaning.isEmpty()) {
                capMeaning = text;
                if (meaningField != null) meaningField.setText(text);
            }
            if (lemmaPill != null && !capLemma.isEmpty() && !norm(capLemma).equals(norm(capWord))) {
                lemmaPill.setText(L.t("Grundform: ") + capLemma);
                lemmaPill.setVisibility(View.VISIBLE);
            }
        }, err -> {
            if (meaningField != null) meaningField.setHint(L.t("Bedeutung selbst eintragen (KI gerade nicht erreichbar)"));
        });
    }

    private void capturePanel() {
        LinearLayout c = cardBox();
        c.addView(label(L.t("NEUES WORT")));
        EditText word = field(L.t("Wort"));
        word.setText(capWord);
        word.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        word.setTextColor(accent);
        word.setTypeface(Typeface.DEFAULT_BOLD);
        word.addTextChangedListener(watcher(t -> capWord = t));
        c.addView(word);
        lemmaPill = pill("", false);
        lemmaPill.setVisibility(View.GONE);
        lemmaPill.setOnClickListener(v -> { word.setText(capLemma); v.setVisibility(View.GONE); });
        c.addView(lemmaPill, lp(-2, -2, 0, dp(4), 0, 0));

        EditText sent = field(L.t("Satz aus dem Buch (optional)"));
        sent.setSingleLine(false);
        sent.setText(capSentence);
        sent.setTextColor(ink2);
        sent.addTextChangedListener(watcher(t -> capSentence = t));
        c.addView(sent, lp(-1, -2, 0, dp(6), 0, 0));

        LinearLayout mh = new LinearLayout(this);
        mh.setGravity(Gravity.CENTER_VERTICAL);
        mh.addView(label(L.t("BEDEUTUNG")), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView ai = pill(L.t("↻ KI"), false);
        ai.setOnClickListener(v -> { capMeaning = ""; if (meaningField != null) meaningField.setText(""); explain(); });
        mh.addView(ai);
        c.addView(mh, lp(-1, -2, 0, dp(12), 0, 0));
        meaningField = field(L.t("Was es hier bedeutet"));
        meaningField.setSingleLine(false);
        meaningField.setText(capMeaning);
        meaningField.addTextChangedListener(watcher(t -> capMeaning = t));
        c.addView(meaningField);

        c.addView(label(L.t("DEIN SATZ")), lp(-1, -2, 0, dp(14), 0, 0));
        c.addView(hint(L.t("Etwas aus deinem Leben, so wie du es sagen würdest – mit dem Wort drin. Jede Form geht.")));
        InkPad pad = new InkPad(this, ink, dp(3));
        pad.setBackground(box(bg, line, 8));
        c.addView(pad, lp(-1, dp(150), 0, dp(4), 0, 0));
        EditText mine = field(L.t("Dein Satz (schreib oben oder tipp hier)"));
        mine.setSingleLine(false);
        mine.setText(capMine);
        mine.addTextChangedListener(watcher(t -> capMine = t));
        LinearLayout pr = new LinearLayout(this);
        TextView clr = pill(L.t("Löschen"), false);
        clr.setOnClickListener(v -> pad.clear());
        pr.addView(clr, lp(-2, -2, 0, 0, dp(8), 0));
        TextView toText = pill(L.t("✍ → Text"), false);
        toText.setOnClickListener(v -> {
            String img = pad.jpeg();
            if (img == null) { Toast.makeText(this, L.t("Schreib zuerst deinen Satz ins Feld."), Toast.LENGTH_SHORT).show(); return; }
            toText.setText("…");
            call(post("schrift", "image", img), o -> {
                toText.setText(L.t("✍ → Text"));
                String t = o.optString("text").trim();
                if (t.isEmpty()) { Toast.makeText(this, L.t("Konnte die Schrift nicht lesen."), Toast.LENGTH_SHORT).show(); return; }
                mine.setText(t);
                pad.clear();
            }, err -> {
                toText.setText(L.t("✍ → Text"));
                Toast.makeText(this, L.t("Schrift lesen ging nicht – tipp den Satz.") + " (" + err + ")", Toast.LENGTH_LONG).show();
            });
        });
        pr.addView(toText);
        c.addView(pr, lp(-1, -2, 0, dp(8), 0, dp(6)));
        c.addView(mine);

        LinearLayout acts = new LinearLayout(this);
        TextView cancel = pill(L.t("Abbrechen"), false);
        cancel.setOnClickListener(v -> { capWord = null; render(); });
        acts.addView(cancel, lp(-2, -2, 0, 0, dp(10), 0));
        TextView save = button(L.t("Speichern"));
        save.setOnClickListener(v -> saveCapture());
        acts.addView(save, new LinearLayout.LayoutParams(0, dp(48), 1f));
        acts.setGravity(Gravity.CENTER_VERTICAL);
        c.addView(acts, lp(-1, -2, 0, dp(14), 0, dp(4)));
        body.addView(c);
    }

    private void saveCapture() {
        W w = new W();
        w.word = capWord == null ? "" : capWord.trim();
        w.lemma = capLemma == null ? "" : capLemma.trim();
        w.meaning = capMeaning.trim();
        w.sentence = capSentence.trim();
        w.mine = capMine.trim();
        w.book = prefs.getString("book", "").trim();
        if (w.word.isEmpty()) { Toast.makeText(this, L.t("Welches Wort?"), Toast.LENGTH_SHORT).show(); return; }
        if (w.mine.isEmpty()) { Toast.makeText(this, L.t("Schreib zuerst deinen eigenen Satz – genau der lässt das Wort bleiben."), Toast.LENGTH_LONG).show(); return; }
        if (gap(w) == null) { Toast.makeText(this, L.t("Das Wort fehlt in deinem Satz – schreib es rein (jede Form geht)."), Toast.LENGTH_LONG).show(); return; }
        w.id = Long.toString(System.currentTimeMillis(), 36);
        w.added = System.currentTimeMillis();
        w.box = 0;
        w.due = today() + GAP[0];
        words.add(0, w);
        persist();
        capWord = null;
        Toast.makeText(this, L.t("Gespeichert. Morgen fragt dich ARC danach."), Toast.LENGTH_LONG).show();
        render();
    }

    /* ================= WÖRTER ================= */

    private void list() {
        if (words.isEmpty()) { body.addView(hint(L.t("Noch keine Wörter."))); return; }
        LinearLayout c = cardBox();
        List<W> sorted = new ArrayList<>(words);
        Collections.sort(sorted, (a, b) -> Long.compare(b.added, a.added));
        for (int i = 0; i < sorted.size(); i++) {
            W w = sorted.get(i);
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.VERTICAL);
            r.setPadding(0, dp(10), 0, dp(10));
            LinearLayout top = new LinearLayout(this);
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView n = text(18, ink, true);
            n.setText(w.word);
            top.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView st = mono(10, w.used ? GREEN : ink3);
            st.setText(w.used ? L.t("✓ BENUTZT") : w.box == 0 ? L.t("NEU") : L.t("STUFE ") + w.box + "/5");
            top.addView(st);
            r.addView(top);
            if (!w.meaning.isEmpty()) {
                TextView m = text(14, ink2, false);
                m.setText(w.meaning);
                r.addView(m);
            }
            TextView s = text(14, ink, false);
            s.setText(quote(w.mine, w));
            r.addView(s);
            r.setOnClickListener(v -> edit(w));
            c.addView(r);
            if (i < sorted.size() - 1) {
                View sep = new View(this);
                sep.setBackgroundColor(line);
                c.addView(sep, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
            }
        }
        body.addView(c);
    }

    private void edit(W w) {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        EditText meaning = field(L.t("Bedeutung"));
        meaning.setSingleLine(false);
        meaning.setText(w.meaning);
        EditText mine = field(L.t("Dein Satz"));
        mine.setSingleLine(false);
        mine.setText(w.mine);
        f.addView(meaning);
        f.addView(mine);
        if (!w.sentence.isEmpty()) {
            TextView b = text(13, ink3, false);
            b.setText("📖 " + w.sentence + (w.book.isEmpty() ? "" : " — " + w.book));
            b.setPadding(0, dp(8), 0, 0);
            f.addView(b);
        }
        new AlertDialog.Builder(this).setTitle(w.word).setView(f)
            .setPositiveButton(L.t("Speichern"), (d, i) -> {
                W probe = W.from(w.json());
                probe.mine = mine.getText().toString().trim();
                if (gap(probe) == null) { Toast.makeText(this, L.t("Das Wort fehlt in deinem Satz – nicht gespeichert."), Toast.LENGTH_LONG).show(); return; }
                w.meaning = meaning.getText().toString().trim();
                w.mine = probe.mine;
                persist();
                render();
            })
            .setNeutralButton(L.t("Löschen"), (d, i) -> new AlertDialog.Builder(this).setMessage("«" + w.word + "» " + L.t("löschen?"))
                .setPositiveButton(L.t("Löschen"), (d2, i2) -> { words.remove(w); persist(); render(); })
                .setNegativeButton(L.t("Abbrechen"), null).show())
            .setNegativeButton(L.t("Abbrechen"), null)
            .show();
    }

    /* ================= camera & page reading ================= */

    private void takePhoto() {
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.CAMERA}, 70);
            return;
        }
        try {
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "arc-woerter-" + System.currentTimeMillis() + ".jpg");
            cv.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            if (android.os.Build.VERSION.SDK_INT >= 29) cv.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ARC Woerter");
            photoUri = getContentResolver().insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            startActivityForResult(new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
                .putExtra(android.provider.MediaStore.EXTRA_OUTPUT, photoUri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION), 71);
        } catch (RuntimeException e) {
            Toast.makeText(this, L.t("Keine Kamera-App gefunden. Nimm ein Bild aus der Galerie."), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == 70 && res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) takePhoto();
    }

    private void pickImage() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), 72);
        } catch (RuntimeException ignored) { }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 71) {
            Uri u = photoUri;
            if (res == RESULT_OK && u != null) readPage(u, true);
            else if (u != null) try { getContentResolver().delete(u, null, null); } catch (RuntimeException ignored) { }
        } else if (req == 72 && res == RESULT_OK && data != null && data.getData() != null) {
            readPage(data.getData(), false);
        }
    }

    private void readPage(Uri u, boolean deleteAfter) {
        reading = true;
        tab = "fang";
        render();
        new Thread(() -> {
            String img = null;
            try { img = encode(u, 1800); } catch (Exception ignored) { }
            if (deleteAfter) try { getContentResolver().delete(u, null, null); } catch (RuntimeException ignored) { }   // not kept in the gallery
            String image = img;
            main.post(() -> {
                if (image == null) {
                    reading = false;
                    Toast.makeText(this, L.t("Bild liess sich nicht öffnen."), Toast.LENGTH_LONG).show();
                    render();
                    return;
                }
                call(post("lesen", "image", image), o -> {
                    reading = false;
                    JSONArray s = o.optJSONArray("sentences");
                    page = s == null ? new JSONArray() : s;
                    prefs.edit().putString("page", page.toString()).apply();
                    if (page.length() == 0) Toast.makeText(this, L.t("Kein Text erkannt. Näher ran und gerade halten."), Toast.LENGTH_LONG).show();
                    render();
                }, err -> {
                    reading = false;
                    Toast.makeText(this, L.t("Seite lesen ging nicht") + " (" + err + ")", Toast.LENGTH_LONG).show();
                    render();
                });
            });
        }, "arc-words-photo").start();
    }

    /** Upright, at most maxPx on the long side, JPEG, as a data URL. */
    private String encode(Uri u, int maxPx) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(u)) { BitmapFactory.decodeStream(in, null, o); }
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / sample > maxPx * 2) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        Bitmap bm;
        try (InputStream in = getContentResolver().openInputStream(u)) { bm = BitmapFactory.decodeStream(in, null, o2); }
        if (bm == null) throw new IOException("decode");
        int rot = 0;
        try (InputStream in = getContentResolver().openInputStream(u)) {
            int or = new android.media.ExifInterface(in).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
            rot = or == 6 ? 90 : or == 3 ? 180 : or == 8 ? 270 : 0;
        } catch (Exception ignored) { }
        float scale = Math.min(1f, (float) maxPx / Math.max(bm.getWidth(), bm.getHeight()));
        Matrix m = new Matrix();
        m.postScale(scale, scale);
        m.postRotate(rot);
        Bitmap small = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        small.compress(Bitmap.CompressFormat.JPEG, 85, bo);
        return "data:image/jpeg;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
    }

    /* ================= network ================= */

    private interface Ok { void on(JSONObject o); }
    private interface Fail { void on(String why); }

    private static JSONObject post(String mode, String... kv) {
        JSONObject o = new JSONObject();
        try {
            o.put("mode", mode);
            for (int i = 0; i + 1 < kv.length; i += 2) o.put(kv[i], kv[i + 1]);
        } catch (Exception ignored) { }
        return o;
    }

    private void call(JSONObject req, Ok ok, Fail fail) {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(API).openConnection();
                c.setConnectTimeout(15_000);
                c.setReadTimeout(60_000);
                c.setDoOutput(true);
                c.setRequestMethod("POST");
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = c.getOutputStream()) { out.write(req.toString().getBytes(StandardCharsets.UTF_8)); }
                int code = c.getResponseCode();
                InputStream in = code / 100 == 2 ? c.getInputStream() : c.getErrorStream();
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                if (in != null) try (InputStream i = in) { byte[] b = new byte[8192]; for (int n; (n = i.read(b)) > 0; ) o.write(b, 0, n); }
                String s = o.toString("UTF-8");
                JSONObject j = new JSONObject(s.isEmpty() ? "{}" : s);
                if (code / 100 != 2) throw new IOException(j.optString("error", "HTTP " + code) + (j.optString("detail").isEmpty() ? "" : ": " + j.optString("detail")));
                main.post(() -> { if (!isFinishing()) ok.on(j); });
            } catch (Exception e) {
                String why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                main.post(() -> { if (!isFinishing()) fail.on(why); });
            }
        }, "arc-words-api").start();
    }

    /* ================= handwriting pad ================= */

    /** A small writing field: finger or pen, smooth strokes, snapshot as JPEG of just the ink. */
    static final class InkPad extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private boolean empty = true;
        private float lx, ly;

        InkPad(Context c, int ink, float width) {
            super(c);
            p.setColor(ink);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(width);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        void clear() { path.reset(); empty = true; invalidate(); }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    getParent().requestDisallowInterceptTouchEvent(true);
                    path.moveTo(x, y);
                    path.lineTo(x + 0.1f, y);
                    lx = x; ly = y;
                    empty = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    for (int h = 0; h < e.getHistorySize(); h++) step(e.getHistoricalX(h), e.getHistoricalY(h));
                    step(x, y);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    path.lineTo(x, y);
                    getParent().requestDisallowInterceptTouchEvent(false);
                    break;
                default:
                    return true;
            }
            invalidate();
            return true;
        }

        private void step(float x, float y) {
            path.quadTo(lx, ly, (x + lx) / 2, (y + ly) / 2);
            lx = x; ly = y;
        }

        @Override
        protected void onDraw(Canvas c) { c.drawPath(path, p); }

        /** Black ink on white, cropped to the writing, or null if nothing is written. */
        String jpeg() {
            if (empty) return null;
            RectF b = new RectF();
            path.computeBounds(b, true);
            float pad = p.getStrokeWidth() * 6;
            b.inset(-pad, -pad);
            float k = Math.min(1.5f, 1200f / Math.max(1, Math.max(b.width(), b.height())));
            int w = Math.max(32, Math.round(b.width() * k)), h = Math.max(32, Math.round(b.height() * k));
            Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            c.drawColor(0xFFFFFFFF);
            c.scale(k, k);
            c.translate(-b.left, -b.top);
            Paint q = new Paint(p);
            q.setColor(0xFF000000);
            c.drawPath(path, q);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            bm.compress(Bitmap.CompressFormat.JPEG, 85, o);
            bm.recycle();
            return "data:image/jpeg;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
        }
    }

    /* ================= small helpers ================= */

    private interface OnText { void on(String t); }

    private static TextWatcher watcher(OnText f) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { f.on(e.toString()); }
        };
    }

    private String dayText(long day) {
        long d = day - today();
        return d <= 0 ? L.t("heute") : d == 1 ? L.t("morgen") : L.t("in") + " " + d + " " + L.t("Tagen");
    }

    private TextView label(String s) {
        TextView l = mono(10, ink3);
        l.setText(s);
        l.setLetterSpacing(0.15f);
        l.setPadding(0, dp(4), 0, dp(4));
        return l;
    }

    private TextView hint(String s) {
        TextView t = text(15, ink2, false);
        t.setText(s);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(0, dp(6), 0, dp(10));
        return t;
    }

    private TextView button(String s) {
        TextView t = text(16, bg, true);
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        t.setBackground(box(ink, ink, 8));
        return t;
    }

    private LinearLayout cardBox() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        c.setBackground(box(card, line, 8));
        c.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return c;
    }

    private GradientDrawable box(int fill, int stroke, int r) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setStroke(Math.max(1, dp(1)), stroke);
        d.setCornerRadius(dp(r));
        return d;
    }

    private TextView pill(String s, boolean on) {
        TextView t = mono(12, on ? bg : ink);
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), dp(9), dp(14), dp(9));
        GradientDrawable d = new GradientDrawable();
        d.setColor(on ? ink : card);
        d.setStroke(dp(1), on ? ink : line);
        d.setCornerRadius(dp(20));
        t.setBackground(d);
        return t;
    }

    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(ink3);
        e.setTextColor(ink);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setSingleLine(true);
        return e;
    }

    private TextView text(float sp, int col, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(col);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    private TextView mono(float sp, int col) {
        TextView t = text(sp, col, true);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        return t;
    }

    private LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(l, t, r, b);
        return p;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
