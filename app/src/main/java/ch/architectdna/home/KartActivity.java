package ch.architectdna.home;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Kart-Projekt: the CHF 300 electric go-kart build. Budget bar, parts (got it / price paid / search on
 * tutti), donor checks before buying, build steps in safe order, and a notes box. Everything is stored
 * locally in prefs "kart".
 */
public class KartActivity extends Activity {

    private static final int BG = 0xFFFAFAF8, CARD = 0xFFF0EFEB, INK = 0xFF1A1A1A, INK2 = 0xFF5A5A58, INK3 = 0xFF9A9A98, RUST = 0xFFB5271E, OK = 0xFF2E7D4F;

    /** name, planned CHF, tutti search words */
    private static final String[][] PARTS = {
        {"Rahmen-Spender (Rasentraktor / Kinderquad)", "60", "rasentraktor defekt"},
        {"Motor + Controller + Akku (E-Scooter / E-Bike defekt)", "120", "e-scooter defekt"},
        {"Kette + Ritzel", "35", "kette ritzel kart"},
        {"Bremse (Velo-Scheibenbremse)", "30", "scheibenbremse velo"},
        {"Sicherung + Not-Aus-Schalter", "15", "not aus schalter"},
        {"Schrauben, Kabel, Kleinteile", "25", "schrauben set"},
        {"Helm", "0", "helm"},
    };
    private static final String[] CHECKS = {
        "Akku lädt noch, ist nicht aufgebläht oder verbeult",
        "Motor dreht von Hand rund, ohne Schleifen",
        "Lenkung bewegt sich frei",
        "Radlager nicht fest, Räder drehen",
        "Rahmen ohne Risse oder starken Rost",
    };
    private static final String[] STEPS = {
        "Rahmen + Räder: rollt und lenkt",
        "Bremse montiert und getestet (vor dem Motor!)",
        "Motor + Kette montiert, Kette gespannt",
        "Verkabelung: Akku → Sicherung → Not-Aus → Controller → Motor",
        "Gasgriff angeschlossen, Räder in der Luft getestet",
        "Erste Fahrt: langsam, privates Gelände, Helm",
    };

