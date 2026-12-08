package ch.architectdna.home;

import android.app.Activity;
import android.app.TimePickerDialog;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * 🤲 ARC Shukr – three small habits of gratitude.
 * 1 · Alḥamdulillāh in the moment (savouring / immediate shukr), optionally with one word what for.
 * 2 · Evening look-back (three good things / muḥāsaba of blessings): one blessing, better than feared, one win.
 * 3 · The journal: proof to re-read when doubt says "it's all pain". Blessings only – never a list of mistakes.
 * Everything stays on this phone.
 */
public class ShukrActivity extends Activity {
    private static final String[] AYAT = {
        "„Wenn ihr dankbar seid, werde Ich euch gewiss mehr geben.“ (14:7)",
        "„Und von der Gunst deines Herrn, davon erzähle.“ (93:11)",
        "„Gedenkt Meiner, so gedenke Ich euer. Seid Mir dankbar.“ (2:152)",
        "„Wahrlich, mit der Erschwernis kommt Erleichterung.“ (94:6)",
    };

    private SharedPreferences prefs;
    private int bg, card, line, ink, ink2, ink3, accent;
    private LinearLayout col;

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        prefs = getSharedPreferences("shukr", MODE_PRIVATE);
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
        if (android.graphics.Color.luminance(bg) > 0.5f && android.os.Build.VERSION.SDK_INT >= 30 && getWindow().getInsetsController() != null) {
            int bits = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            getWindow().getInsetsController().setSystemBarsAppearance(bits, bits);
        }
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
        ShukrReceiver.schedule(this);
        if (android.os.Build.VERSION.SDK_INT >= 33 && ShukrReceiver.on(this)
            && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 11);
        countOpen();
        render();
    }

    /* ---------------- data: {"yyyy-MM-dd": {b, f, w, m: [[time, text], …]}} ---------------- */

    private static String key(long t) { return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date(t)); }

    private JSONObject days() {
        try { return new JSONObject(prefs.getString("days", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    private JSONObject day(JSONObject all, String k) {
        JSONObject d = all.optJSONObject(k);
        if (d == null) {
            d = new JSONObject();
            try { all.put(k, d); } catch (Exception ignored) { }
        }
        return d;
    }

    private void store(JSONObject all) { prefs.edit().putString("days", all.toString()).apply(); }

    /** Re-reading for reassurance every few minutes feeds OCD: notice it gently. */
    private boolean checking;

    private void countOpen() {
        long now = System.currentTimeMillis();
        List<Long> opens = new ArrayList<>();
        for (String s : prefs.getString("opens", "").split(",")) {
            try { long t = Long.parseLong(s); if (now - t < 3_600_000L) opens.add(t); } catch (Exception ignored) { }
        }
        opens.add(now);
        checking = opens.size() >= 5;
        StringBuilder b = new StringBuilder();
        for (long t : opens) { if (b.length() > 0) b.append(','); b.append(t); }
        prefs.edit().putString("opens", b.toString()).apply();
    }

    /* ---------------- layout ---------------- */

    private void render() {
        col.removeAllViews();
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView tag = mono(11, accent);
        tag.setText("— ARC SHUKR");
        tag.setLetterSpacing(0.2f);
        head.addView(tag, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView x = pill("✕", false);
        x.setOnClickListener(v -> finish());
        head.addView(x);
        col.addView(head);

        TextView title = text(32, ink, true);
        title.setText("Alḥamdulillāh");
        title.setLetterSpacing(-0.03f);
        title.setPadding(0, dp(10), 0, dp(4));
        col.addView(title);
        TextView ayah = text(15, ink2, false);
        ayah.setText(AYAT[(int) ((System.currentTimeMillis() / 86_400_000L) % AYAT.length)]);
        ayah.setPadding(0, 0, 0, dp(16));
        col.addView(ayah);

        if (checking) {
            LinearLayout c = box();
            TextView t = text(15, ink, false);
            t.setText(L.t("🤍 Du warst diese Stunde schon oft hier. Das Journal ist zum Erinnern, nicht zum Absichern. Leg das Handy kurz weg – heute Abend kommst du wieder."));
            t.setLineSpacing(0, 1.2f);
            c.addView(t);
            col.addView(c);
            col.addView(gap(12));
        }

        // 1 · in the moment
        JSONObject all = days();
        String today = key(System.currentTimeMillis());
        JSONObject d = all.optJSONObject(today);
        JSONArray moments = d == null ? null : d.optJSONArray("m");
        TextView big = text(22, bg, true);
        big.setText(L.t("🤲  ALḤAMDULILLĀH"));
        big.setGravity(Gravity.CENTER);
        big.setPadding(dp(16), dp(22), dp(16), dp(22));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(accent);
        gd.setCornerRadius(dp(10));
        big.setBackground(gd);
        big.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            moment();
        });
        col.addView(big);
        TextView sub = text(13, ink3, false);
        int n = moments == null ? 0 : moments.length();
        sub.setText(n == 0 ? L.t("Etwas hat geklappt? Tippen – und den Moment kurz auskosten.")
            : n + L.t("× heute gedankt. Bleib einen Atemzug bei dem Gefühl."));
        sub.setPadding(0, dp(6), 0, dp(18));
        col.addView(sub);

        // 2 · evening look-back
        boolean done = d != null && !d.optString("b").isEmpty();
        TextView eve = pill(done ? L.t("🌙 HEUTE ✓ – BEARBEITEN") : L.t("🌙 3 ZEILEN FÜR HEUTE"), !done);
        eve.setOnClickListener(v -> evening(today));
        col.addView(eve, new LinearLayout.LayoutParams(-1, -2));
        TextView rem = mono(11, ink2);
        int m = ShukrReceiver.minute(this);
        rem.setText(ShukrReceiver.on(this)
            ? L.t("🔔 ERINNERUNG UM ") + String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60) + L.t(" · AN  (lange drücken = Zeit)")
            : L.t("🔕 ABEND-ERINNERUNG · AUS — tippen"));
        rem.setPadding(0, dp(10), 0, dp(20));
        rem.setOnClickListener(v -> {
            prefs.edit().putBoolean("remind", !ShukrReceiver.on(this)).apply();
            ShukrReceiver.schedule(this);
            render();
        });
        rem.setOnLongClickListener(v -> {
            new TimePickerDialog(this, (tp, h, mm) -> {
                prefs.edit().putInt("minute", h * 60 + mm).putBoolean("remind", true).apply();
                ShukrReceiver.schedule(this);
                render();
            }, m / 60, m % 60, true).show();
            return true;
        });
        col.addView(rem);

        // 3 · the journal
        TextView jh = mono(11, ink3);
        jh.setText(L.t("JOURNAL"));
        jh.setLetterSpacing(0.2f);
        jh.setPadding(0, 0, 0, dp(6));
        col.addView(jh);
        List<String> keys = new ArrayList<>();
        for (Iterator<String> it = all.keys(); it.hasNext(); ) keys.add(it.next());
        Collections.sort(keys, Collections.reverseOrder());
        boolean any = false;
        SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT), out = new SimpleDateFormat("EEEE, d. MMMM", Locale.GERMAN);
        for (String k : keys) {
            JSONObject e = all.optJSONObject(k);
            if (e == null) continue;
            JSONArray ms = e.optJSONArray("m");
            boolean has = !e.optString("b").isEmpty() || !e.optString("f").isEmpty() || !e.optString("w").isEmpty() || (ms != null && ms.length() > 0);
            if (!has) continue;
            any = true;
            LinearLayout c = box();
            TextView h = mono(10, ink3);
            String nice = k;
            try { nice = out.format(in.parse(k)); } catch (Exception ignored) { }
            h.setText(nice.toUpperCase(Locale.GERMAN));
            h.setLetterSpacing(0.12f);
            c.addView(h);
            line(c, "🤍", e.optString("b"));
            line(c, "🌤", e.optString("f"));
            line(c, "🏁", e.optString("w"));
            if (ms != null) for (int i = 0; i < ms.length(); i++) {
                JSONArray one = ms.optJSONArray(i);
                if (one == null) continue;
                String t = one.optString(1);
                line(c, "🤲", (t.isEmpty() ? "Alḥamdulillāh" : t) + "  · " + new SimpleDateFormat("HH:mm", Locale.GERMAN).format(new Date(one.optLong(0))));
            }
            c.setOnClickListener(v -> evening(k));
            col.addView(c);
            col.addView(gap(10));
        }
        if (!any) {
            TextView t = text(15, ink2, false);
            t.setText(L.t("Noch leer. Ein erster Eintrag kann klein sein – z. B.: „Ich war überfordert und wollte zu Hause bleiben. Ich bin trotzdem gegangen.“ Das ist ein echter Sieg."));
            t.setLineSpacing(0, 1.2f);
            col.addView(t);
        }
        TextView note = text(12, ink3, false);
        note.setText(L.t("Nur Segen und Siege – keine Liste von Fehlern oder Blicken. Wenn du merkst, dass du hier ständig Bestätigung suchst: kurz Pause machen. Alles bleibt nur auf diesem Gerät."));
        note.setLineSpacing(0, 1.2f);
        note.setPadding(0, dp(14), 0, 0);
        col.addView(note);
    }

    private void line(LinearLayout c, String icon, String s) {
        if (s == null || s.isEmpty()) return;
        TextView t = text(16, ink, false);
        t.setText(icon + "  " + s);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(0, dp(5), 0, 0);
        c.addView(t);
    }

    /** One tap = one moment of shukr; a word what for is optional. */
    private void moment() {
        LinearLayout f = form();
        TextView a = text(15, ink2, false);
        a.setText(AYAT[(int) (Math.random() * AYAT.length)]);
        a.setPadding(0, 0, 0, dp(8));
        f.addView(a);
        EditText what = field(L.t("Wofür? (optional, ein paar Worte)"));
        f.addView(what);
        new android.app.AlertDialog.Builder(this).setTitle("🤲 Alḥamdulillāh").setView(f)
            .setPositiveButton(L.t("Festhalten"), (dd, i) -> addMoment(what.getText().toString().trim()))
            .setNegativeButton(L.t("Nur danken"), (dd, i) -> addMoment(""))
            .show();
    }

    private void addMoment(String text) {
        JSONObject all = days();
        JSONObject d = day(all, key(System.currentTimeMillis()));
        try {
            JSONArray m = d.optJSONArray("m");
            if (m == null) { m = new JSONArray(); d.put("m", m); }
            m.put(new JSONArray().put(System.currentTimeMillis()).put(text));
        } catch (Exception ignored) { }
        store(all);
        Toast.makeText(this, L.t("Alḥamdulillāh 🤍"), Toast.LENGTH_SHORT).show();
        render();
    }

    /** The three lines – for today, or to edit an older day. */
    private void evening(String k) {
        JSONObject all = days();
        JSONObject d = all.optJSONObject(k);
        LinearLayout f = form();
        TextView hint = text(14, ink2, false);
        hint.setText(L.t("„Zieht euch selbst zur Rechenschaft, bevor ihr zur Rechenschaft gezogen werdet.“ – ʿUmar\nHeute nur das Gute: 2–3 kurze Zeilen."));
        hint.setLineSpacing(0, 1.15f);
        hint.setPadding(0, 0, 0, dp(8));
        f.addView(hint);
        EditText b = field(L.t("🤍 Ein Segen: wofür war ich heute dankbar?"));
        EditText fe = field(L.t("🌤 Was lief besser als befürchtet?"));
        EditText w = field(L.t("🏁 Ein Sieg, egal wie klein"));
        if (d != null) { b.setText(d.optString("b")); fe.setText(d.optString("f")); w.setText(d.optString("w")); }
        f.addView(b);
        f.addView(fe);
        f.addView(w);
        new android.app.AlertDialog.Builder(this).setTitle(L.t("🌙 Rückblick")).setView(f)
            .setPositiveButton(L.t("Speichern"), (dd, i) -> {
                JSONObject a2 = days();
                JSONObject e = day(a2, k);
                try {
                    e.put("b", b.getText().toString().trim());
                    e.put("f", fe.getText().toString().trim());
                    e.put("w", w.getText().toString().trim());
                } catch (Exception ignored) { }
                store(a2);
                Toast.makeText(this, L.t("Gespeichert. Gute Nacht 🤍"), Toast.LENGTH_SHORT).show();
                render();
            }).setNegativeButton(L.t("Abbrechen"), null).show();
    }

    /* ---------------- views ---------------- */

    private LinearLayout form() {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(22), dp(8), dp(22), 0);
        return f;
    }

    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setMaxLines(4);
        return e;
    }

    private LinearLayout box() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(12), dp(16), dp(14));
        GradientDrawable d = new GradientDrawable();
        d.setColor(card);
        d.setStroke(dp(1), line);
        d.setCornerRadius(dp(8));
        c.setBackground(d);
        return c;
    }

    private View gap(int h) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(h)));
        return v;
    }

    private TextView pill(String s, boolean on) {
        TextView t = mono(12, on ? bg : ink);
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable d = new GradientDrawable();
        d.setColor(on ? ink : card);
        d.setStroke(dp(1), on ? ink : line);
        d.setCornerRadius(dp(22));
        t.setBackground(d);
        return t;
    }

    private TextView text(float sp, int c, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(c);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    private TextView mono(float sp, int c) {
        TextView t = text(sp, c, true);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        return t;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
