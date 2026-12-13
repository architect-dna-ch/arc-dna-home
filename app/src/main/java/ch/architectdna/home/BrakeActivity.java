package ch.architectdna.home;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.speech.RecognizerIntent;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Calendar;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * ARC Brake – a 60-second circuit-breaker for thought spirals at night.
 * 1. Body check (hungry · tired · cold/tense) → a depleted body is "low-battery noise", not an emergency.
 * 2. Park the loop in the Tomorrow Box: encrypted on this device, locked until 9:00.
 * 3. One physical next step, then a calm breathing screen that closes the app by itself.
 * No account, no cloud, no streaks.
 */
public class BrakeActivity extends Activity {
    /** ARC palette: warm off-white, ink and rust (dark variant at night). AMBER is the ARC rust accent. */
    private int BG, CARD, LINE, AMBER, TEXT, TEXT2, TEXT3;
    private boolean night;
    private static final int VOICE = 71;
    private static final String KEY = "arc_brake_box";

    private SharedPreferences prefs;
    private final boolean[] low = new boolean[3];           // hungry, tired, cold/tense
    private final TextView[] pills = new TextView[3];
    private TextView badge, verdict, step;
    private EditText loop;
    private FrameLayout root;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("brake", MODE_PRIVATE);
        night = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
            == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        BG = night ? 0xFF121211 : 0xFFFAFAF8;
        CARD = night ? 0xFF1C1C1A : 0xFFFFFFFF;
        LINE = night ? 0xFF2C2C2A : 0xFFE0E0D8;
        TEXT = night ? 0xFFEDEDE8 : 0xFF1A1A1A;
        TEXT2 = night ? 0xFFA5A5A0 : 0xFF5A5A58;
        TEXT3 = night ? 0xFF6F6E69 : 0xFF9A9A98;
        AMBER = night ? 0xFFD9472F : 0xFFB5271E;
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(22), dp(18), dp(22), dp(28));
        sv.addView(col);
        int w = Math.min(getResources().getDisplayMetrics().widthPixels, dp(620));
        root.addView(sv, new FrameLayout.LayoutParams(w, -1, Gravity.CENTER_HORIZONTAL));
        setContentView(root);

        // header: ANCHOR · Tomorrow Box (n)
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        View dash = new View(this);
        dash.setBackgroundColor(AMBER);
        head.addView(dash, new LinearLayout.LayoutParams(dp(22), dp(2)));
        TextView name = mono(10, TEXT3);
        name.setText("ARC BRAKE");
        name.setLetterSpacing(0.24f);
        name.setPadding(dp(10), 0, 0, 0);
        head.addView(name);
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        badge = mono(12, TEXT);
        badge.setPadding(dp(14), dp(9), dp(14), dp(9));
        badge.setBackground(round(0, LINE, 20));
        badge.setOnClickListener(v -> openBox());
        head.addView(badge);
        col.addView(head);

        TextView h1 = new TextView(this);
        h1.setText(L.t("Dein Kopf ist überlastet, nicht kaputt."));
        h1.setTextColor(TEXT);
        h1.setTextSize(30);
        h1.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        h1.setLetterSpacing(-0.05f);
        h1.setPadding(0, dp(26), 0, dp(4));
        col.addView(h1);
        TextView h2 = new TextView(this);
        h2.setText(L.t("Prüf zuerst deinen Körper, bevor du der Spirale glaubst."));
        h2.setTextColor(TEXT2);
        h2.setTextSize(15);
        col.addView(h2);

        // 1. body check
        LinearLayout c1 = card(col, L.t("1. KÖRPER-CHECK  ·  tipp, was fehlt"));
        LinearLayout pr = new LinearLayout(this);
        String[] pl = {L.t("Hungrig"), L.t("Müde"), L.t("Kalt / Angespannt")};
        for (int i = 0; i < 3; i++) {
            int k = i;
            TextView t = new TextView(this);
            t.setText(pl[i]);
            t.setTextSize(16);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(8), dp(16), dp(8), dp(16));
            t.setOnClickListener(v -> { low[k] = !low[k]; paint(); });
            pills[i] = t;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMargins(i == 0 ? 0 : dp(6), 0, i == 2 ? 0 : dp(6), 0);
            pr.addView(t, lp);
        }
        c1.addView(pr);
        verdict = new TextView(this);
        verdict.setTextColor(AMBER);
        verdict.setTextSize(14);
        verdict.setPadding(0, dp(12), 0, 0);
        c1.addView(verdict);

        // 2. park the loop
        LinearLayout c2 = card(col, L.t("2. SCHLEIFE PARKEN  ·  gesperrt bis 9:00"));
        TextView q = new TextView(this);
        q.setText(L.t("Welche Frage willst du gerade lösen, die bis morgen warten kann?"));
        q.setTextColor(TEXT);
        q.setTextSize(15);
        c2.addView(q);
        loop = new EditText(this);
        loop.setTextColor(TEXT);
        loop.setHintTextColor(TEXT3);
        loop.setHint(L.t("z. B. «Habe ich mein Semester ruiniert?»"));
        loop.setTextSize(16);
        loop.setMinLines(2);
        loop.setGravity(Gravity.TOP | Gravity.START);
        loop.setPadding(dp(14), dp(12), dp(14), dp(12));
        loop.setBackground(round(BG, LINE, 12));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2);
        ll.setMargins(0, dp(12), 0, dp(12));
        c2.addView(loop, ll);
        LinearLayout r2 = new LinearLayout(this);
        r2.setGravity(Gravity.CENTER_VERTICAL);
        TextView mic = button("🎙", false);
        mic.setOnClickListener(v -> voice());
        r2.addView(mic);
        r2.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView lock = button(L.t("🔒 Bis 9 Uhr sperren"), true);
        lock.setOnClickListener(v -> park());
        r2.addView(lock);
        c2.addView(r2);

        // 3. one next step
        LinearLayout c3 = card(col, L.t("3. EIN NÄCHSTER SCHRITT"));
        step = new TextView(this);
        step.setTextColor(TEXT);
        step.setTextSize(19);
        step.setLineSpacing(dp(3), 1f);
        c3.addView(step);
        TextView paused = new TextView(this);
        paused.setText(L.t("Alles andere ist pausiert."));
        paused.setTextColor(TEXT2);
        paused.setTextSize(14);
        paused.setPadding(0, dp(6), 0, dp(14));
        c3.addView(paused);
        TextView done = button(L.t("Erledigt — Bildschirm zu"), true);
        done.setGravity(Gravity.CENTER);
        c3.addView(done, new LinearLayout.LayoutParams(-1, -2));
        done.setOnClickListener(v -> goodnight());

        paint();
        paintBadge();
    }

    /* ---------- 1 + 3: body check decides the one step ---------- */

    private void paint() {
        for (int i = 0; i < 3; i++) {
            pills[i].setBackground(round(low[i] ? AMBER : CARD, low[i] ? AMBER : LINE, 16));
            pills[i].setTextColor(low[i] ? 0xFFFFFFFF : TEXT);
        }
        boolean h = low[0], t = low[1], c = low[2];
        verdict.setText(h || t || c ? L.t("Akku leer. Das ist Rauschen, kein Notfall – nichts davon muss heute Nacht entschieden werden.") : "");
        verdict.setVisibility(h || t || c ? View.VISIBLE : View.GONE);
        String s;
        if (h && t && c) s = L.t("Etwas Warmes trinken, eine Kleinigkeit essen, warme Socken an – dann ins Bett.");
        else if (h && t) s = L.t("Iss etwas Warmes, stell den Wecker für morgen und geh schlafen.");
        else if (h && c) s = L.t("Trink etwas Warmes und iss eine Kleinigkeit, in eine Decke gewickelt.");
        else if (t && c) s = L.t("Warme Socken an, Wecker stellen, ins Bett.");
        else if (h) s = L.t("Iss etwas Warmes und trink ein Glas Wasser.");
        else if (t) s = L.t("Stell den Wecker für morgen und leg dich hin. Licht aus.");
        else if (c) s = L.t("Zieh warme Socken an. Schultern dreimal hochziehen und fallen lassen.");
        else {
            int hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            s = hr >= 22 || hr < 5 ? L.t("Leg das Handy weg und geh schlafen.") : L.t("Öffne eine Lernseite – nur eine – für 15 Minuten.");
        }
        step.setText("→ " + s);
    }

    /* ---------- 2: the Tomorrow Box ---------- */

    private static long next9() {
        Calendar c = Calendar.getInstance();
        boolean before9 = c.get(Calendar.HOUR_OF_DAY) < 9;
        c.set(Calendar.HOUR_OF_DAY, 9);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (!before9) c.add(Calendar.DAY_OF_MONTH, 1);
        return c.getTimeInMillis();
    }

    private void park() {
        String s = loop.getText().toString().trim();
        if (s.isEmpty()) { Toast.makeText(this, L.t("Erst die Frage hinschreiben"), Toast.LENGTH_SHORT).show(); return; }
        JSONArray box = box();
        try { box.put(new JSONObject().put("t", s).put("until", next9()).put("at", System.currentTimeMillis())); } catch (Exception ignored) { }
        saveBox(box);
        // the thought visibly leaves: shrinks and flies into the badge
        int[] a = new int[2], bb = new int[2];
        loop.getLocationInWindow(a);
        badge.getLocationInWindow(bb);
        loop.animate().translationX(bb[0] - a[0] - loop.getWidth() / 2f + badge.getWidth() / 2f)
            .translationY(bb[1] - a[1] - loop.getHeight() / 2f + badge.getHeight() / 2f)
            .scaleX(0.05f).scaleY(0.05f).alpha(0f).setDuration(650).setInterpolator(new AccelerateInterpolator())
            .withEndAction(() -> {
                loop.setText("");
                loop.setTranslationX(0); loop.setTranslationY(0); loop.setScaleX(1); loop.setScaleY(1);
                loop.animate().alpha(1f).setDuration(300).start();
                paintBadge();
                ObjectAnimator.ofFloat(badge, "scaleX", 1f, 1.25f, 1f).setDuration(380).start();
                ObjectAnimator.ofFloat(badge, "scaleY", 1f, 1.25f, 1f).setDuration(380).start();
                Toast.makeText(this, L.t("Geparkt. Bis 9 Uhr musst du nichts damit tun."), Toast.LENGTH_SHORT).show();
            }).start();
    }

    private void paintBadge() {
        int n = box().length();
        badge.setText(L.t("Morgen-Box") + " (" + n + ")");
    }

    private static String left(long ms) {
        long m = Math.max(0, ms) / 60_000;
        return m >= 60 ? (m / 60) + " h " + (m % 60) + " min" : m + " min";
    }

    /** The box as a sheet: locked thoughts stay blurred with a countdown; after 9:00 they can be read and let go. */
    private void openBox() {
        JSONArray box = box();
        if (box.length() == 0) { Toast.makeText(this, L.t("Die Morgen-Box ist leer."), Toast.LENGTH_SHORT).show(); return; }
        long now = System.currentTimeMillis();
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x99000000);
        LinearLayout sh = new LinearLayout(this);
        sh.setOrientation(LinearLayout.VERTICAL);
        sh.setPadding(dp(22), dp(20), dp(22), dp(20));
        sh.setBackground(round(BG, LINE, 8));
        sh.setElevation(dp(16));
        sh.setClickable(true);
        LinearLayout th = new LinearLayout(this);
        th.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = new TextView(this);
        t.setText(L.t("Morgen-Box"));
        t.setTextColor(TEXT);
        t.setTextSize(24);
        t.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        t.setLetterSpacing(-0.04f);
        th.addView(t);
        long first = Long.MAX_VALUE;
        for (int i = 0; i < box.length(); i++) { long u = box.optJSONObject(i).optLong("until"); if (u > now) first = Math.min(first, u); }
        boolean anyLocked = first != Long.MAX_VALUE;
        TextView tag = mono(10, anyLocked ? AMBER : TEXT2);
        tag.setText(anyLocked ? L.t("ZEITGESPERRT") : L.t("OFFEN"));
        tag.setLetterSpacing(0.14f);
        tag.setPadding(dp(10), dp(5), dp(10), dp(5));
        tag.setBackground(round(0, anyLocked ? AMBER : LINE, 4));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
        tl.setMargins(dp(12), 0, 0, 0);
        th.addView(tag, tl);
        th.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView x = mono(16, TEXT2);
        x.setText("✕");
        x.setPadding(dp(10), dp(6), dp(4), dp(6));
        th.addView(x);
        sh.addView(th);
        if (anyLocked) {
            TextView u = mono(12, TEXT2);
            u.setText(L.t("Öffnet um 9:00") + "  ·  " + L.t("noch") + " " + left(first - now));
            u.setPadding(0, dp(6), 0, dp(14));
            sh.addView(u);
        }
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        java.text.SimpleDateFormat hm = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT);
        for (int i = box.length() - 1; i >= 0; i--) {
            JSONObject o = box.optJSONObject(i);
            int idx = i;
            boolean locked = o.optLong("until") > now;
            LinearLayout e = new LinearLayout(this);
            e.setOrientation(LinearLayout.VERTICAL);
            e.setPadding(dp(14), dp(12), dp(14), dp(12));
            e.setBackground(round(CARD, LINE, 6));
            LinearLayout r = new LinearLayout(this);
            TextView st = mono(11, locked ? AMBER : TEXT2);
            st.setText(locked ? "🔒 " + L.t("Gesperrt") + " · " + left(o.optLong("until") - now) : L.t("✓ Offen – mit klarem Kopf"));
            r.addView(st);
            r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
            TextView when = mono(11, TEXT3);
            when.setText(L.t("Geparkt") + " " + hm.format(new java.util.Date(o.optLong("at", now))));
            r.addView(when);
            e.addView(r);
            TextView body = new TextView(this);
            body.setTextColor(TEXT);
            body.setTextSize(16);
            body.setPadding(0, dp(8), 0, 0);
            if (locked) {
                body.setText(o.optString("t"));
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    body.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(dp(9), dp(9), android.graphics.Shader.TileMode.DECAL));
                } else {
                    body.setText(o.optString("t").replaceAll("\\S", "•"));
                }
                TextView why = mono(11, TEXT3);
                why.setText(L.t("Verborgen bis 9:00, damit du ruhen kannst."));
                why.setPadding(0, dp(6), 0, 0);
                e.addView(body);
                e.addView(why);
            } else {
                body.setText(o.optString("t"));
                e.addView(body);
                TextView gone = mono(12, AMBER);
                gone.setText(L.t("Erledigt – loslassen"));
                gone.setPadding(0, dp(10), 0, 0);
                gone.setOnClickListener(v -> { box.remove(idx); saveBox(box); paintBadge(); root.removeView(dim); if (box.length() > 0) openBox(); });
                e.addView(gone);
            }
            LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(-1, -2);
            el.setMargins(0, 0, 0, dp(10));
            list.addView(e, el);
        }
        ScrollView ls = new ScrollView(this);
        ls.addView(list);
        sh.addView(ls, new LinearLayout.LayoutParams(-1, -2));
        int w = Math.min(getResources().getDisplayMetrics().widthPixels - dp(32), dp(560));
        dim.addView(sh, new FrameLayout.LayoutParams(w, -2, Gravity.CENTER));
        dim.setOnClickListener(v -> root.removeView(dim));
        x.setOnClickListener(v -> root.removeView(dim));
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        dim.setAlpha(0f);
        dim.animate().alpha(1f).setDuration(180).start();
    }

    private void voice() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, L.t("Sag die Frage, die bis morgen warten kann"));
        try { startActivityForResult(i, VOICE); } catch (RuntimeException e) { Toast.makeText(this, L.t("Keine Spracheingabe auf diesem Gerät"), Toast.LENGTH_SHORT).show(); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != VOICE || res != RESULT_OK || data == null) return;
        ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (r != null && !r.isEmpty()) {
            String cur = loop.getText().toString().trim();
            loop.setText(cur.isEmpty() ? r.get(0) : cur + " " + r.get(0));
            loop.setSelection(loop.getText().length());
        }
    }

    /* ---------- encrypted on the device (Android Keystore, AES-GCM) ---------- */

    private SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY)) return ((KeyStore.SecretKeyEntry) ks.getEntry(KEY, null)).getSecretKey();
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }

    private JSONArray box() {
        String s = prefs.getString("box", null);
        if (s == null) return new JSONArray();
        try {
            byte[] all = Base64.decode(s, Base64.NO_WRAP);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 0, 12));
            return new JSONArray(new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void saveBox(JSONArray a) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = c.getIV(), ct = c.doFinal(a.toString().getBytes(StandardCharsets.UTF_8));
            byte[] all = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, all, 0, iv.length);
            System.arraycopy(ct, 0, all, iv.length, ct.length);
            prefs.edit().putString("box", Base64.encodeToString(all, Base64.NO_WRAP)).apply();
        } catch (Exception e) {
            Toast.makeText(this, L.t("Konnte nicht sicher speichern"), Toast.LENGTH_SHORT).show();
        }
    }

    /* ---------- the end: breathe, put the phone down, the app closes itself ---------- */

    private void goodnight() {
        FrameLayout g = new FrameLayout(this);
        g.setBackgroundColor(BG);
        g.setAlpha(0f);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(24), 0, dp(24), 0);
        // breathing rings: an outer halo, a ring, a rust point
        FrameLayout rings = new FrameLayout(this);
        View halo = ring(0x14000000 | (AMBER & 0xFFFFFF), 0);
        View ring = ring(0, (0x66 << 24) | (AMBER & 0xFFFFFF));
        View dot = ring(AMBER, 0);
        rings.addView(halo, new FrameLayout.LayoutParams(dp(200), dp(200), Gravity.CENTER));
        rings.addView(ring, new FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER));
        rings.addView(dot, new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER));
        col.addView(rings, new LinearLayout.LayoutParams(dp(220), dp(220)));
        TextView a = new TextView(this);
        a.setText(L.t("Leg das Handy jetzt weg."));
        a.setTextColor(TEXT);
        a.setTextSize(30);
        a.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        a.setLetterSpacing(-0.04f);
        a.setGravity(Gravity.CENTER);
        a.setPadding(0, dp(18), 0, dp(4));
        col.addView(a);
        TextView b2 = new TextView(this);
        b2.setText(L.t("Morgen beginnt um 9:00."));
        b2.setTextColor(AMBER);
        b2.setTextSize(18);
        b2.setGravity(Gravity.CENTER);
        col.addView(b2);
        LinearLayout task = new LinearLayout(this);
        task.setOrientation(LinearLayout.VERTICAL);
        task.setPadding(dp(18), dp(16), dp(18), dp(18));
        task.setBackground(round(CARD, LINE, 8));
        TextView tl = mono(10, TEXT3);
        tl.setText(L.t("DEINE EINZIGE AUFGABE JETZT"));
        tl.setLetterSpacing(0.2f);
        task.addView(tl);
        TextView tt = new TextView(this);
        tt.setText(step.getText().toString().replaceFirst("^→ ", "") + " " + L.t("Alles andere ist pausiert."));
        tt.setTextColor(TEXT);
        tt.setTextSize(18);
        tt.setPadding(0, dp(8), 0, 0);
        task.addView(tt);
        LinearLayout.LayoutParams kl = new LinearLayout.LayoutParams(Math.min(getResources().getDisplayMetrics().widthPixels - dp(48), dp(520)), -2);
        kl.setMargins(0, dp(26), 0, dp(16));
        col.addView(task, kl);
        int n = box().length();
        TextView cnt = new TextView(this);
        cnt.setText(n > 0 ? n + " " + L.t("Gedanken sicher in der Morgen-Box bis 9:00.") : "");
        cnt.setTextColor(TEXT2);
        cnt.setTextSize(14);
        cnt.setGravity(Gravity.CENTER);
        col.addView(cnt);
        TextView breathe = mono(11, TEXT3);
        breathe.setLetterSpacing(0.2f);
        breathe.setPadding(0, dp(18), 0, 0);
        col.addView(breathe);
        g.addView(col, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        TextView help = new TextView(this);
        help.setText(L.t("Wenn es zu viel wird: 143 · Die Dargebotene Hand, rund um die Uhr."));
        help.setTextColor(TEXT3);
        help.setTextSize(12);
        help.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        hl.setMargins(dp(24), 0, dp(24), dp(30));
        g.addView(help, hl);
        root.addView(g, new FrameLayout.LayoutParams(-1, -1));
        g.animate().alpha(1f).setDuration(600).start();
        // 4 s in, 6 s out
        ValueAnimator br = ValueAnimator.ofFloat(0f, 1f);
        br.setDuration(10_000);
        br.setRepeatCount(ValueAnimator.INFINITE);
        br.addUpdateListener(an -> {
            float f = (float) an.getAnimatedValue(), s;
            if (f < 0.4f) { s = 0.75f + 0.4f * (f / 0.4f); breathe.setText(L.t("EINATMEN")); }
            else { s = 1.15f - 0.4f * ((f - 0.4f) / 0.6f); breathe.setText(L.t("AUSATMEN")); }
            halo.setScaleX(s); halo.setScaleY(s);
            ring.setScaleX(0.85f + (s - 0.75f) * 0.5f); ring.setScaleY(0.85f + (s - 0.75f) * 0.5f);
        });
        br.start();
        g.setOnClickListener(v -> finishAndRemoveTask());
        g.postDelayed(this::finishAndRemoveTask, 70_000);               // it closes itself
    }

    private View ring(int fill, int stroke) {
        View v = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        if (stroke != 0) d.setStroke(dp(1.5f), stroke);
        v.setBackground(d);
        return v;
    }

    /* ---------- bits ---------- */

    private LinearLayout card(LinearLayout parent, String head) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(18), dp(16), dp(18), dp(18));
        c.setBackground(round(CARD, LINE, 8));
        TextView h = mono(11, TEXT2);
        h.setText(head);
        h.setLetterSpacing(0.12f);
        h.setPadding(0, 0, 0, dp(12));
        c.addView(h);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(20), 0, 0);
        parent.addView(c, lp);
        return c;
    }

    private TextView button(String s, boolean primary) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setTextColor(primary ? 0xFFFFFFFF : TEXT);
        t.setPadding(dp(20), dp(14), dp(20), dp(14));
        t.setBackground(round(primary ? AMBER : CARD, primary ? AMBER : LINE, 26));
        return t;
    }

    private GradientDrawable round(int fill, int stroke, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setStroke(dp(1), stroke);
        g.setCornerRadius(dp(r));
        return g;
    }

    private TextView mono(int sp, int col) {
        TextView t = new TextView(this);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(sp);
        t.setTextColor(col);
        return t;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