    private SharedPreferences p;
    private JSONObject st;
    private LinearLayout col;
    private TextView budgetText;
    private ProgressBar bar;
    private float d;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        p = getSharedPreferences("kart", MODE_PRIVATE);
        try { st = new JSONObject(p.getString("state", "{}")); } catch (Exception e) { st = new JSONObject(); }
        getWindow().setStatusBarColor(BG);
        build();
    }

    private void save() { p.edit().putString("state", st.toString()).apply(); }

    private void build() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(26), dp(20), dp(48));
        sv.addView(col);
        setContentView(sv);

        TextView eye = t("🏎  KART-PROJEKT", 12, RUST, true); eye.setLetterSpacing(0.18f); col.addView(eye);
        TextView h = t(L.t("Elektro-Kart für CHF 300"), 30, INK, true); h.setLetterSpacing(-0.03f); col.addView(h);

        // budget
        LinearLayout bl = new LinearLayout(this);
        bl.setOrientation(LinearLayout.HORIZONTAL);
        bl.setGravity(Gravity.CENTER_VERTICAL);
        bl.addView(t(L.t("Budget CHF "), 15, INK2, false));
        EditText budget = num(String.valueOf(st.optInt("budget", 300)));
        budget.addTextChangedListener(watch(s -> { put("budget", toInt(s)); refresh(); }));
        bl.addView(budget, new LinearLayout.LayoutParams(dp(90), -2));
        col.addView(bl);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        col.addView(bar, new LinearLayout.LayoutParams(-1, dp(14)));
        budgetText = t("", 14, INK2, false);
        col.addView(budgetText);

        // parts
        head(L.t("Teile"));
        JSONArray parts = parts();
        for (int i = 0; i < parts.length(); i++) partRow(parts.optJSONObject(i), i);
        TextView add = t(L.t("+ Teil hinzufügen"), 14, RUST, true);
        add.setOnClickListener(v -> {
            try {
                JSONObject o = new JSONObject().put("name", L.t("Neues Teil")).put("plan", 0).put("q", "");
                parts().put(o); save(); build();
            } catch (Exception ignored) { }
        });
        col.addView(add);

        head(L.t("Vor dem Kauf prüfen"));
        for (int i = 0; i < CHECKS.length; i++) check("chk" + i, L.t(CHECKS[i]));

        head(L.t("Bau-Schritte (in dieser Reihenfolge)"));
        for (int i = 0; i < STEPS.length; i++) check("step" + i, (i + 1) + ". " + L.t(STEPS[i]));

        head(L.t("Notizen"));
        EditText notes = new EditText(this);
        notes.setText(st.optString("notes", ""));
        notes.setHint(L.t("Masse, Kontakte, Inserate, Ideen …"));
        notes.setMinLines(4);
        notes.setGravity(Gravity.TOP);
        notes.setTextColor(INK);
        notes.addTextChangedListener(watch(s -> put("notes", s)));
        col.addView(notes);

        col.addView(t(L.t("\nSicherheit: nur fertige Akkus mit BMS, nie aufgeblähte Akkus öffnen. Sicherung + Not-Aus immer. Nicht auf öffentlichen Strassen fahren."), 12, INK3, false));
        refresh();
    }

    private JSONArray parts() {
        JSONArray a = st.optJSONArray("parts");
        if (a == null) {
            a = new JSONArray();
            try {
                for (String[] s : PARTS) a.put(new JSONObject().put("name", L.t(s[0])).put("plan", Integer.parseInt(s[1])).put("q", s[2]));
                st.put("parts", a);
            } catch (Exception ignored) { }
        }
        return a;
    }

    private void partRow(JSONObject o, int idx) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable g = new GradientDrawable(); g.setColor(CARD); g.setCornerRadius(dp(8));
        card.setBackground(g);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        CheckBox got = new CheckBox(this);
        got.setChecked(o.optBoolean("got"));
        top.addView(got);
        EditText name = new EditText(this);
        name.setText(o.optString("name"));
        name.setTextColor(INK);
        name.setTextSize(15);
        name.setBackground(null);
        name.addTextChangedListener(watch(s -> { opt(o, "name", s); save(); }));
        top.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(top);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(t(L.t("Plan "), 13, INK3, false));
        EditText plan = num(String.valueOf(o.optInt("plan")));
        plan.addTextChangedListener(watch(s -> { opt(o, "plan", toInt(s)); save(); refresh(); }));
        row.addView(plan, new LinearLayout.LayoutParams(dp(64), -2));
        row.addView(t(L.t("  Bezahlt "), 13, INK3, false));
        EditText paid = num(o.has("paid") ? String.valueOf(o.optInt("paid")) : "");
        paid.addTextChangedListener(watch(s -> { opt(o, "paid", toInt(s)); if (!s.isEmpty() && !got.isChecked()) got.setChecked(true); save(); refresh(); }));
        row.addView(paid, new LinearLayout.LayoutParams(dp(64), -2));
        String q = o.optString("q");
        TextView find = t("  🔎 tutti", 13, RUST, true);
        find.setOnClickListener(v -> {
            String words = q.isEmpty() ? o.optString("name") : q;
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.tutti.ch/de/li/ganze-schweiz?q=" + Uri.encode(words))));
        });
        row.addView(find);
        TextView del = t("   ✕", 14, INK3, false);
        del.setOnClickListener(v -> { parts().remove(idx); save(); build(); });
        row.addView(del);
        card.addView(row);

        got.setOnCheckedChangeListener((v, on) -> { opt(o, "got", on); save(); refresh(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        col.addView(card, lp);
    }

    private void check(String key, String label) {
        CheckBox c = new CheckBox(this);
        c.setText(label);
        c.setTextColor(INK);
        c.setTextSize(14);
        c.setChecked(st.optBoolean(key));
        c.setOnCheckedChangeListener((v, on) -> { put(key, on); refresh(); });
        col.addView(c);
    }

    private void refresh() {
        if (budgetText == null) return;
        int budget = st.optInt("budget", 300), paid = 0, plan = 0, got = 0;
        JSONArray a = parts();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            paid += o.optInt("paid");
            plan += o.optBoolean("got") ? o.optInt("paid", o.optInt("plan")) : o.optInt("plan");
            if (o.optBoolean("got")) got++;
        }
        int steps = 0;
        for (int i = 0; i < STEPS.length; i++) if (st.optBoolean("step" + i)) steps++;
        bar.setProgress(budget <= 0 ? 0 : Math.min(1000, paid * 1000 / budget));
        String s = L.t("Ausgegeben CHF ") + paid + " / " + budget + L.t("  ·  übrig ") + (budget - paid)
            + "\n" + L.t("Geplant gesamt CHF ") + plan + (plan > budget ? L.t("  ⚠ über Budget") : "  ✓")
            + "\n" + L.t("Teile ") + got + "/" + a.length() + L.t("  ·  Bau ") + steps + "/" + STEPS.length;
        budgetText.setText(s);
        budgetText.setTextColor(plan > budget ? RUST : INK2);
    }

    private void head(String s) {
        TextView v = t(s, 18, INK, true);
        v.setPadding(0, dp(22), 0, dp(4));
        col.addView(v);
    }

    private void put(String k, Object v) { opt(st, k, v); save(); }
    private static void opt(JSONObject o, String k, Object v) { try { o.put(k, v); } catch (Exception ignored) { } }
    private static int toInt(String s) { try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; } }

    private EditText num(String v) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setText(v);
        e.setTextColor(INK);
        e.setTextSize(14);
        return e;
    }

    interface Str { void on(String s); }
    private static TextWatcher watch(Str f) {
        return new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { f.on(s.toString()); }
        };
    }

    private TextView t(String s, float size, int colour, boolean bold) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(size);
        v.setTextColor(colour);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(0, dp(3), 0, dp(3));
        return v;
    }

    private int dp(float v) { return Math.round(v * d); }
}
