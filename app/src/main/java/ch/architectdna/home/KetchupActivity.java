package ch.architectdna.home;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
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
import java.text.SimpleDateFormat;
import java.util.Locale;

/**
 * ARC Ketchup – lost the thread in class? Photo of the board → what the teacher is explaining,
 * in plain words, the rules with examples, and a few real questions to ask right now (in the
 * lesson's language). One more tap answers your own question about the same board.
 */
public class KetchupActivity extends Activity {

    private static final String API = "https://architect-dna.ch/api/ketchup";

    private SharedPreferences prefs;
    private int bg, card, line, ink, ink2, ink3, accent;
    private LinearLayout col;
    private ScrollView scroll;
    private final Handler main = new Handler(Looper.getMainLooper());
    private JSONObject result;          // the current catch-up
    private String answer = "", asked = "";
    private boolean loading, asking;
    private Uri photoUri;

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        prefs = getSharedPreferences("ketchup", MODE_PRIVATE);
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
        try {
            JSONArray h = history();
            if (h.length() > 0) result = h.getJSONObject(0).getJSONObject("r");
        } catch (Exception ignored) { }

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
        render();
    }

    /* ================= layout ================= */

    private void render() {
        col.removeAllViews();
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView tag = mono(11, accent);
        tag.setText(L.t("— ARC KETCHUP"));
        tag.setLetterSpacing(0.2f);
        head.addView(tag, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView x = pill("✕", false);
        x.setOnClickListener(v -> finish());
        head.addView(x);
        col.addView(head);

        TextView title = text(32, ink, true);
        title.setText(L.t("Was läuft gerade?"));
        title.setLetterSpacing(-0.03f);
        title.setPadding(0, dp(10), 0, dp(14));
        col.addView(title);

        LinearLayout acts = new LinearLayout(this);
        TextView cam = button(loading ? L.t("Liest die Tafel …") : L.t("📷 Tafel fotografieren"));
        cam.setOnClickListener(v -> { if (!loading) takePhoto(); });
        acts.addView(cam, new LinearLayout.LayoutParams(0, dp(56), 1f));
        TextView pick = pill(L.t("🖼 Bild"), false);
        pick.setOnClickListener(v -> { if (!loading) pickImage(); });
        acts.addView(pick, lp(-2, dp(56), dp(8), 0, 0, 0));
        col.addView(acts);

        if (result == null) {
            col.addView(hint(L.t("Den Faden verloren? Foto von der Tafel, Folie oder dem Whiteboard – ARC sagt dir, worum es gerade geht, mit Beispielen, und gibt dir echte Fragen, die du der Lehrperson stellen kannst.")));
        } else {
            show(result);
        }

        JSONArray h = history();
        if (h.length() > 1) {
            LinearLayout c = cardBox();
            c.addView(label(L.t("FRÜHER")));
            for (int i = 0; i < h.length(); i++) {
                JSONObject e = h.optJSONObject(i);
                if (e == null) continue;
                JSONObject r = e.optJSONObject("r");
                if (r == null || r == result) continue;
                TextView t = text(15, ink, false);
                t.setText(new SimpleDateFormat("dd.MM. HH:mm", Locale.GERMAN).format(e.optLong("t")) + "  ·  "
                    + r.optString("subject") + (r.optString("subject").isEmpty() ? "" : " – ") + r.optString("topic"));
                t.setPadding(0, dp(8), 0, dp(8));
                t.setOnClickListener(v -> { result = r; answer = ""; asked = ""; render(); scroll.scrollTo(0, 0); });
                c.addView(t);
            }
            if (c.getChildCount() > 1) col.addView(c, lp(-1, -2, 0, dp(16), 0, 0));
        }
    }

    private void show(JSONObject r) {
        LinearLayout top = cardBox();
        TextView sub = mono(11, accent);
        sub.setText(r.optString("subject").toUpperCase(Locale.ROOT));
        sub.setLetterSpacing(0.15f);
        top.addView(sub);
        TextView topic = text(24, ink, true);
        topic.setText(r.optString("topic"));
        top.addView(topic);
        TextView gist = text(17, ink, false);
        gist.setText(r.optString("gist"));
        gist.setLineSpacing(0, 1.25f);
        gist.setPadding(0, dp(8), 0, dp(4));
        top.addView(gist);
        col.addView(top, lp(-1, -2, 0, dp(16), 0, 0));

        JSONArray rules = r.optJSONArray("rules");
        if (rules != null && rules.length() > 0) {
            LinearLayout c = cardBox();
            c.addView(label(L.t("DAS STEHT AN DER TAFEL")));
            for (int i = 0; i < rules.length(); i++) {
                JSONObject o = rules.optJSONObject(i);
                if (o == null) continue;
                TextView t = text(16, ink, true);
                t.setText("• " + o.optString("rule"));
                t.setPadding(0, dp(8), 0, 0);
                c.addView(t);
                if (!o.optString("example").isEmpty()) {
                    TextView e = text(16, accent, false);
                    e.setText("   " + o.optString("example"));
                    e.setTypeface(Typeface.create("sans-serif", Typeface.ITALIC));
                    c.addView(e);
                }
            }
            col.addView(c, lp(-1, -2, 0, dp(12), 0, 0));
        }

        JSONArray qs = r.optJSONArray("questions");
        if (qs != null && qs.length() > 0) {
            LinearLayout c = cardBox();
            c.addView(label(L.t("FRAGEN, DIE DU JETZT STELLEN KANNST")));
            for (int i = 0; i < qs.length(); i++) {
                JSONObject o = qs.optJSONObject(i);
                if (o == null) continue;
                LinearLayout q = new LinearLayout(this);
                q.setOrientation(LinearLayout.VERTICAL);
                q.setPadding(0, dp(10), 0, dp(10));
                TextView big = text(19, ink, true);
                big.setText(o.optString("q"));
                q.addView(big);
                String de = o.optString("de");
                if (!de.isEmpty() && !de.equals(o.optString("q"))) {
                    TextView d = text(14, ink2, false);
                    d.setText(de);
                    q.addView(d);
                }
                if (!o.optString("why").isEmpty()) {
                    TextView w = mono(10, ink3);
                    w.setText(o.optString("why").toUpperCase(Locale.ROOT));
                    w.setPadding(0, dp(3), 0, 0);
                    q.addView(w);
                }
                q.setOnLongClickListener(v -> {
                    ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Frage", o.optString("q")));
                    Toast.makeText(this, L.t("Kopiert"), Toast.LENGTH_SHORT).show();
                    return true;
                });
                c.addView(q);
            }
            col.addView(c, lp(-1, -2, 0, dp(12), 0, 0));
        }

        JSONArray terms = r.optJSONArray("terms");
        if (terms != null && terms.length() > 0) {
            LinearLayout c = cardBox();
            c.addView(label(L.t("BEGRIFFE")));
            for (int i = 0; i < terms.length(); i++) {
                JSONObject o = terms.optJSONObject(i);
                if (o == null) continue;
                TextView t = text(15, ink, false);
                android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(o.optString("term"));
                sb.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, sb.length(), 0);
                sb.append("  ").append(o.optString("meaning"));
                t.setText(sb);
                t.setPadding(0, dp(5), 0, dp(5));
                c.addView(t);
            }
            col.addView(c, lp(-1, -2, 0, dp(12), 0, 0));
        }

        LinearLayout c = cardBox();
        c.addView(label(L.t("EIGENE FRAGE ZUR TAFEL")));
        EditText q = new EditText(this);
        q.setHint(L.t("z. B. Warum steht da «de» statt «du»?"));
        q.setHintTextColor(ink3);
        q.setTextColor(ink);
        q.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        q.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        q.setText(asked);
        c.addView(q);
        TextView go = button(asking ? "…" : L.t("Fragen"));
        go.setOnClickListener(v -> ask(q.getText().toString().trim()));
        c.addView(go, lp(-1, dp(48), 0, dp(8), 0, dp(4)));
        if (!answer.isEmpty()) {
            TextView a = text(16, ink, false);
            a.setText(answer);
            a.setLineSpacing(0, 1.25f);
            a.setPadding(0, dp(10), 0, dp(4));
            c.addView(a);
        }
        col.addView(c, lp(-1, -2, 0, dp(12), 0, 0));
    }

    /* ================= actions ================= */

    private File lastImage() { return new File(getFilesDir(), "ketchup_last.txt"); }

    private void ask(String question) {
        if (asking || question.isEmpty()) return;
        String img;
        try { img = new String(Files.readAllBytes(lastImage().toPath()), StandardCharsets.UTF_8); }
        catch (Exception e) { Toast.makeText(this, L.t("Mach zuerst ein Foto der Tafel."), Toast.LENGTH_SHORT).show(); return; }
        asking = true;
        asked = question;
        answer = "";
        render();
        call(req("frage", "image", img, "question", question), o -> {
            asking = false;
            answer = o.optString("answer");
            render();
        }, err -> {
            asking = false;
            Toast.makeText(this, L.t("Ging gerade nicht") + " (" + err + ")", Toast.LENGTH_LONG).show();
            render();
        });
    }

    private void takePhoto() {
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.CAMERA}, 80);
            return;
        }
        try {
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "arc-ketchup-" + System.currentTimeMillis() + ".jpg");
            cv.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            if (android.os.Build.VERSION.SDK_INT >= 29) cv.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ARC Ketchup");
            photoUri = getContentResolver().insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            startActivityForResult(new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
                .putExtra(android.provider.MediaStore.EXTRA_OUTPUT, photoUri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION), 81);
        } catch (RuntimeException e) {
            Toast.makeText(this, L.t("Keine Kamera-App gefunden. Nimm ein Bild aus der Galerie."), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == 80 && res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) takePhoto();
    }

    private void pickImage() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), 82);
        } catch (RuntimeException ignored) { }
    }

    @Override
    protected void onActivityResult(int reqCode, int res, Intent data) {
        super.onActivityResult(reqCode, res, data);
        if (reqCode == 81) {
            Uri u = photoUri;
            if (res == RESULT_OK && u != null) send(u, true);
            else if (u != null) try { getContentResolver().delete(u, null, null); } catch (RuntimeException ignored) { }
        } else if (reqCode == 82 && res == RESULT_OK && data != null && data.getData() != null) {
            send(data.getData(), false);
        }
    }

    private void send(Uri u, boolean deleteAfter) {
        loading = true;
        render();
        new Thread(() -> {
            String img = null;
            try { img = encode(u, 1800); } catch (Exception ignored) { }
            if (deleteAfter) try { getContentResolver().delete(u, null, null); } catch (RuntimeException ignored) { }
            String image = img;
            main.post(() -> {
                if (image == null) {
                    loading = false;
                    Toast.makeText(this, L.t("Bild liess sich nicht öffnen."), Toast.LENGTH_LONG).show();
                    render();
                    return;
                }
                try (FileOutputStream out = new FileOutputStream(lastImage())) {
                    out.write(image.getBytes(StandardCharsets.UTF_8));
                } catch (IOException ignored) { }
                call(req("catchup", "image", image), o -> {
                    loading = false;
                    result = o;
                    answer = "";
                    asked = "";
                    remember(o);
                    render();
                    scroll.scrollTo(0, 0);
                }, err -> {
                    loading = false;
                    Toast.makeText(this, L.t("Tafel lesen ging nicht") + " (" + err + ")", Toast.LENGTH_LONG).show();
                    render();
                });
            });
        }, "arc-ketchup-photo").start();
    }

    private JSONArray history() {
        try { return new JSONArray(prefs.getString("hist", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private void remember(JSONObject r) {
        JSONArray old = history(), n = new JSONArray();
        try {
            n.put(new JSONObject().put("t", System.currentTimeMillis()).put("r", r));
            for (int i = 0; i < Math.min(old.length(), 11); i++) n.put(old.get(i));
        } catch (Exception ignored) { }
        prefs.edit().putString("hist", n.toString()).apply();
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

    private static JSONObject req(String mode, String... kv) {
        JSONObject o = new JSONObject();
        try {
            o.put("mode", mode);
            for (int i = 0; i + 1 < kv.length; i += 2) o.put(kv[i], kv[i + 1]);
        } catch (Exception ignored) { }
        return o;
    }

    private void call(JSONObject body, Ok ok, Fail fail) {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(API).openConnection();
                c.setConnectTimeout(15_000);
                c.setReadTimeout(60_000);
                c.setDoOutput(true);
                c.setRequestMethod("POST");
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = c.getOutputStream()) { out.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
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
        }, "arc-ketchup-api").start();
    }

    /* ================= small helpers ================= */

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
        t.setPadding(0, dp(14), 0, dp(10));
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
        t.setBackground(box(on ? ink : card, on ? ink : line, 20));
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

    private LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(l, t, r, b);
        return p;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
