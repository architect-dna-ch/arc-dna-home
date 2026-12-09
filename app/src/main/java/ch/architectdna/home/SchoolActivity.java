package ch.architectdna.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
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
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Pattern;

/**
 * ARC Plan – one calm overview of school: what's now, what's next, which tests are coming and
 * where the grades stand. Lessons and dates come from calendar (iCal) links that Schulnetz and the
 * campus Moodle both offer; grades are typed in by hand (Schulnetz has no interface for them).
 * The links carry a personal key, so they stay on this device only.
 */
public class SchoolActivity extends Activity {

    static final class Ev {
        long start, end;
        boolean allDay;
        String title = "", where = "", meta = "";
    }

    private static final Pattern EXAM = Pattern.compile(
        "(?i)(prüfung|pruefung|\\btest|exam|\\blb\\b|lernkontrolle|klausur|abgabe|deadline|fällig|faellig|\\bdue\\b|einsendeschluss|präsentation|vortrag|quiz)");
    private static final String SCHULNETZ = "https://schulnetz.wksbern.ch/";
    private static final String CAMPUS = "https://www.campuswks.ch/";

    private SharedPreferences prefs;
    private int bg, card, line, ink, ink2, ink3, accent;
    private LinearLayout col, body;
    private final List<Ev> events = new ArrayList<>();
    private String tab = "woche";
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean loading;

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        prefs = getSharedPreferences("school", MODE_PRIVATE);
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
        tab = prefs.getString("tab", "woche");

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(bg);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(44), dp(20), dp(36));
        col.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(dp(20), in.getSystemWindowInsetTop() + dp(16), dp(20), in.getSystemWindowInsetBottom() + dp(24));
            return in;
        });
        sv.addView(col);
        setContentView(sv);

        readCache();
        render();
        ExamReceiver.schedule(this);
        ExamReceiver.schedulePlace(this);
        if (android.os.Build.VERSION.SDK_INT >= 33 && ExamReceiver.enabled(this) && !feeds().isEmpty()
            && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 9);
        if (System.currentTimeMillis() - prefs.getLong("fetched", 0) > 30 * 60_000L) refresh(false);
    }

    /* ---------------- layout ---------------- */

    private void render() {
        col.removeAllViews();

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView tag = mono(11, accent);
        tag.setText(L.t("— ARC PLAN"));
        tag.setLetterSpacing(0.2f);
        head.addView(tag, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView sync = pill(loading ? "…" : "↻", false);
        sync.setOnClickListener(v -> refresh(true));
        head.addView(sync);
        TextView x = pill("✕", false);
        x.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(-2, -2);
        xl.setMargins(dp(8), 0, 0, 0);
        head.addView(x, xl);
        col.addView(head);

        TextView title = text(32, ink, true);
        title.setText(L.t("Dein Überblick"));
        title.setLetterSpacing(-0.03f);
        title.setPadding(0, dp(10), 0, dp(14));
        col.addView(title);

        col.addView(summary());

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout tabs = new LinearLayout(this);
        String[][] all = {{"woche", L.t("WOCHE")}, {"pruef", L.t("PRÜFUNGEN")}, {"noten", L.t("NOTEN")}, {"log", L.t("📓 LOG")}, {"quellen", L.t("QUELLEN")}};
        for (String[] t : all) {
            TextView b = pill(t[1], t[0].equals(tab));
            b.setOnClickListener(v -> {
                tab = t[0];
                prefs.edit().putString("tab", tab).apply();
                render();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(0, 0, dp(8), 0);
            tabs.addView(b, lp);
        }
        hs.addView(tabs);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2);
        hl.setMargins(0, dp(18), 0, dp(10));
        col.addView(hs, hl);

        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        col.addView(body);
        switch (tab) {
            case "pruef": exams(); break;
            case "noten": grades(); break;
            case "log": log(); break;
            case "quellen": sources(); break;
            default: week();
        }
    }

    /** The three things that matter at a glance: now / next, the next test, the grade average. */
    private View summary() {
        LinearLayout c = cardBox();
        long now = System.currentTimeMillis();
        Ev cur = null, next = null;
        for (Ev e : events) {
            if (e.allDay) continue;
            if (e.start <= now && e.end > now && cur == null) cur = e;
            if (e.start > now && (next == null || e.start < next.start)) next = e;
        }
        if (cur != null) c.addView(row(L.t("JETZT"), cur.title + where(cur) + " · " + L.t("bis") + " " + hm(cur.end), ink));
        if (next != null) c.addView(row(L.t("ALS NÄCHSTES"), next.title + where(next) + " · " + when(next.start), ink));
        Ev exam = null;
        for (Ev e : events) if (e.end > now && isExam(e) && (exam == null || e.start < exam.start)) exam = e;
        if (exam != null) c.addView(row(L.t("NÄCHSTE PRÜFUNG"), exam.title + " · " + days(exam.start), accent));
        double[] avg = overall();
        if (avg[2] > 0) {
            String s = L.t("Schnitt") + " " + fmt(avg[0]) + (avg[1] > 0 ? " · " + (int) avg[1] + " " + L.t("ungenügend") : " · " + L.t("alles genügend"));
            c.addView(row(L.t("NOTEN"), s, avg[1] > 0 ? accent : ink));
        }
        if (c.getChildCount() == 0) {
            TextView t = text(15, ink2, false);
            t.setText(events.isEmpty() && feeds().isEmpty()
                ? L.t("Noch leer. Unter QUELLEN deinen Schulnetz- oder Campus-Kalender verbinden, unter NOTEN die erste Note eintragen.")
                : L.t("Gerade nichts los. Gönn dir die Pause."));
            c.addView(t);
        }
        return c;
    }

    private void week() {
        long now = System.currentTimeMillis();
        Calendar day = Calendar.getInstance();
        day.set(Calendar.HOUR_OF_DAY, 0); day.set(Calendar.MINUTE, 0); day.set(Calendar.SECOND, 0); day.set(Calendar.MILLISECOND, 0);
        boolean any = false;
        for (int d = 0; d < 7; d++) {
            long from = day.getTimeInMillis();
            day.add(Calendar.DAY_OF_MONTH, 1);
            long to = day.getTimeInMillis();
            List<Ev> list = new ArrayList<>();
            for (Ev e : events) if (e.start < to && e.end > from && (d > 0 || e.end > now)) list.add(e);
            if (list.isEmpty()) continue;
            any = true;
            TextView h = mono(11, d == 0 ? accent : ink3);
            h.setText((d == 0 ? L.t("HEUTE") : d == 1 ? L.t("MORGEN") : new SimpleDateFormat("EEEE d. MMM", Locale.GERMAN).format(from)).toUpperCase(Locale.GERMAN));
            h.setLetterSpacing(0.15f);
            h.setPadding(0, dp(14), 0, dp(6));
            body.addView(h);
            LinearLayout c = cardBox();
            for (Ev e : list) c.addView(eventRow(e));
            body.addView(c);
        }
        if (!any) body.addView(hint(feeds().isEmpty()
            ? L.t("Kein Kalender verbunden – unter QUELLEN geht's in einer Minute.")
            : L.t("Diese Woche keine Termine im Kalender.")));
    }

    private void exams() {
        TextView alarm = mono(11, ink2);
        alarm.setText(ExamReceiver.enabled(this)
            ? L.t("🔔 ALARM 14 · 7 · 3 · 1 TAG VORHER + 20 MIN LERNEN UM 18:30 · AN") + (ExamReceiver.streak(this) > 0 ? "  🔥 " + ExamReceiver.streak(this) : "")
            : L.t("🔕 PRÜFUNGS-ALARM · AUS — tippen zum Einschalten"));
        alarm.setPadding(0, dp(4), 0, dp(12));
        alarm.setOnClickListener(v -> {
            prefs.edit().putBoolean("examAlarm", !ExamReceiver.enabled(this)).apply();
            ExamReceiver.schedule(this);
            if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 9);
            render();
        });
        body.addView(alarm);
        TextView place = mono(11, ink2);
        int pm = ExamReceiver.placeMin(this);
        String hhmm = String.format(Locale.ROOT, "%02d:%02d", pm / 60, pm % 60);
        place.setText(ExamReceiver.placeOn(this)
            ? L.t("📍 LERNORT SCHULHAUS UM ") + hhmm + L.t(" AN SCHULFREIEN TAGEN · AN") + (ExamReceiver.placeStreak(this) > 0 ? "  🔥 " + ExamReceiver.placeStreak(this) : "")
                + L.t("  (lange drücken = Zeit)")
            : L.t("📍 LERNORT-WECKER · AUS — tippen zum Einschalten"));
        place.setPadding(0, 0, 0, dp(12));
        place.setOnClickListener(v -> {
            prefs.edit().putBoolean("placeOn", !ExamReceiver.placeOn(this)).apply();
            ExamReceiver.schedulePlace(this);
            render();
        });
        place.setOnLongClickListener(v -> {
            new android.app.TimePickerDialog(this, (tp, h, m) -> {
                prefs.edit().putInt("placeMin", h * 60 + m).putBoolean("placeOn", true).apply();
                ExamReceiver.schedulePlace(this);
                render();
            }, pm / 60, pm % 60, true).show();
            return true;
        });
        body.addView(place);
        TextView guard = mono(11, ink2);
        int gf = LearnGuard.fromMin(this), gt = LearnGuard.toMin(this);
        guard.setText(LearnGuard.on(this)
            ? String.format(Locale.ROOT, L.t("🛡 LERN-GRENZE %02d:%02d–%02d:%02d · %d MIN ANDERE APPS · AN  (lange drücken = Minuten)"),
                gf / 60, gf % 60, gt / 60, gt % 60, LearnGuard.limitMin(this))
            : L.t("🛡 LERN-GRENZE · AUS — tippen zum Einschalten"));
        guard.setPadding(0, 0, 0, dp(12));
        guard.setOnClickListener(v -> {
            LearnGuard.prefs(this).edit().putBoolean("on", !LearnGuard.on(this)).apply();
            render();
        });
        guard.setOnLongClickListener(v -> {
            String[] opts = {"5", "10", "15", "20", "30"};
            new AlertDialog.Builder(this).setTitle(L.t("Minuten in anderen Apps, bis es dunkel wird"))
                .setItems(opts, (d, i) -> { LearnGuard.prefs(this).edit().putInt("limit", Integer.parseInt(opts[i])).apply(); render(); })
                .show();
            return true;
        });
        body.addView(guard);
        TextView pause = mono(11, ink2);
        pause.setText(LearnGuard.breaksOn(this) ? L.t("☕ PAUSEN-WECKER · NACH 45 MIN BILDSCHIRM · AN") : L.t("☕ PAUSEN-WECKER · AUS — tippen zum Einschalten"));
        pause.setPadding(0, 0, 0, dp(12));
        pause.setOnClickListener(v -> { LearnGuard.prefs(this).edit().putBoolean("breaks", !LearnGuard.breaksOn(this)).apply(); render(); });
        body.addView(pause);
        TextView addEx = pill(L.t("+ PRÜFUNG EINTRAGEN"), false);
        addEx.setOnClickListener(v -> addExam());
        body.addView(addEx);
        body.addView(hint(L.t("Eigene Einträge: lange drücken = löschen.")));
        long now = System.currentTimeMillis(), until = now + 90L * 86_400_000L;
        List<Ev> list = new ArrayList<>();
        for (Ev e : events) if (e.end > now && e.start < until && isExam(e)) list.add(e);
        if (list.isEmpty()) {
            body.addView(hint(L.t("Keine Prüfungen oder Abgaben in den nächsten 90 Tagen gefunden. (Erkannt werden Termine mit Prüfung, Test, LB, Abgabe, fällig …)")));
            return;
        }
        LinearLayout c = cardBox();
        for (Ev e : list) {
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, dp(8), 0, dp(8));
            TextView d = mono(13, daysLeft(e.start) <= 3 ? accent : ink2);
            d.setText(days(e.start));
            d.setMinWidth(dp(96));
            r.addView(d);
            TextView t = text(16, ink, false);
            t.setText(e.title + "\n");
            t.append(span(new SimpleDateFormat("EEE d.M.", Locale.GERMAN).format(e.start) + (e.allDay ? "" : " · " + hm(e.start)) + where(e)));
            r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
            int mi = e.meta.indexOf("manual#");
            if (mi >= 0) {
                int idx = Integer.parseInt(e.meta.substring(mi + 7).trim());
                t.append("  ✎");
                r.setOnLongClickListener(v -> {
                    new AlertDialog.Builder(this).setTitle(e.title + L.t(" löschen?"))
                        .setPositiveButton(L.t("Löschen"), (d2, w2) -> {
                            org.json.JSONArray a = manualExams(this), keep = new org.json.JSONArray();
                            for (int k = 0; k < a.length(); k++) if (k != idx) keep.put(a.opt(k));
                            saveManualExams(this, keep);
                            examsChanged();
                        })
                        .setNegativeButton(L.t("Abbrechen"), null).show();
                    return true;
                });
            }
            c.addView(r);
        }
        body.addView(c);
    }

    /* ---------------- grades (Swiss 1–6) ---------------- */

    private JSONObject gradeData() {
        try { return new JSONObject(prefs.getString("grades", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    private void saveGrades(JSONObject o) { prefs.edit().putString("grades", o.toString()).apply(); }

    /** [average, insufficient subjects, subjects] over the subject averages. */
    private double[] overall() {
        JSONObject g = gradeData();
        double sum = 0; int n = 0, bad = 0;
        for (java.util.Iterator<String> it = g.keys(); it.hasNext(); ) {
            double a = avg(g.optJSONArray(it.next()));
            if (a <= 0) continue;
            sum += a; n++;
            if (round5(a) < 4) bad++;
        }
        return new double[]{n == 0 ? 0 : sum / n, bad, n};
    }

    private static double avg(JSONArray a) {
        if (a == null) return 0;
        double s = 0, w = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONArray g = a.optJSONArray(i);
            if (g == null) continue;
            s += g.optDouble(0) * g.optDouble(1, 1);
            w += g.optDouble(1, 1);
        }
        return w == 0 ? 0 : s / w;
    }

    private void grades() {
        TextView add = pill(L.t("+ NOTE EINTRAGEN"), true);
        add.setOnClickListener(v -> addGrade(null));
        body.addView(add);
        JSONObject g = gradeData();
        List<String> subjects = new ArrayList<>();
        for (java.util.Iterator<String> it = g.keys(); it.hasNext(); ) subjects.add(it.next());
        Collections.sort(subjects, String.CASE_INSENSITIVE_ORDER);
        if (subjects.isEmpty()) {
            body.addView(hint(L.t("Schulnetz hat keine Schnittstelle für Noten – trag sie hier kurz ein (10 Sekunden pro Note). Dann siehst du jederzeit den Schnitt und was du an der nächsten Prüfung brauchst.")));
            return;
        }
        for (String sub : subjects) {
            JSONArray arr = g.optJSONArray(sub);
            double a = avg(arr);
            LinearLayout c = cardBox();
            LinearLayout top = new LinearLayout(this);
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = text(18, ink, true);
            name.setText(sub);
            top.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView av = mono(18, round5(a) < 4 ? accent : ink);
            av.setText(fmt(a));
            top.addView(av);
            c.addView(top);

            LinearLayout chips = new LinearLayout(this);
            chips.setPadding(0, dp(8), 0, dp(4));
            for (int i = 0; arr != null && i < arr.length(); i++) {
                JSONArray one = arr.optJSONArray(i);
                if (one == null) continue;
                final int idx = i;
                double w = one.optDouble(1, 1);
                TextView chip = pill(fmt(one.optDouble(0)) + (w != 1 ? " ×" + fmt(w) : ""), false);
                chip.setOnLongClickListener(v -> {
                    new AlertDialog.Builder(this).setMessage(L.t("Diese Note löschen?"))
                        .setPositiveButton(L.t("Löschen"), (d, k) -> {
                            JSONObject all = gradeData();
                            JSONArray cur = all.optJSONArray(sub);
                            if (cur != null) cur.remove(idx);
                            try { if (cur == null || cur.length() == 0) all.remove(sub); else all.put(sub, cur); } catch (Exception ignored) { }
                            saveGrades(all);
                            render();
                        }).setNegativeButton(L.t("Abbrechen"), null).show();
                    return true;
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.setMargins(0, 0, dp(6), 0);
                chips.addView(chip, lp);
            }
            TextView plus = pill("+", false);
            plus.setOnClickListener(v -> addGrade(sub));
            chips.addView(plus);
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.addView(chips);
            c.addView(hs);

            TextView need = text(14, ink2, false);
            need.setText(L.t("Zeugnis") + " ≈ " + fmt(round5(a)) + " · " + needFor(arr, a));
            c.addView(need);
            body.addView(c);
        }
        TextView note = text(12, ink3, false);
        note.setText(L.t("Lange drücken auf eine Note = löschen. Zeugnis gerundet auf halbe Noten."));
        note.setPadding(0, dp(10), 0, 0);
        body.addView(note);
    }

    /** What the next grade (weight 1) has to be to reach the next half-grade step, or to stay ≥ 4. */
    private String needFor(JSONArray arr, double a) {
        double s = 0, w = 0;
        for (int i = 0; arr != null && i < arr.length(); i++) {
            JSONArray g = arr.optJSONArray(i);
            if (g == null) continue;
            s += g.optDouble(0) * g.optDouble(1, 1);
            w += g.optDouble(1, 1);
        }
        double target = round5(a) < 4 ? 3.75 : Math.min(5.75, round5(a) + 0.25);   // .75 rounds up to the next half
        double need = target * (w + 1) - s;
        String goal = fmt(target + 0.25);
        if (need <= 1) return L.t("für") + " " + goal + " " + L.t("reicht jede Note");
        if (need > 6) return L.t("für") + " " + goal + " " + L.t("braucht es mehr als eine Note");
        return L.t("für") + " " + goal + " " + L.t("brauchst du nächstes Mal") + " " + fmt(Math.ceil(need * 10) / 10);
    }

    private void addGrade(String subject) {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        EditText sub = field(L.t("Fach (z. B. Mathematik)"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        if (subject != null) sub.setText(subject);
        EditText val = field(L.t("Note (1–6, z. B. 4.5)"), InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        EditText wt = field(L.t("Gewicht (leer = 1)"), InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        f.addView(sub);
        f.addView(val);
        f.addView(wt);
        new AlertDialog.Builder(this).setTitle(L.t("Note eintragen")).setView(f)
            .setPositiveButton(L.t("Speichern"), (d, i) -> {
                String s = sub.getText().toString().trim();
                double v = num(val.getText().toString(), -1), w = num(wt.getText().toString(), 1);
                if (s.isEmpty() || v < 1 || v > 6 || w <= 0) {
                    Toast.makeText(this, L.t("Fach und eine Note zwischen 1 und 6 angeben"), Toast.LENGTH_SHORT).show();
                    return;
                }
                JSONObject all = gradeData();
                try {
                    JSONArray arr = all.optJSONArray(s);
                    if (arr == null) arr = new JSONArray();
                    arr.put(new JSONArray().put(v).put(w));
                    all.put(s, arr);
                } catch (Exception ignored) { }
                saveGrades(all);
                tab = "noten";
                render();
            }).setNegativeButton(L.t("Abbrechen"), null).show();
    }

    /* ---------------- 📓 Unterrichts-Log: dated facts, kept only on this phone ---------------- */

    private static final String[] KINDS = {"Vorfall", "Abmachung", "Gespräch", "Nachgeholt"};

    private JSONArray logData() {
        try { return new JSONArray(prefs.getString("ulog", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private void log() {
        LinearLayout top = new LinearLayout(this);
        TextView add = pill(L.t("+ EINTRAG"), true);
        add.setOnClickListener(v -> addLog());
        top.addView(add);
        TextView exp = pill(L.t("⇪ EXPORT"), false);
        exp.setOnClickListener(v -> exportLog());
        LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(-2, -2);
        el.setMargins(dp(8), 0, 0, 0);
        top.addView(exp, el);
        TextView here = pill(ExamReceiver.checkedInToday(this) ? L.t("📍 HEUTE DA ✓") : L.t("📍 BIN DA"), false);
        here.setOnClickListener(v -> {
            ExamReceiver.checkIn(this);
            render();
        });
        LinearLayout.LayoutParams hl2 = new LinearLayout.LayoutParams(-2, -2);
        hl2.setMargins(dp(8), 0, 0, 0);
        top.addView(here, hl2);
        body.addView(top);
        JSONArray a = logData();
        if (a.length() == 0) {
            body.addView(hint(L.t("Nach jeder Lektion, in der etwas war: 10 Sekunden. Nur Fakten – was passiert ist, was es für dich bedeutet, was abgemacht wurde. Bleibt nur auf diesem Gerät.")));
            return;
        }
        SimpleDateFormat df = new SimpleDateFormat("EEE dd.MM.yyyy HH:mm", Locale.GERMAN);
        for (int i = a.length() - 1; i >= 0; i--) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            final int idx = i;
            LinearLayout c = cardBox();
            TextView h = mono(10, ink3);
            h.setText(df.format(o.optLong("t")) + " · " + o.optString("kind").toUpperCase(Locale.GERMAN)
                + (o.optString("sub").isEmpty() ? "" : " · " + o.optString("sub")) + (o.optBoolean("beleg") ? " · 📎 BELEG" : ""));
            h.setLetterSpacing(0.1f);
            c.addView(h);
            TextView w = text(16, ink, true);
            w.setText(o.optString("was"));
            w.setPadding(0, dp(4), 0, 0);
            c.addView(w);
            if (!o.optString("folge").isEmpty()) {
                TextView f = text(14, ink2, false);
                f.setText("→ " + o.optString("folge"));
                c.addView(f);
            }
            c.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this).setMessage(L.t("Diesen Eintrag löschen?"))
                    .setPositiveButton(L.t("Löschen"), (d, k) -> {
                        JSONArray cur = logData();
                        cur.remove(idx);
                        prefs.edit().putString("ulog", cur.toString()).apply();
                        render();
                    }).setNegativeButton(L.t("Abbrechen"), null).show();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, dp(10), 0, 0);
            body.addView(c, lp);
        }
        TextView note = text(12, ink3, false);
        note.setText(L.t("Lange drücken = löschen. EXPORT teilt alles als Text (z. B. an dich per Mail – so hat es ein Datum ausserhalb des Handys)."));
        note.setPadding(0, dp(10), 0, 0);
        body.addView(note);
    }

    private void addLog() {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        final int[] kind = {0};
        LinearLayout kinds = new LinearLayout(this);
        List<TextView> kv = new ArrayList<>();
        for (int i = 0; i < KINDS.length; i++) {
            final int k = i;
            TextView t = pill(L.t(KINDS[i]), i == 0);
            kv.add(t);
            t.setOnClickListener(v -> {
                kind[0] = k;
                for (int j = 0; j < kv.size(); j++) {
                    TextView x = kv.get(j);
                    TextView fresh = pill(x.getText().toString(), j == k);
                    x.setBackground(fresh.getBackground());
                    x.setTextColor(fresh.getCurrentTextColor());
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(0, 0, dp(6), 0);
            kinds.addView(t, lp);
        }
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(kinds);
        f.addView(hs);
        EditText sub = field(L.t("Fach / Lehrperson"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        long now = System.currentTimeMillis();
        Ev last = null;                                           // the lesson that is on or just ended
        for (Ev e : events) if (!e.allDay && e.start <= now && e.start > now - 4 * 3_600_000L && (last == null || e.start > last.start)) last = e;
        if (last != null) sub.setText(last.title);
        EditText was = field(L.t("Was ist passiert? (nur Fakten)"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        was.setSingleLine(false);
        was.setMinLines(2);
        EditText folge = field(L.t("Folge für mich (optional)"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        folge.setSingleLine(false);
        android.widget.CheckBox beleg = new android.widget.CheckBox(this);
        beleg.setText(L.t("Beleg vorhanden (Mail / Teams-Screenshot)"));
        beleg.setTextColor(ink2);
        f.addView(sub);
        f.addView(was);
        f.addView(folge);
        f.addView(beleg);
        new AlertDialog.Builder(this).setTitle(L.t("📓 Log-Eintrag")).setView(f)
            .setPositiveButton(L.t("Speichern"), (d, i) -> {
                String w = was.getText().toString().trim();
                if (w.isEmpty()) { Toast.makeText(this, L.t("Kurz schreiben, was passiert ist"), Toast.LENGTH_SHORT).show(); return; }
                try {
                    JSONArray a = logData();
                    a.put(new JSONObject().put("t", now).put("kind", KINDS[kind[0]]).put("sub", sub.getText().toString().trim())
                        .put("was", w).put("folge", folge.getText().toString().trim()).put("beleg", beleg.isChecked()));
                    prefs.edit().putString("ulog", a.toString()).apply();
                } catch (Exception ignored) { }
                tab = "log";
                render();
            }).setNegativeButton(L.t("Abbrechen"), null).show();
    }

    private void exportLog() {
        JSONArray a = logData();
        if (a.length() == 0) { Toast.makeText(this, L.t("Noch keine Einträge"), Toast.LENGTH_SHORT).show(); return; }
        SimpleDateFormat df = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMAN);
        StringBuilder b = new StringBuilder(L.t("Unterrichts-Log")).append(" (").append(L.t("exportiert")).append(' ')
            .append(df.format(System.currentTimeMillis())).append(")\n\n");
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            b.append(df.format(o.optLong("t"))).append(" · ").append(o.optString("kind"));
            if (!o.optString("sub").isEmpty()) b.append(" · ").append(o.optString("sub"));
            if (o.optBoolean("beleg")) b.append(" · Beleg vorhanden");
            b.append("\n").append(o.optString("was")).append('\n');
            if (!o.optString("folge").isEmpty()) b.append("Folge: ").append(o.optString("folge")).append('\n');
            b.append('\n');
        }
        Intent s = new Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, L.t("Unterrichts-Log")).putExtra(Intent.EXTRA_TEXT, b.toString());
        startActivity(Intent.createChooser(s, L.t("Log teilen")));
    }

    /* ---------------- sources ---------------- */

    private List<String> feeds() {
        List<String> out = new ArrayList<>();
        for (String s : prefs.getString("feeds", "").split("\n")) if (!s.trim().isEmpty()) out.add(s.trim());
        return out;
    }

    private void sources() {
        body.addView(hint(L.t("Schulnetz: einloggen → Agenda / Termine → „Kalender abonnieren“ bzw. iCal-Link kopieren.\nCampus (Moodle): Kalender → „Kalender exportieren“ → „Kalender-URL abrufen“ → kopieren.\nDen Link hier einfügen. Er enthält einen persönlichen Schlüssel und bleibt nur auf diesem Gerät.")));
        LinearLayout links = new LinearLayout(this);
        TextView a = pill(L.t("SCHULNETZ ÖFFNEN"), false);
        a.setOnClickListener(v -> open(SCHULNETZ));
        TextView b = pill(L.t("CAMPUS ÖFFNEN"), false);
        b.setOnClickListener(v -> open(CAMPUS));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, dp(6), dp(8), dp(12));
        links.addView(a, lp);
        links.addView(b, new LinearLayout.LayoutParams(lp));
        body.addView(links);

        TextView add = pill(L.t("+ KALENDER-LINK EINFÜGEN"), true);
        add.setOnClickListener(v -> {
            EditText in = field("https://…/….ics", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence clip = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                if (clip != null && clip.toString().trim().matches("(?i)(https?|webcal)://\\S+")) in.setText(clip.toString().trim());
            }
            LinearLayout w = new LinearLayout(this);
            w.setPadding(dp(20), dp(8), dp(20), 0);
            w.addView(in, new LinearLayout.LayoutParams(-1, -2));
            new AlertDialog.Builder(this).setTitle(L.t("Kalender verbinden")).setView(w)
                .setPositiveButton(L.t("Verbinden"), (d, i) -> {
                    String u = in.getText().toString().trim().replaceFirst("(?i)^webcal://", "https://");
                    if (!u.matches("(?i)https?://\\S+")) { Toast.makeText(this, L.t("Das ist kein Link"), Toast.LENGTH_SHORT).show(); return; }
                    List<String> f = feeds();
                    if (!f.contains(u)) f.add(u);
                    prefs.edit().putString("feeds", android.text.TextUtils.join("\n", f)).apply();
                    refresh(true);
                }).setNegativeButton(L.t("Abbrechen"), null).show();
        });
        body.addView(add);

        List<String> f = feeds();
        if (f.isEmpty()) return;
        LinearLayout c = cardBox();
        for (String u : f) {
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, dp(6), 0, dp(6));
            TextView t = text(14, ink, false);
            Uri p = Uri.parse(u);
            t.setText((p.getHost() == null ? u : p.getHost()) + "  ·  " + L.t("verbunden"));
            r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView del = pill("✕", false);
            del.setOnClickListener(v -> {
                List<String> left = feeds();
                left.remove(u);
                prefs.edit().putString("feeds", android.text.TextUtils.join("\n", left)).apply();
                refresh(true);
            });
            r.addView(del);
            c.addView(r);
        }
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
        cl.setMargins(0, dp(12), 0, 0);
        body.addView(c, cl);
        long at = prefs.getLong("fetched", 0);
        if (at > 0) {
            TextView t = text(12, ink3, false);
            t.setText(L.t("Zuletzt geholt") + ": " + new SimpleDateFormat("d.M. HH:mm", Locale.GERMAN).format(at) + "  ·  " + events.size() + " " + L.t("Termine"));
            t.setPadding(0, dp(8), 0, 0);
            body.addView(t);
        }
    }

    /* ---------------- fetching + iCal ---------------- */

    private void refresh(boolean manual) {
        if (loading) return;
        List<String> f = feeds();
        loading = true;
        render();
        new Thread(() -> {
            int ok = 0;
            for (int i = 0; i < f.size(); i++) {
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(f.get(i)).openConnection();
                    c.setConnectTimeout(15_000);
                    c.setReadTimeout(20_000);
                    c.setInstanceFollowRedirects(true);
                    c.setRequestProperty("User-Agent", "ARC-Plan");
                    if (c.getResponseCode() / 100 != 2) continue;
                    try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(cache(i))) {
                        byte[] b = new byte[16384];
                        for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
                    }
                    ok++;
                } catch (Exception ignored) { }
            }
            for (int i = f.size(); i < 20; i++) cache(i).delete();       // links removed
            final int got = ok;
            main.post(() -> {
                loading = false;
                if (got > 0) prefs.edit().putLong("fetched", System.currentTimeMillis()).apply();
                readCache();
                render();
                if (manual && !f.isEmpty()) Toast.makeText(this, got == f.size() ? L.t("Aktualisiert") : got + "/" + f.size() + " " + L.t("Kalender geholt – Link prüfen"), Toast.LENGTH_SHORT).show();
            });
        }, "arc-school-fetch").start();
    }

    private File cache(int i) { return new File(getFilesDir(), "school_" + i + ".ics"); }

    private void readCache() {
        events.clear();
        events.addAll(load(this));
    }

    /** All cached calendar entries, sorted, duplicates removed (also used by the exam alarm). */
    static List<Ev> load(android.content.Context ctx) {
        List<Ev> events = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            File f = new File(ctx.getFilesDir(), "school_" + i + ".ics");
            if (!f.exists()) continue;
            try (FileInputStream in = new FileInputStream(f)) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] b = new byte[16384];
                for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
                events.addAll(parse(new String(o.toByteArray(), StandardCharsets.UTF_8)));
            } catch (Exception ignored) { }
        }
        // own entries, unless the school feed already has that exam on the same day
        java.text.SimpleDateFormat day = new java.text.SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        for (Ev m : manualEvents(ctx)) {
            String key = m.title.split("[ \\-]")[0].toLowerCase(Locale.ROOT), d = day.format(m.start);
            boolean dup = false;
            for (Ev e : events) if (isExam(e) && day.format(e.start).equals(d) && e.title.toLowerCase(Locale.ROOT).startsWith(key)) { dup = true; break; }
            if (!dup) events.add(m);
        }
        Collections.sort(events, (a, b) -> Long.compare(a.start, b.start));
        // the same lesson from two feeds once only
        Set<String> seen = new HashSet<>();
        for (java.util.Iterator<Ev> it = events.iterator(); it.hasNext(); ) {
            Ev e = it.next();
            if (!seen.add(e.start + "|" + e.title)) it.remove();
        }
        return events;
    }

    /** Exams typed in by hand: [{t, d:"yyyy-MM-dd", h:"HH:mm" or ""}]. The first run seeds the known ones. */
    static org.json.JSONArray manualExams(android.content.Context ctx) {
        android.content.SharedPreferences p = ctx.getSharedPreferences("school", MODE_PRIVATE);
        try {
            if (!p.getBoolean("examSeed1", false)) {
                org.json.JSONArray a = new org.json.JSONArray(p.getString("manualExams", "[]"));
                a.put(new org.json.JSONObject().put("t", "FRW Test 3").put("d", "2026-12-14").put("h", ""));
                a.put(new org.json.JSONObject().put("t", "TU Test 2").put("d", "2026-12-15").put("h", ""));
                p.edit().putString("manualExams", a.toString()).putBoolean("examSeed1", true).apply();
            }
            if (!p.getBoolean("examSeed2", false)) {          // from the schulNetz Prüfungsplan, January 2027
                org.json.JSONArray a = new org.json.JSONArray(p.getString("manualExams", "[]"));
                a.put(new org.json.JSONObject().put("t", "FRW Prüfung").put("d", "2027-01-11").put("h", "10:30"));
                a.put(new org.json.JSONObject().put("t", "WR Prüfung").put("d", "2027-01-11").put("h", "13:50"));
                a.put(new org.json.JSONObject().put("t", "TU Prüfung").put("d", "2027-01-12").put("h", "14:50"));
                a.put(new org.json.JSONObject().put("t", "WR Prüfung").put("d", "2027-01-18").put("h", "13:50"));
                a.put(new org.json.JSONObject().put("t", "Französisch Prüfung").put("d", "2027-01-19").put("h", "07:45"));
                p.edit().putString("manualExams", a.toString()).putBoolean("examSeed2", true).apply();
            }
            return new org.json.JSONArray(p.getString("manualExams", "[]"));
        } catch (Exception e) { return new org.json.JSONArray(); }
    }

    static void saveManualExams(android.content.Context ctx, org.json.JSONArray a) {
        ctx.getSharedPreferences("school", MODE_PRIVATE).edit().putString("manualExams", a.toString()).apply();
    }

    private static List<Ev> manualEvents(android.content.Context ctx) {
        List<Ev> out = new ArrayList<>();
        org.json.JSONArray a = manualExams(ctx);
        for (int i = 0; i < a.length(); i++) {
            org.json.JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            try {
                String h = o.optString("h");
                Ev e = new Ev();
                e.title = o.optString("t");
                e.allDay = h.isEmpty();
                e.start = new SimpleDateFormat(e.allDay ? "yyyy-MM-dd" : "yyyy-MM-dd HH:mm", Locale.ROOT)
                    .parse(e.allDay ? o.optString("d") : o.optString("d") + " " + h).getTime();
                e.end = e.start + (e.allDay ? 86_400_000L : 90 * 60_000L);
                e.meta = "prüfung manual#" + i;
                out.add(e);
            } catch (Exception ignored) { }
        }
        return out;
    }

    private void addExam() {
        EditText name = new EditText(this);
        name.setHint(L.t("z. B. FRW Test 3"));
        new AlertDialog.Builder(this).setTitle(L.t("Prüfung eintragen")).setView(name)
            .setPositiveButton(L.t("Datum wählen"), (d, w) -> {
                String t = name.getText().toString().trim();
                if (t.isEmpty()) return;
                java.util.Calendar c = java.util.Calendar.getInstance();
                new android.app.DatePickerDialog(this, (v, y, m, day) -> {
                    String date = String.format(Locale.ROOT, "%04d-%02d-%02d", y, m + 1, day);
                    new AlertDialog.Builder(this).setTitle(t + " · " + day + "." + (m + 1) + ".")
                        .setPositiveButton(L.t("Uhrzeit"), (d2, w2) -> new android.app.TimePickerDialog(this,
                            (tv, hh, mm) -> storeExam(t, date, String.format(Locale.ROOT, "%02d:%02d", hh, mm)), 8, 0, true).show())
                        .setNegativeButton(L.t("Ohne Zeit"), (d2, w2) -> storeExam(t, date, ""))
                        .show();
                }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show();
            })
            .setNegativeButton(L.t("Abbrechen"), null).show();
    }

    private void storeExam(String t, String date, String h) {
        try {
            org.json.JSONArray a = manualExams(this);
            a.put(new org.json.JSONObject().put("t", t).put("d", date).put("h", h));
            saveManualExams(this, a);
        } catch (Exception ignored) { }
        examsChanged();
    }

    private void examsChanged() {
        readCache();
        ExamReceiver.schedule(this);
        render();
    }

    /** Downloads the feeds again (blocking, background thread only). Returns how many worked. */
    static int fetch(android.content.Context ctx, int timeoutMs) {
        android.content.SharedPreferences p = ctx.getSharedPreferences("school", MODE_PRIVATE);
        List<String> f = new ArrayList<>();
        for (String s : p.getString("feeds", "").split("\n")) if (!s.trim().isEmpty()) f.add(s.trim());
        int ok = 0;
        for (int i = 0; i < f.size(); i++) {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(f.get(i)).openConnection();
                c.setConnectTimeout(timeoutMs);
                c.setReadTimeout(timeoutMs);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", "ARC-Plan");
                if (c.getResponseCode() / 100 != 2) continue;
                File tmp = new File(ctx.getFilesDir(), "school_" + i + ".tmp");
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] b = new byte[16384];
                    for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
                }
                //noinspection ResultOfMethodCallIgnored
                tmp.renameTo(new File(ctx.getFilesDir(), "school_" + i + ".ics"));
                ok++;
            } catch (Exception ignored) { }
        }
        if (ok > 0) p.edit().putLong("fetched", System.currentTimeMillis()).apply();
        return ok;
    }

    static List<Ev> parse(String ics) {
        List<Ev> out = new ArrayList<>();
        String[] lines = ics.replace("\r\n", "\n").replace("\n ", "").replace("\n\t", "").split("\n");
        Ev e = null;
        String rrule = null;
        Set<Long> ex = new HashSet<>();
        long horizon = System.currentTimeMillis() + 120L * 86_400_000L, past = System.currentTimeMillis() - 14L * 86_400_000L;
        for (String l : lines) {
            if (l.startsWith("BEGIN:VEVENT")) { e = new Ev(); rrule = null; ex.clear(); continue; }
            if (e == null) continue;
            if (l.startsWith("END:VEVENT")) {
                if (e.start > 0) {
                    if (e.end <= e.start) e.end = e.start + (e.allDay ? 86_400_000L : 45 * 60_000L);
                    if (rrule != null && rrule.contains("FREQ=WEEKLY")) expandWeekly(e, rrule, ex, horizon, past, out);
                    else if (e.end > past && e.start < horizon) out.add(e);
                }
                e = null;
                continue;
            }
            int colon = l.indexOf(':');
            if (colon < 0) continue;
            String key = l.substring(0, colon), val = l.substring(colon + 1);
            String name = key.contains(";") ? key.substring(0, key.indexOf(';')) : key;
            switch (name) {
                case "SUMMARY": e.title = unescape(val); break;
                case "LOCATION": e.where = unescape(val); break;
                case "DESCRIPTION": case "CATEGORIES": e.meta += " " + unescape(val); break;
                case "DTSTART": e.start = time(key, val); e.allDay = val.length() == 8; break;
                case "DTEND": e.end = time(key, val); break;
                case "RRULE": rrule = val; break;
                case "EXDATE": for (String v : val.split(",")) ex.add(time(key, v)); break;
                default:
            }
        }
        return out;
    }

    private static void expandWeekly(Ev e, String rule, Set<Long> ex, long horizon, long past, List<Ev> out) {
        long until = Long.MAX_VALUE;
        int count = Integer.MAX_VALUE, interval = 1;
        for (String p : rule.split(";")) {
            if (p.startsWith("UNTIL=")) until = time("UNTIL", p.substring(6));
            else if (p.startsWith("COUNT=")) count = (int) num(p.substring(6), 200);
            else if (p.startsWith("INTERVAL=")) interval = Math.max(1, (int) num(p.substring(9), 1));
        }
        long len = e.end - e.start;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(e.start);
        for (int k = 0; k < count && k < 400; k++) {
            long s = c.getTimeInMillis();
            if (s > until || s > horizon) break;
            if (s + len > past && !ex.contains(s)) {
                Ev n = new Ev();
                n.start = s; n.end = s + len; n.allDay = e.allDay; n.title = e.title; n.where = e.where; n.meta = e.meta;
                out.add(n);
            }
            c.add(Calendar.WEEK_OF_YEAR, interval);
        }
    }

    /** 20261207T081500Z (UTC), 20261207T081500 with TZID (or local), 20261207 (all day, local). */
    private static long time(String key, String v) {
        try {
            v = v.trim();
            TimeZone tz = TimeZone.getDefault();
            int t = key.indexOf("TZID=");
            if (t >= 0) {
                String id = key.substring(t + 5);
                int semi = id.indexOf(';');
                if (semi >= 0) id = id.substring(0, semi);
                tz = TimeZone.getTimeZone(id.replace("\"", ""));
            }
            SimpleDateFormat f;
            if (v.length() == 8) f = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
            else if (v.endsWith("Z")) { f = new SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT); tz = TimeZone.getTimeZone("UTC"); }
            else f = new SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.ROOT);
            f.setTimeZone(v.length() == 8 ? TimeZone.getDefault() : tz);
            return f.parse(v).getTime();
        } catch (Exception x) {
            return 0;
        }
    }

    private static String unescape(String s) {
        return s.replace("\\n", " ").replace("\\N", " ").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\").trim();
    }

    static boolean isExam(Ev e) { return EXAM.matcher(e.title).find() || EXAM.matcher(e.meta).find(); }

    /* ---------------- small helpers ---------------- */

    private View eventRow(Ev e) {
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, dp(7), 0, dp(7));
        boolean exam = isExam(e), now = e.start <= System.currentTimeMillis() && e.end > System.currentTimeMillis();
        TextView t = mono(13, now ? accent : ink2);
        t.setText(e.allDay ? L.t("ganzer Tag") : hm(e.start) + "–" + hm(e.end));
        t.setMinWidth(dp(118));
        r.addView(t);
        TextView n = text(16, exam ? accent : ink, exam || now);
        n.setText((exam ? "★ " : "") + e.title);
        if (!e.where.isEmpty()) n.append(span("\n" + e.where));
        r.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
        return r;
    }

    private CharSequence span(String s) {
        android.text.SpannableString sp = new android.text.SpannableString(s);
        sp.setSpan(new android.text.style.ForegroundColorSpan(ink3), 0, s.length(), 0);
        sp.setSpan(new android.text.style.RelativeSizeSpan(0.82f), 0, s.length(), 0);
        return sp;
    }

    private View row(String label, String value, int colour) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(0, dp(5), 0, dp(7));
        TextView l = mono(10, ink3);
        l.setText(label);
        l.setLetterSpacing(0.15f);
        r.addView(l);
        TextView v = text(17, colour, true);
        v.setText(value);
        r.addView(v);
        return r;
    }

    private static String where(Ev e) { return e.where.isEmpty() ? "" : " · " + e.where; }

    private static String hm(long t) { return new SimpleDateFormat("HH:mm", Locale.GERMAN).format(t); }

    static int daysLeft(long t) {
        Calendar a = Calendar.getInstance(), b = Calendar.getInstance();
        b.setTimeInMillis(t);
        for (Calendar c : new Calendar[]{a, b}) { c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0); }
        return (int) Math.round((b.getTimeInMillis() - a.getTimeInMillis()) / 86_400_000.0);
    }

    private static String days(long t) {
        int d = daysLeft(t);
        return d <= 0 ? L.t("heute") : d == 1 ? L.t("morgen") : L.t("in") + " " + d + " " + L.t("Tagen");
    }

    private static String when(long t) {
        long min = (t - System.currentTimeMillis()) / 60_000;
        if (min < 60) return L.t("in") + " " + Math.max(1, min) + " min";
        int d = daysLeft(t);
        return (d == 0 ? L.t("heute") : d == 1 ? L.t("morgen") : new SimpleDateFormat("EEE", Locale.GERMAN).format(t)) + " " + hm(t);
    }

    private static double round5(double a) { return Math.round(a * 2) / 2.0; }

    private static String fmt(double v) {
        String s = String.format(Locale.ROOT, "%.2f", v);
        while (s.contains(".") && (s.endsWith("0") || s.endsWith("."))) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static double num(String s, double def) {
        try { return Double.parseDouble(s.trim().replace(',', '.')); } catch (Exception e) { return def; }
    }

    private void open(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) { }
    }

    private TextView hint(String s) {
        TextView t = text(15, ink2, false);
        t.setText(s);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(0, dp(6), 0, dp(10));
        return t;
    }

    private LinearLayout cardBox() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(10), dp(16), dp(10));
        GradientDrawable d = new GradientDrawable();
        d.setColor(card);
        d.setStroke(dp(1), line);
        d.setCornerRadius(dp(8));
        c.setBackground(d);
        c.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return c;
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

    private EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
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

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
