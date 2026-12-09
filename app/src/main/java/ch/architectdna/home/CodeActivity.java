package ch.architectdna.home;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ARC Code: the real source of every ARC tool, read live from the private repository with your own
 * token (the same one the updater uses) – nothing of it ships inside the public APK. Each file shows
 * its last changes in plain words first, then the code with colours and line numbers.
 */
public class CodeActivity extends Activity {

    private static final String API = "https://api.github.com/repos/architect-dna-ch/arc-dna-home";
    private static final String DIR = "app/src/main/java/ch/architectdna/home";
    private static final int BG = 0xFF14130F, CARD = 0xFF1E1C18, INK = 0xFFEDE8DE, INK2 = 0xFFA39B8E, INK3 = 0xFF6E675C,
        RUST = 0xFFE0613F, KEY = 0xFFE0613F, STR = 0xFF9BCB78, COM = 0xFF7D766A, NUM = 0xFFE3B65A, TYPE = 0xFF7FB6E8;

    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout col;
    private String token;
    private float d;
    private final List<String[]> files = new ArrayList<>();     // name, path, size

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        SharedPreferences prefs = getSharedPreferences("home", MODE_PRIVATE);
        token = new Updater(this, prefs, (t, a) -> { }).token();
        getWindow().setStatusBarColor(BG);
        list();
    }

    @Override public void onBackPressed() { if (inFile) { inFile = false; list(); } else super.onBackPressed(); }
    private boolean inFile;

    private void frame() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(26), dp(18), dp(40));
        sv.addView(col);
        setContentView(sv);
    }

    private void list() {
        frame();
        TextView eye = t("⌘  ARC CODE", 12, RUST, true); eye.setLetterSpacing(0.18f); col.addView(eye);
        col.addView(t(L.t("Der echte Code hinter jedem ARC-Werkzeug. Live aus deinem privaten Repo."), 14, INK2, false));
        if (token == null || token.isEmpty()) {
            col.addView(t(L.t("\nKein GitHub-Token gespeichert. In ARC-DNA → Update → Token einfügen (derselbe wie fürs Update)."), 14, INK, false));
            return;
        }
        EditText search = new EditText(this);
        search.setHint(L.t("Suchen … (z. B. Board, Snake, Guard)"));
        search.setTextColor(INK);
        search.setHintTextColor(INK3);
        search.setSingleLine();
        col.addView(search);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        col.addView(box);
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            public void afterTextChanged(android.text.Editable s) { render(box, s.toString()); }
        });
        if (!files.isEmpty()) { render(box, ""); return; }
        box.addView(t(L.t("Lade Dateien …"), 13, INK3, false));
        new Thread(() -> {
            try {
                JSONArray a = new JSONArray(get(API + "/contents/" + DIR));
                List<String[]> out = new ArrayList<>();
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    if (!o.getString("name").endsWith(".java")) continue;
                    out.add(new String[]{o.getString("name").replace(".java", ""), o.getString("path"), String.valueOf(o.getLong("size"))});
                }
                out.sort((x, y) -> Long.compare(Long.parseLong(y[2]), Long.parseLong(x[2])));
                main.post(() -> { files.clear(); files.addAll(out); render(box, search.getText().toString()); });
            } catch (Exception e) {
                main.post(() -> { box.removeAllViews(); box.addView(t(L.t("Ging nicht: ") + e.getMessage(), 13, RUST, false)); });
            }
        }, "arc-code-list").start();
    }

    private void render(LinearLayout box, String q) {
        box.removeAllViews();
        String ql = q.trim().toLowerCase(java.util.Locale.ROOT);
        for (String[] f : files) {
            if (!ql.isEmpty() && !f[0].toLowerCase(java.util.Locale.ROOT).contains(ql)) continue;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setColor(CARD); g.setCornerRadius(dp(10));
            row.setBackground(g);
            row.addView(t(nice(f[0]), 16, INK, true));
            long kb = Long.parseLong(f[2]) / 1024;
            row.addView(t(f[0] + ".java · " + (kb > 0 ? kb + " KB" : f[2] + " B") + " · ~" + Long.parseLong(f[2]) / 45 + L.t(" Zeilen"), 12, INK3, false));
            row.setOnClickListener(v -> open(f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(8);
            box.addView(row, lp);
        }
    }

    /** BoardActivity → "Board", ScreenCoverService → "Screen Cover". */
    private static String nice(String cls) {
        String s = cls.replaceAll("(Activity|Service|Receiver)$", "");
        return s.replaceAll("([a-z])([A-Z])", "$1 $2");
    }

    private void open(String[] f) {
        inFile = true;
        frame();
        TextView back = t(L.t("← alle Dateien"), 13, RUST, true);
        back.setOnClickListener(v -> { inFile = false; list(); });
        col.addView(back);
        col.addView(t(nice(f[0]), 26, INK, true));
        TextView changes = t(L.t("Letzte Änderungen …"), 13, INK2, false);
        col.addView(changes);
        TextView code = new TextView(this);
        code.setTypeface(Typeface.MONOSPACE);
        code.setTextSize(12.5f);
        code.setTextColor(INK);
        code.setTextIsSelectable(true);
        code.setText(L.t("Lade Code …"));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.addView(code);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(16);
        col.addView(hs, lp);
        new Thread(() -> {
            try {
                JSONArray cs = new JSONArray(get(API + "/commits?per_page=6&path=" + f[1]));
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < cs.length(); i++) {
                    JSONObject c = cs.getJSONObject(i).getJSONObject("commit");
                    String msg = c.getString("message").split("\n")[0];
                    String date = c.getJSONObject("author").getString("date").substring(0, 10);
                    sb.append("• ").append(date).append("  ").append(msg).append('\n');
                }
                String hist = sb.toString().trim();
                main.post(() -> changes.setText(hist.isEmpty() ? "" : hist));
            } catch (Exception e) { main.post(() -> changes.setText("")); }
            try {
                String src = getRaw(API + "/contents/" + f[1]);
                CharSequence pretty = highlight(src);
                main.post(() -> code.setText(pretty));
            } catch (Exception e) {
                main.post(() -> code.setText(L.t("Ging nicht: ") + e.getMessage()));
            }
        }, "arc-code-file").start();
    }

    private static final Pattern TOKENS = Pattern.compile(
        "(//[^\\n]*|/\\*[\\s\\S]*?\\*/)|(\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])')|\\b(\\d+(?:\\.\\d+)?[fFL]?)\\b|\\b(" +
        "public|private|protected|static|final|class|interface|enum|extends|implements|new|return|if|else|for|while|do|switch|case|default|break|continue|try|catch|finally|throw|throws|void|boolean|int|long|float|double|char|byte|short|this|super|null|true|false|import|package|instanceof|synchronized|volatile|abstract)\\b|\\b([A-Z][A-Za-z0-9_]*)\\b");

    /** Line numbers plus colours: comments grey, strings green, numbers gold, keywords rust, types blue. */
    private static CharSequence highlight(String src) {
        String[] lines = src.split("\n", -1);
        StringBuilder all = new StringBuilder();
        int w = String.valueOf(lines.length).length();
        List<int[]> nums = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            String n = String.format(java.util.Locale.ROOT, "%" + w + "d  ", i + 1);
            nums.add(new int[]{all.length(), all.length() + n.length()});
            all.append(n).append(lines[i]).append('\n');
        }
        SpannableStringBuilder sb = new SpannableStringBuilder(all);
        for (int[] r : nums) sb.setSpan(new ForegroundColorSpan(0xFF4A453D), r[0], r[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        Matcher m = TOKENS.matcher(all);
        while (m.find()) {
            int col = m.group(1) != null ? COM : m.group(2) != null ? STR : m.group(3) != null ? NUM : m.group(4) != null ? KEY : TYPE;
            sb.setSpan(new ForegroundColorSpan(col), m.start(), m.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (m.group(4) != null) sb.setSpan(new StyleSpan(Typeface.BOLD), m.start(), m.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    private String get(String url) throws Exception { return fetch(url, "application/vnd.github+json"); }
    private String getRaw(String url) throws Exception { return fetch(url, "application/vnd.github.raw+json"); }

    private String fetch(String url, String accept) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("Accept", accept);
        c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        c.setRequestProperty("Authorization", "Bearer " + token);
        int code = c.getResponseCode();
        if (code == 401) throw new Exception(L.t("Token abgelaufen – in ARC-DNA neu einfügen"));
        if (code != 200) throw new Exception("GitHub " + code);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
            return o.toString("UTF-8");
        }
    }

    private TextView t(String s, float size, int colour, boolean bold) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(size);
        v.setTextColor(colour);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setPadding(0, dp(4), 0, dp(4));
        return v;
    }

    private int dp(float v) { return Math.round(v * d); }
}
