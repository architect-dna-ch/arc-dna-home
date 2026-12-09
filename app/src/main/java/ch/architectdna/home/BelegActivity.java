package ch.architectdna.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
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

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 🧾 ARC Beleg: photograph a shop receipt → the text is read on the phone → every line lands in a
 * category (food, snacks & drinks, household, eating out, other) → the month's budget at a glance,
 * plus what the snacks would have been as home-cooked meals. Nothing leaves the phone; card numbers
 * and payment codes are never stored, only item, price, shop and date.
 */
public class BelegActivity extends Activity {
    static final String[] CATS = {"Essen", "Snacks & Drinks", "Haushalt", "Auswärts", "Anderes"};
    static final String[] ICONS = {"🥦", "🍫", "🧴", "🍽", "📦"};
    private static final int[] COLS = {0xFF5DB36A, 0xFFE8A23A, 0xFF5B8DEF, 0xFFB07CF0, 0xFF9A9A98};
    private static final float MEAL = 3.5f;          // a simple home-cooked portion, CHF
    private static final int SCAN = 61;

    private SharedPreferences prefs;
    private int bg, card, line, ink, ink2, ink3, accent;
    private LinearLayout col;

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        prefs = getSharedPreferences("beleg", MODE_PRIVATE);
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
        render();
        Intent i = getIntent();
        if (i != null && Intent.ACTION_SEND.equals(i.getAction()) && i.getParcelableExtra(Intent.EXTRA_STREAM) != null)
            read((Uri) i.getParcelableExtra(Intent.EXTRA_STREAM));
    }

    /* ---------------- data ---------------- */

    private JSONArray list() {
        try { return new JSONArray(prefs.getString("list", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private void store(JSONArray a) { prefs.edit().putString("list", a.toString()).apply(); }

    private int budget() { return prefs.getInt("budget", 400); }

    private static int monthOf(long t) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        return c.get(Calendar.YEAR) * 12 + c.get(Calendar.MONTH);
    }

    /** {total per category} for this month. */
    private float[] month() {
        float[] sum = new float[CATS.length];
        int now = monthOf(System.currentTimeMillis());
        JSONArray a = list();
        for (int i = 0; i < a.length(); i++) {
            JSONObject r = a.optJSONObject(i);
            if (r == null || monthOf(r.optLong("t")) != now) continue;
            JSONArray it = r.optJSONArray("items");
            for (int k = 0; it != null && k < it.length(); k++) {
                JSONArray x = it.optJSONArray(k);
                if (x == null) continue;
                int c = Math.max(0, Math.min(CATS.length - 1, x.optInt(2)));
                sum[c] += (float) x.optDouble(1);
            }
        }
        return sum;
    }

    /* ---------------- layout ---------------- */

    private void render() {
        col.removeAllViews();
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView tag = mono(11, accent);
        tag.setText("— ARC BELEG");
        tag.setLetterSpacing(0.2f);
        head.addView(tag, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView x = pill("✕", false);
        x.setOnClickListener(v -> finish());
        head.addView(x);
        col.addView(head);

        float[] m = month();
        float total = 0;
        for (float f : m) total += f;
        int b = budget();
        TextView title = text(32, ink, true);
        title.setText(String.format(Locale.ROOT, "CHF %.2f", total));
        title.setLetterSpacing(-0.03f);
        title.setPadding(0, dp(10), 0, 0);
        col.addView(title);
        TextView sub = mono(11, total > b ? accent : ink2);
        String mon = new SimpleDateFormat("MMMM", Locale.GERMAN).format(new Date()).toUpperCase(Locale.GERMAN);
        sub.setText(mon + String.format(Locale.ROOT, L.t(" · VON CHF %d · NOCH CHF %.0f  (tippen = Budget)"), b, b - total));
        sub.setPadding(0, dp(2), 0, dp(12));
        sub.setOnClickListener(v -> setBudget());
        col.addView(sub);
        col.addView(new Bar(m, b));

        // legend + the snack insight
        LinearLayout c = box();
        for (int i = 0; i < CATS.length; i++) {
            if (m[i] <= 0) continue;
            TextView t = text(15, ink, false);
            t.setText(ICONS[i] + "  " + L.t(CATS[i]) + String.format(Locale.ROOT, "   CHF %.2f", m[i]));
            t.setPadding(0, dp(3), 0, dp(3));
            c.addView(t);
        }
        float treats = m[1] + m[3];
        if (treats >= MEAL) {
            TextView t = text(14, ink2, false);
            t.setText(String.format(Locale.ROOT, L.t("💡 Snacks & Auswärts: CHF %.0f ≈ %d selbst gekochte Mahlzeiten."), treats, (int) (treats / MEAL)));
            t.setPadding(0, dp(8), 0, 0);
            c.addView(t);
        }
        if (c.getChildCount() == 0) {
            TextView t = text(15, ink2, false);
            t.setText(L.t("Noch nichts diesen Monat. Nach dem Einkauf: Beleg scannen – 10 Sekunden."));
            c.addView(t);
        }
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
        cl.setMargins(0, dp(14), 0, dp(14));
        col.addView(c, cl);

        LinearLayout actions = new LinearLayout(this);
        TextView scan = pill(L.t("📸 BELEG SCANNEN"), true);
        scan.setOnClickListener(v -> scan());
        actions.addView(scan, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView man = pill(L.t("+ BETRAG"), false);
        man.setOnClickListener(v -> manual());
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-2, -2);
        ml.setMargins(dp(8), 0, 0, 0);
        actions.addView(man, ml);
        col.addView(actions);

        // receipts, newest first
        JSONArray a = list();
        SimpleDateFormat df = new SimpleDateFormat("EEE dd.MM.", Locale.GERMAN);
        for (int i = a.length() - 1; i >= 0; i--) {
            JSONObject r = a.optJSONObject(i);
            if (r == null) continue;
            final int idx = i;
            LinearLayout rc = box();
            LinearLayout top = new LinearLayout(this);
            TextView n = text(16, ink, true);
            n.setText(r.optString("store", L.t("Einkauf")));
            top.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView tt = mono(14, ink);
            tt.setText(String.format(Locale.ROOT, "%.2f", r.optDouble("total")));
            top.addView(tt);
            rc.addView(top);
            TextView d = mono(10, ink3);
            StringBuilder cats = new StringBuilder(df.format(new Date(r.optLong("t"))));
            JSONArray it = r.optJSONArray("items");
            for (int k = 0; it != null && k < it.length() && k < 6; k++) {
                JSONArray xx = it.optJSONArray(k);
                if (xx != null) cats.append("  ").append(ICONS[Math.max(0, Math.min(CATS.length - 1, xx.optInt(2)))]).append(' ').append(xx.optString(0));
            }
            if (it != null && it.length() > 6) cats.append("  …");
            d.setText(cats);
            d.setPadding(0, dp(4), 0, 0);
            rc.addView(d);
            rc.setOnClickListener(v -> review(r, idx));
            rc.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this).setMessage(L.t("Diesen Beleg löschen?"))
                    .setPositiveButton(L.t("Löschen"), (dd, k) -> {
                        JSONArray cur = list();
                        cur.remove(idx);
                        store(cur);
                        render();
                    }).setNegativeButton(L.t("Abbrechen"), null).show();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, dp(10), 0, 0);
            col.addView(rc, lp);
        }
        TextView note = text(12, ink3, false);
        note.setText(L.t("Tippen = Kategorien ändern · lange drücken = löschen. Gelesen wird auf dem Handy; Kartennummern und Codes werden nie gespeichert."));
        note.setPadding(0, dp(14), 0, 0);
        col.addView(note);
    }

    /** The month as one stacked bar against the budget. */
    private final class Bar extends View {
        final float[] m;
        final int budget;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Bar(float[] m, int budget) {
            super(BelegActivity.this);
            this.m = m;
            this.budget = budget;
            setLayoutParams(new LinearLayout.LayoutParams(-1, dp(14)));
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = h / 2;
            p.setColor(line);
            c.drawRoundRect(0, 0, w, h, r, r, p);
            float total = 0;
            for (float f : m) total += f;
            float scale = w / Math.max(budget, total), x = 0;
            c.save();
            android.graphics.Path clip = new android.graphics.Path();
            clip.addRoundRect(0, 0, w, h, r, r, android.graphics.Path.Direction.CW);
            c.clipPath(clip);
            for (int i = 0; i < m.length; i++) {
                if (m[i] <= 0) continue;
                p.setColor(COLS[i]);
                c.drawRect(x, 0, x + m[i] * scale, h, p);
                x += m[i] * scale;
            }
            c.restore();
            if (total > budget) {
                p.setColor(accent);
                c.drawRect(budget * scale - dp(1), 0, budget * scale + dp(1), h, p);
            }
        }
    }

    /* ---------------- scan + read ---------------- */

    private void scan() {
        com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions o =
            new com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(true)
                .setPageLimit(1)
                .setResultFormats(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                .setScannerMode(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build();
        com.google.mlkit.vision.documentscanner.GmsDocumentScanning.getClient(o).getStartScanIntent(this)
            .addOnSuccessListener(sender -> {
                try { startIntentSenderForResult(sender, SCAN, null, 0, 0, 0); }
                catch (Exception e) { pickPhoto(); }
            })
            .addOnFailureListener(e -> pickPhoto());
    }

    private void pickPhoto() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(i, SCAN + 1); } catch (Exception e) { Toast.makeText(this, L.t("Kein Bild-Auswahl verfügbar"), Toast.LENGTH_SHORT).show(); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        if (req == SCAN) {
            com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult r =
                com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.fromActivityResultIntent(data);
            if (r != null && r.getPages() != null && !r.getPages().isEmpty()) read(r.getPages().get(0).getImageUri());
        } else if (req == SCAN + 1 && data.getData() != null) read(data.getData());
    }

    private void read(Uri uri) {
        Toast.makeText(this, L.t("🧾 Lese den Beleg …"), Toast.LENGTH_SHORT).show();
        try {
            InputImage img = InputImage.fromFilePath(this, uri);
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(img)
                .addOnSuccessListener(t -> {
                    JSONObject r = parse(t);
                    if (r.optJSONArray("items").length() == 0) {
                        Toast.makeText(this, L.t("Keine Preise erkannt – Betrag von Hand eintragen"), Toast.LENGTH_LONG).show();
                        manual();
                        return;
                    }
                    review(r, -1);
                })
                .addOnFailureListener(e -> Toast.makeText(this, L.t("Lesen fehlgeschlagen"), Toast.LENGTH_SHORT).show());
        } catch (Exception e) {
            Toast.makeText(this, L.t("Bild ließ sich nicht öffnen"), Toast.LENGTH_SHORT).show();
        }
    }

    private static final Pattern PRICE = Pattern.compile("^-?\\d{1,4}[.,]\\d{2}(\\s*[A-Z0-9*]{0,2})?$");
    private static final Pattern INLINE = Pattern.compile("^(.*[A-Za-zÄÖÜäöüé].*?)\\s+(-?\\d{1,4}[.,]\\d{2})\\s*[A-Z0-9*]{0,2}$");
    private static final Pattern STOP = Pattern.compile("(?i)(zu zahlen|total|summe|gesamt|zwischensumme|betrag|bar\\b|karte|twint|rückgeld|kundenbeleg)");
    private static final Pattern NOISE = Pattern.compile("(?i)(hotline|www\\.|http|tel\\.?|\\+41|uid|mwst|filiale|kasse|bon|^chf$|^fr\\.?$|lohnt sich|service|hilfe|danke|cumulus|supercard|aktion)");
    private static final Pattern DATE = Pattern.compile("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{2,4})");
    private static final String[] SHOPS = {"Lidl", "Migros", "Coop", "Aldi", "Denner", "Spar", "Volg", "Manor", "Landi", "k kiosk", "avec", "Primo", "Visavis", "Alnatura", "dm", "Müller", "Ikea", "Mc Donald", "McDonald", "Burger King", "Subway", "Starbucks"};

    private static final class Ln {
        final String s;
        final Rect b;
        Ln(String s, Rect b) { this.s = s.trim(); this.b = b == null ? new Rect() : b; }
        float cy() { return b.exactCenterY(); }
    }

    /** Item lines and price lines sit in two columns; pair them by height, cut at "zu zahlen / Total". */
    private JSONObject parse(Text t) {
        List<Ln> all = new ArrayList<>();
        for (Text.TextBlock bl : t.getTextBlocks()) for (Text.Line l : bl.getLines()) all.add(new Ln(l.getText(), l.getBoundingBox()));
        java.util.Collections.sort(all, (a, b) -> Integer.compare(a.b.top, b.b.top));
        String store = "";
        String low = t.getText().toLowerCase(Locale.ROOT);
        for (String s : SHOPS) if (low.contains(s.toLowerCase(Locale.ROOT))) { store = s; break; }
        long when = System.currentTimeMillis();
        Matcher dm = DATE.matcher(t.getText());
        if (dm.find()) {
            try {
                int y = Integer.parseInt(dm.group(3));
                if (y < 100) y += 2000;
                Calendar c = Calendar.getInstance();
                c.set(y, Integer.parseInt(dm.group(2)) - 1, Integer.parseInt(dm.group(1)), 12, 0, 0);
                if (Math.abs(c.getTimeInMillis() - when) < 120L * 86_400_000L) when = c.getTimeInMillis();
            } catch (Exception ignored) { }
        }
        float lh = 0;
        for (Ln l : all) lh += l.b.height();
        lh = all.isEmpty() ? 20 : lh / all.size();
        float stopY = Float.MAX_VALUE;
        Ln stop = null;
        for (Ln l : all) if (STOP.matcher(l.s).find()) { stopY = l.b.top - lh * 0.3f; stop = l; break; }

        List<String[]> items = new ArrayList<>();                 // name, price
        List<Ln> names = new ArrayList<>(), prices = new ArrayList<>();
        for (Ln l : all) {
            if (l.cy() >= stopY) continue;
            Matcher im = INLINE.matcher(l.s);
            if (PRICE.matcher(l.s).matches()) prices.add(l);
            else if (im.matches() && !NOISE.matcher(im.group(1)).find()) items.add(new String[]{im.group(1).trim(), im.group(2)});
            else if (l.s.matches(".*[A-Za-zÄÖÜäöü]{3,}.*") && !NOISE.matcher(l.s).find()) names.add(l);
        }
        if (!prices.isEmpty()) {
            float first = prices.get(0).b.top;
            final float cut = first - lh * 2.5f;
            names.removeIf(n -> n.cy() < cut);         // shop header, address
            if (names.size() == prices.size()) {
                for (int i = 0; i < names.size(); i++) items.add(new String[]{names.get(i).s, prices.get(i).s});
            } else {
                boolean[] used = new boolean[prices.size()];
                for (Ln n : names) {
                    int best = -1;
                    float bd = lh * 1.6f;
                    for (int i = 0; i < prices.size(); i++) {
                        float d = Math.abs(prices.get(i).cy() - n.cy());
                        if (!used[i] && d < bd) { bd = d; best = i; }
                    }
                    if (best >= 0) { used[best] = true; items.add(new String[]{n.s, prices.get(best).s}); }
                }
            }
        }
        // the total: the price right at / under the "zu zahlen" line, else the sum
        float sum = 0;
        JSONArray it = new JSONArray();
        for (String[] s : items) {
            float p = money(s[1]);
            if (p == 0) continue;
            sum += p;
            try { it.put(new JSONArray().put(s[0]).put(p).put(guess(s[0]))); } catch (Exception ignored) { }
        }
        float total = sum;
        if (stop != null) {
            Matcher in = INLINE.matcher(stop.s);
            if (in.matches()) total = money(in.group(2));
            else for (Ln l : all) if (l.b.top >= stop.b.top - lh * 0.5f && l.b.top < stop.b.bottom + lh * 3 && PRICE.matcher(l.s).matches()) { total = money(l.s); break; }
        }
        JSONObject r = new JSONObject();
        try { r.put("t", when).put("store", store.isEmpty() ? L.t("Einkauf") : store).put("items", it).put("total", total).put("sum", sum); }
        catch (Exception ignored) { }
        return r;
    }

    private static float money(String s) {
        Matcher m = Pattern.compile("-?\\d{1,4}[.,]\\d{2}").matcher(s);
        if (!m.find()) return 0;
        try { return Float.parseFloat(m.group().replace(',', '.')); } catch (Exception e) { return 0; }
    }

    private static final String[] SNACK = {"red bull", "energy", "monster", "cola", "fanta", "sprite", "pepsi", "rivella", "eistee", "ice tea",
        "icetea", "chips", "lay", "pringles", "zweifel", "schoko", "choco", "kinder", "haribo", "gummi", "bonbon", "kaugummi", "snickers", "mars",
        "twix", "kitkat", "bounty", "m&m", "oreo", "keks", "cookie", "biscuit", "glace", "eis ", "magnum", "bier", "wein", "vodka", "prosecco",
        "praline", "riegel", "toblerone", "ragusa", "popcorn", "nachos", "flips", "mentos", "tic tac"};
    private static final String[] HOME = {"wc", "toilett", "papier", "seife", "shampoo", "duschgel", "deo", "zahnpasta", "zahnbürste", "spül",
        "waschmittel", "weichspüler", "abfall", "kehricht", "taschentuch", "schwamm", "batterie", "reiniger", "putz", "folie", "alufolie",
        "watte", "rasier", "binden", "tampon", "windel", "glühbirne", "led"};
    private static final String[] OUT = {"menu", "menü", "burger", "kebab", "döner", "pizza", "take away", "takeaway", "kaffee", "cappuccino", "latte"};

    static int guess(String name) {
        String n = " " + name.toLowerCase(Locale.ROOT) + " ";
        for (String k : SNACK) if (n.contains(k)) return 1;
        for (String k : HOME) if (n.contains(k)) return 2;
        for (String k : OUT) if (n.contains(k)) return 3;
        return 0;
    }

    /** Check what was read: tap an item to switch its category; amounts can be fixed. */
    private void review(JSONObject r, int idx) {
        JSONArray it = r.optJSONArray("items");
        if (it == null) it = new JSONArray();
        final JSONArray items = it;
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(6), dp(20), 0);
        EditText store = new EditText(this);
        store.setText(r.optString("store"));
        store.setSingleLine(true);
        f.addView(store);
        float sum = 0;
        for (int i = 0; i < items.length(); i++) sum += (float) items.optJSONArray(i).optDouble(1);
        float total = (float) r.optDouble("total", sum);
        if (Math.abs(sum - total) > 0.04f) {
            TextView w = text(13, accent, false);
            w.setText(String.format(Locale.ROOT, L.t("⚠ Gelesen: %.2f · Beleg sagt %.2f – bitte kurz prüfen."), sum, total));
            w.setPadding(0, dp(4), 0, dp(4));
            f.addView(w);
        }
        for (int i = 0; i < items.length(); i++) {
            JSONArray x = items.optJSONArray(i);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(4), 0, dp(4));
            TextView cat = pill(ICONS[x.optInt(2)], false);
            cat.setOnClickListener(v -> {
                int c = (x.optInt(2) + 1) % CATS.length;
                try { x.put(2, c); } catch (Exception ignored) { }
                ((TextView) v).setText(ICONS[c]);
                Toast.makeText(this, L.t(CATS[c]), Toast.LENGTH_SHORT).show();
            });
            row.addView(cat);
            TextView n = text(15, ink, false);
            n.setText("  " + x.optString(0));
            n.setSingleLine(true);
            row.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
            EditText pr = new EditText(this);
            pr.setText(String.format(Locale.ROOT, "%.2f", x.optDouble(1)));
            pr.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            pr.setSelectAllOnFocus(true);
            pr.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void afterTextChanged(android.text.Editable s) {
                    try { x.put(1, Double.parseDouble(s.toString().replace(',', '.'))); } catch (Exception ignored) { }
                }
            });
            row.addView(pr, new LinearLayout.LayoutParams(dp(90), -2));
            f.addView(row);
        }
        TextView hint = text(12, ink3, false);
        hint.setText(L.t("Symbol tippen = Kategorie wechseln: 🥦 Essen · 🍫 Snacks & Drinks · 🧴 Haushalt · 🍽 Auswärts · 📦 Anderes"));
        hint.setPadding(0, dp(8), 0, 0);
        f.addView(hint);
        ScrollView sv = new ScrollView(this);
        sv.addView(f);
        new AlertDialog.Builder(this).setTitle(L.t("🧾 Beleg prüfen")).setView(sv)
            .setPositiveButton(L.t("Speichern"), (d, w) -> {
                float s2 = 0;
                for (int i = 0; i < items.length(); i++) s2 += (float) items.optJSONArray(i).optDouble(1);
                try {
                    r.put("store", store.getText().toString().trim());
                    r.put("items", items);
                    if (Math.abs(s2 - (float) r.optDouble("total", s2)) > 0.04f && Math.abs(s2 - (float) r.optDouble("sum", s2)) > 0.04f) r.put("total", s2);
                    if (!r.has("total")) r.put("total", s2);
                } catch (Exception ignored) { }
                JSONArray a = list();
                try { if (idx >= 0) a.put(idx, r); else a.put(r); } catch (Exception ignored) { }
                store(a);
                render();
            }).setNegativeButton(L.t("Abbrechen"), null).show();
    }

    /** A cash amount or a meal out: amount + category, no receipt needed. */
    private void manual() {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(6), dp(20), 0);
        EditText amt = new EditText(this);
        amt.setHint(L.t("Betrag in CHF"));
        amt.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        EditText what = new EditText(this);
        what.setHint(L.t("Was? (z. B. Mensa, Kebab, Busbillett)"));
        what.setSingleLine(true);
        f.addView(amt);
        f.addView(what);
        final int[] cat = {3};
        LinearLayout cats = new LinearLayout(this);
        List<TextView> pills = new ArrayList<>();
        for (int i = 0; i < CATS.length; i++) {
            final int k = i;
            TextView p = pill(ICONS[i] + " " + L.t(CATS[i]), i == cat[0]);
            pills.add(p);
            p.setOnClickListener(v -> {
                cat[0] = k;
                for (int j = 0; j < pills.size(); j++) {
                    TextView fresh = pill("", j == k);
                    pills.get(j).setBackground(fresh.getBackground());
                    pills.get(j).setTextColor(fresh.getCurrentTextColor());
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(0, dp(8), dp(6), 0);
            cats.addView(p, lp);
        }
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(cats);
        f.addView(hs);
        new AlertDialog.Builder(this).setTitle(L.t("+ Betrag")).setView(f)
            .setPositiveButton(L.t("Speichern"), (d, w) -> {
                float v = money(amt.getText().toString().contains(".") || amt.getText().toString().contains(",")
                    ? amt.getText().toString() : amt.getText().toString() + ".00");
                if (v <= 0) { Toast.makeText(this, L.t("Betrag fehlt"), Toast.LENGTH_SHORT).show(); return; }
                String name = what.getText().toString().trim();
                if (name.isEmpty()) name = L.t(CATS[cat[0]]);
                try {
                    JSONObject r = new JSONObject().put("t", System.currentTimeMillis()).put("store", name)
                        .put("items", new JSONArray().put(new JSONArray().put(name).put(v).put(cat[0]))).put("total", v);
                    JSONArray a = list();
                    a.put(r);
                    store(a);
                } catch (Exception ignored) { }
                render();
            }).setNegativeButton(L.t("Abbrechen"), null).show();
    }

    private void setBudget() {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf(budget()));
        LinearLayout f = new LinearLayout(this);
        f.setPadding(dp(20), dp(6), dp(20), 0);
        f.addView(e, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this).setTitle(L.t("Budget pro Monat (CHF)")).setView(f)
            .setPositiveButton("OK", (d, w) -> {
                try { prefs.edit().putInt("budget", Math.max(1, Integer.parseInt(e.getText().toString().trim()))).apply(); } catch (Exception ignored) { }
                render();
            }).setNegativeButton(L.t("Abbrechen"), null).show();
    }

    /* ---------------- views ---------------- */

    private LinearLayout box() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable d = new GradientDrawable();
        d.setColor(card);
        d.setStroke(dp(1), line);
        d.setCornerRadius(dp(8));
        c.setBackground(d);
        return c;
    }

    private TextView pill(String s, boolean on) {
        TextView t = mono(12, on ? bg : ink);
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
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
