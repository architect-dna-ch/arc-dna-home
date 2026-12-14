package ch.architectdna.one;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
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
import java.util.List;
import java.util.Locale;

/**
 * ARC One — a home screen with exactly one thing on it: what you're going for right now.
 *
 * The launcher grew into a remote with 70 buttons. This one shows a single sentence, as big as the
 * screen allows, with how long you've held it. Come back after an hour or more and it asks
 * "Noch dran?" — keep going, write a new one, or mark it done (done ones are counted). Swipe up
 * anywhere for a search field over your apps; nothing else lives on the screen.
 *
 * Launcher Nr. 5 — its own app (ch.architectdna.one), updates itself from the public mirror.
 */
public class OneHomeActivity extends Activity {

    private static final long STALE = 60 * 60_000L;          // ask "Noch dran?" after an hour away
    private int INK = 0xFFF4F1EC, INK2 = 0xFFA9A39A, INK3 = 0xFF6F6A63,
        BG = 0xFF0E0D0C, CARD = 0xFF1B1916, LINE = 0xFF2B2824, RUST = 0xFFE0573B;
    /** Look (Pinterest-style home setups): colours + clock/headline faces. Picked in ⋯ → App → Look. */
    private boolean lightLook;
    private Typeface clockFace = Typeface.create("sans-serif-light", Typeface.NORMAL), headFace = Typeface.create("sans-serif-black", Typeface.NORMAL);
    private float clockSize = 30;
    static final String[][] LOOKS = {
        // id, name, bg, card, line, ink, ink2, ink3, accent, light(1/0), clock face, head face, clock size
        {"midnight", "Midnight", "0E0D0C", "1B1916", "2B2824", "F4F1EC", "A9A39A", "6F6A63", "E0573B", "0", "sans-serif-light", "sans-serif-black", "30"},
        {"latte", "Latte", "ECE4D8", "F7F2EA", "DCD2C2", "2B2420", "7A6E62", "A89B8C", "9C6B4E", "1", "serif", "serif", "64"},
        {"academia", "Dark Academia", "1B1712", "26201A", "3A3126", "E9DFC9", "B3A68B", "7D735F", "B08D57", "0", "serif", "serif", "64"},
        {"matcha", "Matcha", "E3EADB", "F1F5EC", "CCD8C3", "23301F", "5E6E57", "8E9C86", "5A8A4A", "1", "sans-serif-thin", "sans-serif-medium", "72"},
        {"chrome", "Y2K Chrome", "0A0A12", "16162A", "2A2A48", "F0F0FF", "A9A9D6", "6D6D9E", "C8A2FF", "0", "monospace", "sans-serif-black", "56"},
        {"cherry", "Cherry", "1A0B0E", "2A1216", "3D1A20", "FCE8EC", "D49BA6", "8E5A64", "FF4D6D", "0", "sans-serif-thin", "serif", "72"},
        {"bubblegum", "Bubblegum", "FF9ED8", "FFC6EA", "FF7CCB", "1A1033", "4E2466", "7E4E92", "7B2FF7", "1", "sans-serif-black", "sans-serif-black", "72"},
    };

    private void applyLook() {
        String id = prefs.getString("look", "midnight");
        String[] L0 = LOOKS[0];
        for (String[] l : LOOKS) if (l[0].equals(id)) L0 = l;
        BG = 0xFF000000 | Integer.parseInt(L0[2], 16); CARD = 0xFF000000 | Integer.parseInt(L0[3], 16); LINE = 0xFF000000 | Integer.parseInt(L0[4], 16);
        INK = 0xFF000000 | Integer.parseInt(L0[5], 16); INK2 = 0xFF000000 | Integer.parseInt(L0[6], 16); INK3 = 0xFF000000 | Integer.parseInt(L0[7], 16);
        RUST = 0xFF000000 | Integer.parseInt(L0[8], 16);
        lightLook = "1".equals(L0[9]);
        boolean serifClock = L0[10].equals("serif");
        clockFace = Typeface.create(L0[10], serifClock ? Typeface.NORMAL : Typeface.NORMAL);
        headFace = Typeface.create(L0[11], L0[11].equals("serif") ? Typeface.BOLD : Typeface.NORMAL);
        clockSize = Float.parseFloat(L0[12]);
    }

    /** Your own photo behind everything, with a scrim in the look's colour so text stays readable. */
    private void applyPhoto() {
        if (prefs.getBoolean("look_wall", false)) {        // your phone's own wallpaper behind ARC One (off by default — landing stays solid)
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
            getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            root.setBackgroundColor((0xD8 << 24) | (BG & 0xFFFFFF));   // strong scrim: a hint of wallpaper, text stays crisp
            return;
        }
        String u = prefs.getString("look_photo", "");
        if (u.isEmpty()) { root.setBackgroundColor(BG); return; }
        try (java.io.InputStream in = getContentResolver().openInputStream(android.net.Uri.parse(u))) {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = 2;
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(in, null, o);
            if (bm == null) { root.setBackgroundColor(BG); return; }
            android.graphics.drawable.BitmapDrawable bd = new android.graphics.drawable.BitmapDrawable(getResources(), bm) {
                @Override public void draw(android.graphics.Canvas c) {           // centre-crop
                    android.graphics.Rect b = getBounds();
                    float k = Math.max(b.width() / (float) bm.getWidth(), b.height() / (float) bm.getHeight());
                    float w = bm.getWidth() * k, h = bm.getHeight() * k;
                    c.drawBitmap(bm, null, new android.graphics.RectF(b.centerX() - w / 2, b.centerY() - h / 2, b.centerX() + w / 2, b.centerY() + h / 2), getPaint());
                }
            };
            android.graphics.drawable.ColorDrawable scrim = new android.graphics.drawable.ColorDrawable((0xA6 << 24) | (BG & 0xFFFFFF));
            root.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{bd, scrim}));
        } catch (Exception e) { root.setBackgroundColor(BG); }
    }

    private void barIcons() {
        if (android.os.Build.VERSION.SDK_INT < 30 || getWindow().getInsetsController() == null) return;
        int bits = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        getWindow().getInsetsController().setSystemBarsAppearance(lightLook ? bits : 0, bits);
    }

    /** The look picker: swatches with the clock and a line of the goal in each look. */
    private void showLooks() {
        final FrameLayout sheet = new FrameLayout(this);
        sheet.setBackgroundColor((0xF2 << 24) | (BG & 0xFFFFFF));
        sheet.setClickable(true);
        ScrollView sv = new ScrollView(this);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(20), dp(26), dp(20), dp(40));
        sv.addView(c);
        sheet.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(28, INK, headFace); title.setText(L.t("Look"));
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView x = text(26, INK2, Typeface.DEFAULT); x.setText("✕"); x.setPadding(dp(14), dp(4), dp(4), dp(4));
        x.setOnClickListener(v -> root.removeView(sheet));
        head.addView(x);
        c.addView(head);
        String cur = prefs.getString("look", "midnight");
        LinearLayout grid = null;
        for (int i = 0; i < LOOKS.length; i++) {
            final String[] l = LOOKS[i];
            if (i % 2 == 0) { grid = new LinearLayout(this); LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, -2); gl.topMargin = dp(12); c.addView(grid, gl); }
            int bg = 0xFF000000 | Integer.parseInt(l[2], 16), ink = 0xFF000000 | Integer.parseInt(l[5], 16), acc = 0xFF000000 | Integer.parseInt(l[8], 16);
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setPadding(dp(14), dp(14), dp(14), dp(14));
            GradientDrawable g = new GradientDrawable(); g.setColor(bg); g.setCornerRadius(dp(18));
            g.setStroke(dp(l[0].equals(cur) ? 3 : 1), l[0].equals(cur) ? acc : LINE);
            tile.setBackground(g);
            TextView ck = new TextView(this); ck.setText("17:00"); ck.setTextColor(ink); ck.setTextSize(30);
            ck.setTypeface(Typeface.create(l[10], Typeface.NORMAL));
            TextView gl2 = new TextView(this); gl2.setText(L.t("Mein Ziel")); gl2.setTextColor(ink); gl2.setTextSize(15);
            gl2.setTypeface(Typeface.create(l[11], l[11].equals("serif") ? Typeface.BOLD : Typeface.NORMAL));
            View dot = new View(this); GradientDrawable dg = new GradientDrawable(); dg.setColor(acc); dg.setCornerRadius(dp(3)); dot.setBackground(dg);
            TextView nm = new TextView(this); nm.setText(l[1]); nm.setTextColor((0xAA << 24) | (ink & 0xFFFFFF)); nm.setTextSize(11);
            nm.setTypeface(Typeface.create("monospace", Typeface.BOLD)); nm.setLetterSpacing(0.12f);
            tile.addView(ck); tile.addView(gl2);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(28), dp(5)); dl.topMargin = dp(8); dl.bottomMargin = dp(8);
            tile.addView(dot, dl); tile.addView(nm);
            tile.setOnClickListener(v -> { confirm(v); prefs.edit().putString("look", l[0]).apply(); recreate(); });
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1f);
            tl.setMargins(i % 2 == 0 ? 0 : dp(6), 0, i % 2 == 0 ? dp(6) : 0, 0);
            grid.addView(tile, tl);
        }
        c.addView(section(L.t("Hintergrund")));
        c.addView(linkRow("📱", prefs.getBoolean("look_wall", false) ? L.t("Handy-Hintergrund: an") : L.t("Handy-Hintergrund verwenden"),
            L.t("Dein normales Hintergrundbild, abgedunkelt im Look"), v -> {
            prefs.edit().putBoolean("look_wall", !prefs.getBoolean("look_wall", false)).remove("look_photo").apply(); recreate();
        }));
        c.addView(linkRow("🖼", L.t("Eigenes Foto"), L.t("Ein Bild aus der Galerie, abgedunkelt im Look"), v -> {
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 77);
            } catch (Exception e) { Toast.makeText(this, L.t("Keine Galerie gefunden."), Toast.LENGTH_SHORT).show(); }
        }));
        if (!prefs.getString("look_photo", "").isEmpty())
            c.addView(linkRow("✕", L.t("Foto entfernen"), L.t("Zurück zur Farbe des Looks"), v -> { prefs.edit().remove("look_photo").apply(); recreate(); }));
        root.addView(sheet, new FrameLayout.LayoutParams(-1, -1));
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 77 && res == RESULT_OK && data != null && data.getData() != null) {
            try { getContentResolver().takePersistableUriPermission(data.getData(), Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) { }
            prefs.edit().putString("look_photo", data.getData().toString()).putBoolean("look_wall", false).apply();
            recreate();
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;

    private FrameLayout root;
    private TextView clock, date, label, intent, since, doneCount;
    private EditText editor;
    private TextView editDone;
    private LinearLayout checkIn;
    private FrameLayout drawer;
    private EditText search;
    private LinearLayout appList;
    private FrameLayout drawerBody;
    private LinearLayout dockRow;
    private int pickSlot = -1;                 // choosing an app for a dock slot (Launcher 6)
    private View dayBar;
    private LinearLayout starsRow;
    /** Daily stars: four small things, one tap each. Resets every morning. */
    static final String[][] STARS = {{"💧", "Wasser"}, {"🍽", "Gegessen"}, {"🥊", "Bewegt"}, {"📚", "Gelernt"}};
    private final List<App> apps = new ArrayList<>();
    private SelfUpdater updater;
    private TextView upd;
    private String updText = "";
    private TextView m1Title;
    private LinearLayout m1, bottom, sinceRow;
    private TextView finishBtn;
    private boolean finishArmed;
    private final Runnable disarm = this::disarmFinish;
    private BrainView brain, calmBrain;
    private FrameLayout calm;
    private TextView calmBreath, calmLine;
    private static final String[] CALM = {
        "Gedanken sind Signale, keine Befehle.",
        "Schmerz ist eine Information. Wut auch.",
        "Jemand hat sich zurückgezogen. Das sagt etwas über die Situation, nicht über deinen Wert.",
        "Was du fühlst, darf da sein. Es muss nicht bestimmen.",
        "Du musst heute Nacht nichts über alle Menschen entscheiden.",
        "Atme mit. Dann zurück an die Arbeit.",
    };
    static final String YT_MUSIC = "com.google.android.apps.youtube.music";
    private long appsLoadedAt;
    private boolean peeking;
    private TextView mic;
    private final Runnable micIdle = () -> renderMic(HeyService.enabled(this) ? "listening" : "off");
    private static boolean awayTracked;
    private TextView siestaBtn;
    private final Runnable endPeek = () -> { peeking = false; render(); };
    // the goal arriving from the other device (GoalSync.In writes prefs on the main thread) re-renders live
    private final SharedPreferences.OnSharedPreferenceChangeListener goalIn = (sp, k) -> {
        if (("one_updated".equals(k) || "one_private".equals(k)) && editor != null && editor.getVisibility() != View.VISIBLE) render();
    };

    private static final class App { String label, pkg, cls; Drawable icon; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        applyLook();
        if (!awayTracked) { awayTracked = true; Purpose.track(getApplication()); }   // check in when you leave ARC One
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            v.setPadding(ins.getSystemWindowInsetLeft() + damageLeft(), ins.getSystemWindowInsetTop(),
                ins.getSystemWindowInsetRight(), ins.getSystemWindowInsetBottom());
            return ins.consumeSystemWindowInsets();
        });

        LinearLayout col = new LinearLayout(this);
        homeCol = col;
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(26), dp(22), dp(26), dp(18));
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));

        // top: time + date, a quiet ⋯ for the rest
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tc = new LinearLayout(this); tc.setOrientation(LinearLayout.VERTICAL);
        clock = text(clockSize, INK, clockFace);
        date = text(13, INK3, Typeface.DEFAULT);
        tc.addView(clock); tc.addView(date);
        dayBar = new View(this) {
            private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas c) {
                java.util.Calendar k = java.util.Calendar.getInstance();
                float f = (k.get(java.util.Calendar.HOUR_OF_DAY) * 60 + k.get(java.util.Calendar.MINUTE)) / 1440f;
                float h = getHeight(), w = getWidth();
                p.setColor(LINE); c.drawRoundRect(0, 0, w, h, h / 2, h / 2, p);
                p.setColor(RUST); c.drawRoundRect(0, 0, Math.max(h, w * f), h, h / 2, h / 2, p);
            }
        };
        LinearLayout.LayoutParams dbl = new LinearLayout.LayoutParams(dp(120), dp(3)); dbl.topMargin = dp(8);
        tc.addView(dayBar, dbl);
        top.addView(tc, new LinearLayout.LayoutParams(0, -2, 1f));
        // voice indicator: a small dot + "ARC" when listening; it lights up rust when it hears its name
        mic = text(11, INK3, Typeface.create("monospace", Typeface.BOLD));
        mic.setLetterSpacing(0.15f);
        mic.setPadding(dp(10), dp(6), dp(4), dp(6));
        mic.setOnClickListener(v -> showMenu());
        top.addView(mic);
        TextView more = text(24, INK3, Typeface.DEFAULT_BOLD); more.setText("⋯");
        more.setPadding(dp(14), dp(4), 0, dp(4));
        more.setOnClickListener(v -> showMenu());
        top.addView(more);
        col.addView(top);

        // the brain: a calm, turning net of lines in the free space; tap it to breathe with it
        brain = new BrainView(this);
        brain.setIntensity(0.6f);
        brain.setContentDescription(L.t("Gehirn – tippen zum Durchatmen"));
        // tap = breathe with it; swipe up over it still opens the apps (the brain used to swallow that)
        final GestureDetector bg = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) { tick(brain); openCalm(); return true; }
            @Override public boolean onFling(MotionEvent a, MotionEvent e, float vx, float vy) {
                if (vy < -900 && Math.abs(vy) > Math.abs(vx)) { openDrawer(); return true; }
                return false;
            }
        });
        brain.setOnTouchListener((v, e) -> bg.onTouchEvent(e));
        brain.setOnClickListener(v -> openCalm());     // TalkBack / switch access
        brain.setMinimumHeight(getResources().getDisplayMetrics().heightPixels * 42 / 100);   // a big brain, not a dot
        videoSlot = new FrameLayout(this);
        col.addView(videoSlot, new LinearLayout.LayoutParams(-1, -2));
        col.addView(brain, new LinearLayout.LayoutParams(-1, 0, 1f));

        // centre: the one sentence
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams midl = new LinearLayout.LayoutParams(-1, -2); midl.topMargin = dp(14); midl.bottomMargin = dp(18);   // air above Music One
        col.addView(mid, midl);

        label = text(11, RUST, Typeface.create("monospace", Typeface.BOLD));
        label.setText(L.t("— MEIN ZIEL GERADE"));
        label.setLetterSpacing(0.2f);
        mid.addView(label);

        intent = text(40, INK, headFace);
        intent.setLetterSpacing(-0.03f);
        intent.setLineSpacing(0, 0.98f);
        intent.setMaxLines(3);                       // size follows the length (see render), height follows the text
        intent.setEllipsize(android.text.TextUtils.TruncateAt.END);
        // private mode (tram, bus, queue): the sentence is blurred. Hold it to switch; tap peeks for 4 s.
        intent.setOnClickListener(v -> {
            if (isPrivate() && !peeking) { tick(v); peeking = true; render(); main.postDelayed(endPeek, 4000); return; }
            openEditor();
        });
        intent.setOnLongClickListener(v -> { confirm(v); setPrivate(!isPrivate()); return true; });
        intent.addOnLayoutChangeListener((v, nl, nt, nr, nb, ol, ot, orr, ob) -> {
            redaction.setBounds(0, 0, Math.max(1, nr - nl), Math.max(1, nb - nt));
            v.invalidate();
        });
        mid.addView(intent, new LinearLayout.LayoutParams(-1, -2));   // no fixed block: the free space goes to the brain

        editor = new EditText(this);
        editor.setTextColor(INK);
        editor.setHintTextColor(INK3);
        editor.setTextSize(34);
        editor.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        editor.setBackground(null);
        editor.setHint(L.t("Was willst du gerade erreichen?"));
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        editor.setImeOptions(EditorInfo.IME_ACTION_DONE);   // one sentence: Enter saves …
        editor.setHorizontallyScrolling(false);               // … but long text still wraps
        editor.setMaxLines(6);
        editor.setOnEditorActionListener((v, id, e) -> { saveEditor(); return true; });
        editor.setVisibility(View.GONE);
        mid.addView(editor, new LinearLayout.LayoutParams(-1, -2));

        editDone = pill(L.t("Fertig"), RUST, 0xFFFFFFFF);
        editDone.setOnClickListener(v -> { tick(v); saveEditor(); });
        editDone.setVisibility(View.GONE);
        LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(-2, -2); el.topMargin = dp(8);
        mid.addView(editDone, el);

        // "seit … · tippen zum Ändern" with the one way to close it out: ✓ Erledigt (tap twice — no accidents)
        sinceRow = new LinearLayout(this);
        sinceRow.setGravity(Gravity.CENTER_VERTICAL);
        sinceRow.setPadding(0, dp(14), 0, 0);
        since = text(13, INK2, Typeface.DEFAULT);
        since.setOnClickListener(v -> { tick(v); openEditor(); });
        sinceRow.addView(since, new LinearLayout.LayoutParams(0, -2, 1f));
        finishBtn = pill(L.t("✓ Erledigt"), CARD, INK);
        finishBtn.setTextSize(13);
        finishBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        finishBtn.setContentDescription(L.t("Ziel als erledigt markieren"));
        finishBtn.setOnClickListener(v -> {
            if (!finishArmed) {                       // first tap arms it, the second within 3 s confirms
                tick(v);
                finishArmed = true;
                finishBtn.setText(L.t("Sicher? Nochmals tippen"));
                tint(finishBtn, RUST, 0xFFFFFFFF);
                main.postDelayed(disarm, 3000);
                return;
            }
            disarmFinish();
            confirm(v);
            markDone();
        });
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-2, -2); fl.leftMargin = dp(10);
        sinceRow.addView(finishBtn, fl);
        mid.addView(sinceRow, new LinearLayout.LayoutParams(-1, -2));

        // "Noch dran?" — shown when you come back after an hour or more
        checkIn = new LinearLayout(this);
        checkIn.setOrientation(LinearLayout.VERTICAL);
        checkIn.setVisibility(View.GONE);
        TextView ask = text(15, INK, Typeface.DEFAULT_BOLD); ask.setText(L.t("Noch dran?"));
        checkIn.addView(ask);
        LinearLayout btns = new LinearLayout(this);
        TextView yes = pill(L.t("Ja, weiter"), INK, BG);
        TextView neu = pill(L.t("Neu schreiben"), CARD, INK);
        TextView done = pill(L.t("Erledigt ✓"), CARD, INK);
        neu.setText(L.t("Neu"));
        yes.setOnClickListener(v -> { tick(v); prefs.edit().putLong("one_checked", now()).apply(); render(); });   // a check-in isn't a change: not mirrored
        neu.setOnClickListener(v -> { tick(v); openEditor(); });
        done.setOnClickListener(v -> { confirm(v); markDone(); });
        TextView[] row3 = {yes, neu, done};
        for (int k = 0; k < 3; k++) {                       // three equal buttons across the full width, even gaps
            TextView t = row3[k];
            t.setSingleLine(true);
            t.setPadding(dp(8), dp(11), dp(8), dp(11));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1f);
            if (k > 0) p.leftMargin = dp(8);
            btns.addView(t, p);
        }
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(10);
        checkIn.addView(btns, bl);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2); cl.topMargin = dp(22); cl.bottomMargin = dp(16);
        mid.addView(checkIn, cl);

        // Music One: your one track, three times
        m1 = new LinearLayout(this);
        m1.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable mb = new GradientDrawable(); mb.setColor(CARD); mb.setCornerRadius(dp(16)); mb.setStroke(dp(1), LINE);
        m1.setBackground(mb);
        m1.setPadding(dp(16), dp(12), dp(12), dp(12));
        TextView note = text(18, RUST, Typeface.DEFAULT_BOLD); note.setText("♪");
        m1.addView(note);
        LinearLayout mt = new LinearLayout(this); mt.setOrientation(LinearLayout.VERTICAL); mt.setPadding(dp(12), 0, 0, 0);
        TextView mLabel = text(10, INK3, Typeface.create("monospace", Typeface.BOLD)); mLabel.setText("MUSIC ONE"); mLabel.setLetterSpacing(0.18f);
        m1Title = text(15, INK, Typeface.DEFAULT_BOLD);
        m1Title.setSingleLine(true);
        m1Title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mt.addView(mLabel); mt.addView(m1Title);
        m1.addView(mt, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView play = pill("▶  3×", INK, BG);
        play.setOnClickListener(v -> { confirm(v); playMusicOne(); });
        m1.addView(play);
        m1.setOnClickListener(v -> { confirm(v); playMusicOne(); });
        m1.setOnLongClickListener(v -> {
            Toast.makeText(this, L.t("Song ändern: in YouTube Music auf «Teilen» → ARC One."), Toast.LENGTH_LONG).show();
            return true;
        });
        LinearLayout.LayoutParams m1l = new LinearLayout.LayoutParams(-1, -2); m1l.bottomMargin = dp(10);
        col.addView(m1, m1l);
        m1.setVisibility(View.GONE);                  // the home shows no music section

        // daily stars: water, food, movement, learning — tap = ⭐ (the small things count)
        starsRow = new LinearLayout(this);
        LinearLayout.LayoutParams srl = new LinearLayout.LayoutParams(-1, -2); srl.bottomMargin = dp(10);
        col.addView(starsRow, col.indexOfChild(m1), srl);

        // dock: four apps, always in the same place (Statistik / Launcher 6). Empty slots show what you
        // usually open at this hour, faint; long-press any slot to choose your own.
        FlowerStrip flowers = new FlowerStrip(this);      // a few hand-drawn flowers that sway, like on the whiteboard
        LinearLayout.LayoutParams fsl = new LinearLayout.LayoutParams(-1, dp(40));
        col.addView(flowers, fsl);

        dockRow = new LinearLayout(this);
        LinearLayout.LayoutParams dkl = new LinearLayout.LayoutParams(-1, -2); dkl.bottomMargin = dp(6);
        col.addView(dockRow, dkl);

        // bottom: achieved count + the one way to everything else
        bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        doneCount = text(12, INK3, Typeface.create("monospace", Typeface.NORMAL));
        bottom.addView(doneCount, new LinearLayout.LayoutParams(0, -2, 1f));
        upd = text(12, RUST, Typeface.DEFAULT_BOLD);
        upd.setText(L.t("Update ↻"));
        upd.setPadding(dp(10), dp(10), dp(4), dp(10));
        upd.setVisibility(View.GONE);
        upd.setOnClickListener(v -> updater.fix(() -> Toast.makeText(this, L.t("Update gerade nicht erreichbar."), Toast.LENGTH_SHORT).show()));
        bottom.addView(upd);
        siestaBtn = text(13, INK2, Typeface.DEFAULT_BOLD);          // Siesta 90: one sleep cycle, then a gentle wake
        siestaBtn.setPadding(dp(14), dp(10), dp(4), dp(10));
        siestaBtn.setOnClickListener(v -> { tick(v); toggleSiesta(); });
        bottom.addView(siestaBtn);
        TextView appsBtn = text(13, INK2, Typeface.DEFAULT_BOLD);
        appsBtn.setText(L.t("⌃  Apps"));
        appsBtn.setPadding(dp(14), dp(10), 0, dp(10));
        appsBtn.setOnClickListener(v -> openDrawer());
        bottom.addView(appsBtn);
        col.addView(bottom);

        buildDrawer();

        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onFling(MotionEvent a, MotionEvent e, float vx, float vy) {
                if (vy < -900 && Math.abs(vy) > Math.abs(vx)) { openDrawer(); return true; }
                if (vy > 900 && Math.abs(vy) > Math.abs(vx)) { expandNotifications(); return true; }
                return false;
            }
        });
        col.setOnTouchListener((v, e) -> gd.onTouchEvent(e));

        setContentView(root, new ViewGroup.LayoutParams(-1, -1));
        applyPhoto();
        barIcons();
        updater = new SelfUpdater(this, "one-v", (txt, need) -> {
            updText = txt;
            if (upd != null) upd.setVisibility(need ? View.VISIBLE : View.GONE);
        });
        if (getIntent() != null && getIntent().getBooleanExtra("play_m1", false)) main.postDelayed(this::playMusicOne, 600);
        if (getIntent() != null && getIntent().hasExtra("hey")) { final String h = getIntent().getStringExtra("hey"); main.postDelayed(() -> heyCommand(h), 600); }
        new Thread(this::loadApps, "arc-one-apps").start();
    }

    @Override protected void onStart() { super.onStart(); prefs.registerOnSharedPreferenceChangeListener(goalIn); }
    @Override protected void onStop() { prefs.unregisterOnSharedPreferenceChangeListener(goalIn); super.onStop(); }

    @Override protected void onResume() {
        super.onResume();
        showVideo();
        render();
        tick.run();
        if (now() - appsLoadedAt > 5 * 60_000L) new Thread(this::loadApps, "arc-one-apps").start();
        if (updater != null) updater.check(false);
        if (brain != null) brain.start();
        checkPurpose();
        HeyService.ui = st -> main.post(() -> renderMic(st));
        renderMic(HeyService.enabled(this) ? "listening" : "off");
        startSpeed();
        // keep "Hey Claude" alive: Android only lets the microphone service start while ARC One is on screen
        if (HeyService.enabled(this) && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            try { startForegroundService(new Intent(this, HeyService.class)); } catch (RuntimeException ignored) { }
        }
    }

    @Override protected void onPause() {
        super.onPause();
        HeyService.ui = null;
        stopSpeed();
        main.removeCallbacks(tick);
        if (brain != null) brain.stop();
        closeCalm();
    }

    /** Pressing Home while already here: close whatever is open, back to the sentence. */
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (SelfUpdater.ACTION.equals(i.getAction())) { updater.onStatus(i); return; }
        if (i.getBooleanExtra("play_m1", false)) { i.removeExtra("play_m1"); main.postDelayed(this::playMusicOne, 400); return; }
        if (i.hasExtra("hey")) { String h = i.getStringExtra("hey"); i.removeExtra("hey"); heyCommand(h); return; }
        closeDrawer();
        if (editor.getVisibility() == View.VISIBLE) saveEditor();
    }

    @Override public void onBackPressed() {
        if (calm != null) { closeCalm(); return; }
        if (drawer.getVisibility() == View.VISIBLE && openFolder != null) { openFolder = null; fillApps(); }
        else if (drawer.getVisibility() == View.VISIBLE) closeDrawer();
        else if (editor.getVisibility() == View.VISIBLE) saveEditor();
        // a home screen has nowhere to go back to
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            Date d = new Date();
            clock.setText(new SimpleDateFormat("HH:mm", Locale.GERMAN).format(d));
            date.setText(new SimpleDateFormat("EEEE, d. MMMM", Locale.GERMAN).format(d));
            renderSince();
            renderSiesta();
            main.postDelayed(this, 30_000);
        }
    };

    /* ---------------- calm: the brain full-screen, breathe with it ---------------- */

    private void openCalm() {
        if (calm != null) return;
        closeDrawer();
        calm = new FrameLayout(this);
        calm.setBackgroundColor(BG);
        calm.setClickable(true);
        calm.setOnClickListener(v -> closeCalm());
        calmBrain = new BrainView(this);
        calmBrain.setIntensity(1f);
        calmBrain.setLegend(true);
        calmBrain.setZoomable(this::closeCalm);          // hold = zoom 300 %, tap = back
        calm.addView(calmBrain, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        c.setPadding(dp(28), 0, dp(28), dp(48));
        calmBreath = text(30, INK, Typeface.create("sans-serif-light", Typeface.NORMAL));
        calmBreath.setGravity(Gravity.CENTER);
        c.addView(calmBreath);
        calmLine = text(17, INK2, Typeface.create("serif", Typeface.ITALIC));
        calmLine.setGravity(Gravity.CENTER);
        calmLine.setPadding(0, dp(14), 0, dp(22));
        c.addView(calmLine);
        TextView back = text(12, INK3, Typeface.create("monospace", Typeface.NORMAL));
        back.setText(L.t("TIPPEN ZUM ZURÜCKKEHREN · HALTEN ZUM ZOOMEN"));
        back.setLetterSpacing(0.16f);
        c.addView(back);
        calm.addView(c, new FrameLayout.LayoutParams(-1, -1));
        root.addView(calm, new FrameLayout.LayoutParams(-1, -1));
        calm.setAlpha(0f);
        calm.animate().alpha(1f).setDuration(500).start();
        calmBrain.start();
        calmTick.run();
    }

    private void closeCalm() {
        if (calm == null) return;
        main.removeCallbacks(calmTick);
        if (calmBrain != null) calmBrain.stop();
        final FrameLayout c = calm;
        calm = null;
        c.animate().alpha(0f).setDuration(300).withEndAction(() -> root.removeView(c)).start();
    }

    /** "ein" for 4 s, "aus" for 6 s (6 breaths a minute), and a new quiet line every two breaths. */
    private final Runnable calmTick = new Runnable() {
        private int lastLine = -1;
        @Override public void run() {
            if (calm == null) return;
            long t = android.os.SystemClock.uptimeMillis();
            calmBreath.setText((t % 10_000) < 4000 ? L.t("ein") : L.t("aus"));
            int idx = (int) ((t / 20_000) % CALM.length);
            if (idx != lastLine) { lastLine = idx; calmLine.setText(L.t(CALM[idx])); }
            main.postDelayed(this, 200);
        }
    };

    /* ---------------- the sentence ---------------- */

    private void render() {
        String t = prefs.getString("one_text", "");
        boolean has = !t.isEmpty();
        boolean hide = has && isPrivate() && !peeking;
        String shown = has ? t : L.t("Was willst du gerade erreichen?");
        intent.setText(shown);
        intent.setTextSize(TypedValue.COMPLEX_UNIT_SP, shown.length() <= 34 ? 34 : shown.length() <= 70 ? 28 : 22);
        intent.setTextColor(has ? INK : INK3);
        redact(hide);
        label.setText(!has ? L.t("— TIPPEN ZUM SCHREIBEN")
            : hide && moving && !prefs.getBoolean("one_private", false) ? L.t("— UNTERWEGS · VERDECKT · TIPPEN ZEIGT")
            : hide ? L.t("— PRIVAT · TIPPEN ZEIGT")
            : isPrivate() ? L.t("— PRIVAT · GLEICH VERDECKT")
            : L.t("— MEIN ZIEL GERADE"));
        boolean stale = has && now() - prefs.getLong("one_checked", now()) >= STALE;
        checkIn.setVisibility(stale && editor.getVisibility() != View.VISIBLE ? View.VISIBLE : View.GONE);
        int n = doneList().length();
        doneCount.setText(n == 0 ? "" : n + L.t(" erreicht"));
        renderSince();
        finishBtn.setVisibility(has && checkIn.getVisibility() != View.VISIBLE ? View.VISIBLE : View.GONE);   // check-in has its own
        renderMusicOne();
        renderDock();
        renderStars();
        if (dayBar != null) dayBar.invalidate();
    }

    private String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new java.util.Date()); }

    private void renderStars() {
        if (starsRow == null) return;
        starsRow.removeAllViews();
        if (!prefs.getBoolean("stars_on", true)) { starsRow.setVisibility(View.GONE); return; }
        starsRow.setVisibility(View.VISIBLE);
        if (!today().equals(prefs.getString("stars_day", ""))) prefs.edit().putString("stars_day", today()).putInt("stars_mask", 0).apply();
        final int mask = prefs.getInt("stars_mask", 0);
        for (int i = 0; i < STARS.length; i++) {
            final int bit = 1 << i;
            boolean on = (mask & bit) != 0;
            TextView c = on ? playerPill("⭐ " + L.t(STARS[i][1])) : pill(STARS[i][0] + " " + L.t(STARS[i][1]), CARD, INK2);
            c.setTextSize(12);
            c.setSingleLine(true);
            c.setPadding(dp(4), dp(9), dp(4), dp(9));
            c.setOnClickListener(v -> {
                int m = prefs.getInt("stars_mask", 0) ^ bit;
                boolean nowOn = (m & bit) != 0;
                prefs.edit().putInt("stars_mask", m).putInt("stars_total", prefs.getInt("stars_total", 0) + (nowOn ? 1 : -1)).apply();
                confirm(v);
                v.animate().scaleX(1.15f).scaleY(1.15f).setDuration(90).withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()).start();
                if (m == (1 << STARS.length) - 1) Toast.makeText(this, L.t("Alle Sterne heute! 🎉"), Toast.LENGTH_SHORT).show();
                main.postDelayed(this::renderStars, 220);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) lp.leftMargin = dp(6);
            starsRow.addView(c, lp);
        }
    }

    private void renderMusicOne() {
        if (m1Title == null) return;
        String t = prefs.getString("m1_title", "Eyes (Slowed)"), a = prefs.getString("m1_artist", "HAIX");
        m1Title.setText(a.isEmpty() ? t : t + "  ·  " + a);
    }

    /** Opens your track in YouTube Music (the exact link if you shared one, else by search), and asks the
     *  ARC-DNA hub — it holds the media access — to play it 3× and pause after. */
    private void playMusicOne() {
        String link = prefs.getString("m1_link", "");
        String q = (prefs.getString("m1_title", "Eyes (Slowed)") + " " + prefs.getString("m1_artist", "HAIX")).trim();
        Intent i = !link.isEmpty()
            ? new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link))
            : new Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                .putExtra(android.app.SearchManager.QUERY, q)
                .putExtra(android.provider.MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        boolean started = false;
        try { startActivity(new Intent(i).setPackage(YT_MUSIC)); started = true; } catch (Exception ignored) { }
        if (!started) try { startActivity(i); started = true; } catch (Exception ignored) { }
        if (!started) { Toast.makeText(this, L.t("YouTube Music ist nicht installiert."), Toast.LENGTH_SHORT).show(); return; }
        boolean counted = false;
        try {
            sendBroadcast(new Intent().setClassName("ch.architectdna.home", "ch.architectdna.home.RepeatWatch$Receiver")
                .putExtra("times", 3).putExtra("each", true));                // every song 3×, then the next, and so on
            counted = isInstalled("ch.architectdna.home");
        } catch (Exception ignored) { }
        Toast.makeText(this, counted ? L.t("Music One · jeder Song 3×, dann der nächste.") : L.t("Music One läuft (3× braucht die ARC-DNA-App)."), Toast.LENGTH_SHORT).show();
    }

    private boolean isInstalled(String pkg) {
        try { getPackageManager().getPackageInfo(pkg, 0); return true; } catch (Exception e) { return false; }
    }

    private void renderSince() {
        String t = prefs.getString("one_text", "");
        if (t.isEmpty()) { since.setText(""); return; }
        boolean hidden = isPrivate() && !peeking;
        since.setText(L.t("seit ") + ago(now() - prefs.getLong("one_since", now())) + (hidden ? L.t(" · verdeckt") : L.t(" · tippen zum Ändern")));
    }

    private void openEditor() {
        closeDrawer();
        editor.setText(prefs.getString("one_text", ""));
        editor.setSelection(editor.getText().length());
        intent.setVisibility(View.GONE);
        sinceRow.setVisibility(View.GONE);
        disarmFinish();
        checkIn.setVisibility(View.GONE);
        editor.setVisibility(View.VISIBLE);
        editDone.setVisibility(View.VISIBLE);
        m1.setVisibility(View.GONE);                  // editing is focus: just the sentence and "Fertig"
        bottom.setVisibility(View.GONE);
        editor.requestFocus();      // no auto keyboard: tap the field to type (less startle)
    }

    private void saveEditor() {
        String t = editor.getText().toString().trim().replace('\n', ' ');
        String old = prefs.getString("one_text", "");
        SharedPreferences.Editor e = prefs.edit();
        boolean changed = !t.equals(old);
        if (changed) { GoalSync.remember(prefs, old, prefs.getLong("one_since", 0)); e.putString("one_text", t).putLong("one_since", now()); }
        e.putLong("one_checked", now()).apply();
        if (changed) GoalSync.push(this);             // mirror to the paired phone/tablet — only real changes
        hideKeyboard(editor);
        editor.setVisibility(View.GONE);
        editDone.setVisibility(View.GONE);
        intent.setVisibility(View.VISIBLE);
        sinceRow.setVisibility(View.VISIBLE);
        m1.setVisibility(View.GONE);                  // Music One card removed from the home
        bottom.setVisibility(View.VISIBLE);
        render();
    }

    private static void tick(View v) { v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); }
    private static void confirm(View v) {
        v.performHapticFeedback(android.os.Build.VERSION.SDK_INT >= 30
            ? android.view.HapticFeedbackConstants.CONFIRM : android.view.HapticFeedbackConstants.LONG_PRESS);
    }

    private void disarmFinish() {
        main.removeCallbacks(disarm);
        if (!finishArmed) return;
        finishArmed = false;
        finishBtn.setText(L.t("✓ Erledigt"));
        tint(finishBtn, CARD, INK);
    }

    private void tint(TextView t, int fill, int ink) {
        GradientDrawable g = new GradientDrawable(); g.setColor(fill); g.setCornerRadius(dp(40));
        if (fill == CARD) g.setStroke(dp(1), LINE);
        t.setBackground(g); t.setTextColor(ink);
    }

    /** Private mode: each line of the sentence becomes a dark rounded bar of the same length — like a
     *  blacked-out document, calm instead of a grey blur. The text stays laid out, just not drawn. */
    private final android.graphics.drawable.Drawable redaction = new android.graphics.drawable.Drawable() {
        private final android.graphics.Paint fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF rf = new android.graphics.RectF();
        @Override public void draw(android.graphics.Canvas c) {
            android.text.Layout l = intent.getLayout();
            if (l == null) return;
            float ox = intent.getTotalPaddingLeft(), oy = intent.getTotalPaddingTop();
            for (int i = 0; i < l.getLineCount(); i++) {
                float left = l.getLineLeft(i), right = l.getLineRight(i);
                if (right - left < 1) continue;
                float top = l.getLineTop(i), bottom = l.getLineBottom(i), h = bottom - top;
                rf.set(ox + left, oy + top + h * 0.2f, ox + right, oy + bottom - h * 0.16f);
                fill.setColor(CARD);
                c.drawRoundRect(rf, rf.height() * 0.22f, rf.height() * 0.22f, fill);
                fill.setColor(LINE);                                   // a faint top edge, like paper over ink
                c.drawRect(rf.left + rf.height() * 0.22f, rf.top, rf.right - rf.height() * 0.22f, rf.top + dp(1), fill);
            }
        }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    };
    private boolean redacted;

    private void redact(boolean on) {
        if (on) intent.setTextColor(0x00000000);
        if (on == redacted) { if (on) redaction.invalidateSelf(); return; }
        redacted = on;
        if (on) {
            redaction.setBounds(0, 0, Math.max(1, intent.getWidth()), Math.max(1, intent.getHeight()));
            intent.getOverlay().add(redaction);
        } else intent.getOverlay().remove(redaction);
        intent.invalidate();
    }

    private boolean isPrivate() { return prefs.getBoolean("one_private", false) || moving; }

    /* ---------------- auto-private: on the move (tram, bus, train) the goal hides by itself ---------------- */

    private boolean moving, suppressMove;      // suppressMove: you showed it yourself during this ride
    private int fastCount;
    private long slowSince;
    private android.location.LocationManager lm;

    private boolean autoPrivate() { return prefs.getBoolean("auto_private", false); }

    private boolean hasLocation() {
        return checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    /** GPS speed, only while the home screen is on — a few readings a minute, nothing in the background. */
    private final android.location.LocationListener speedL = new android.location.LocationListener() {
        @Override public void onLocationChanged(android.location.Location l) {
            if (!l.hasSpeed()) return;
            float s = l.getSpeed();                                     // m/s
            long now = android.os.SystemClock.elapsedRealtime();
            if (s > 4.2f) {                                             // > 15 km/h: faster than walking or jogging
                slowSince = 0;
                if (++fastCount >= 2 && !moving && !suppressMove) { moving = true; peeking = false; render(); }
            } else {
                fastCount = 0;
                if (s < 1.5f) {
                    if (slowSince == 0) slowSince = now;
                    else if (now - slowSince > 45_000) { suppressMove = false; if (moving) { moving = false; render(); } }   // stopped for a while: show again
                } else slowSince = 0;
            }
        }
        @Override public void onStatusChanged(String p, int st, Bundle b) { }
        @Override public void onProviderEnabled(String p) { }
        @Override public void onProviderDisabled(String p) { }
    };

    private void startSpeed() {
        if (!autoPrivate() || !hasLocation()) return;
        if (lm == null) lm = getSystemService(android.location.LocationManager.class);
        if (lm == null) return;
        try { lm.requestLocationUpdates(android.location.LocationManager.GPS_PROVIDER, 5000, 0, speedL, Looper.getMainLooper()); }
        catch (RuntimeException ignored) { }
    }

    private void stopSpeed() {
        if (lm != null) try { lm.removeUpdates(speedL); } catch (RuntimeException ignored) { }
        fastCount = 0;
    }

    private void setAutoPrivate(boolean on) {
        if (on && !hasLocation()) { requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION}, 48); return; }
        prefs.edit().putBoolean("auto_private", on).apply();
        if (on) startSpeed(); else { stopSpeed(); moving = false; render(); }
        Toast.makeText(this, on ? L.t("Unterwegs (Tram, Bus, Zug) wird dein Ziel automatisch verdeckt.") : L.t("Automatisch privat: aus."), Toast.LENGTH_SHORT).show();
    }

    private void setPrivate(boolean on) {
        prefs.edit().putBoolean("one_private", on).apply();
        if (!on && moving) { moving = false; suppressMove = true; }   // switched off by hand mid-ride: stay off until you stop
        peeking = false;
        main.removeCallbacks(endPeek);
        Toast.makeText(this, on ? L.t("Privat: dein Ziel ist verdeckt. Tippen zeigt es kurz.") : L.t("Privat-Modus aus."), Toast.LENGTH_SHORT).show();
        render();
    }

    /* ---------------- Hey Claude: offline voice quick commands ---------------- */

    /** The voice dot: hidden when off · "● ARC" dim while listening · bright rust "● ARC HÖRT" when armed · the command it ran. */
    private void renderMic(String st) {
        if (mic == null) return;
        main.removeCallbacks(micIdle);
        if (!HeyService.enabled(this) || "off".equals(st)) { mic.setVisibility(View.GONE); mic.animate().cancel(); return; }
        mic.setVisibility(View.VISIBLE);
        if ("armed".equals(st)) {
            mic.setText("● ARC HÖRT …"); mic.setTextColor(RUST);
            mic.animate().cancel(); mic.setAlpha(1f);
            main.postDelayed(micIdle, 6000);
        } else if (st.startsWith("heard:")) {
            mic.setText("● " + st.substring(6).toUpperCase(Locale.GERMAN) + " ✓"); mic.setTextColor(0xFF7FD08A);
            mic.setAlpha(1f);
            main.postDelayed(micIdle, 2500);
        } else {
            mic.setText("● ARC"); mic.setTextColor(INK3);
            mic.setAlpha(0.55f);
            mic.animate().alpha(1f).setDuration(1600).withEndAction(() -> { if (mic != null) mic.animate().alpha(0.55f).setDuration(1600).start(); }).start();
        }
    }

    private void toggleHey() {
        if (HeyService.enabled(this)) { HeyService.stop(this); renderMic("off"); Toast.makeText(this, L.t("Sprachbefehle aus."), Toast.LENGTH_SHORT).show(); return; }
        java.util.List<String> need = new java.util.ArrayList<>();
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            need.add(android.Manifest.permission.RECORD_AUDIO);
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            need.add(android.Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty()) { requestPermissions(need.toArray(new String[0]), 47); return; }
        startHey();
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 48) {
            if (hasLocation()) setAutoPrivate(true);
            else Toast.makeText(this, L.t("Ohne Standort kann ARC One nicht merken, dass du fährst."), Toast.LENGTH_LONG).show();
            return;
        }
        if (code != 47) return;
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) startHey();
        else Toast.makeText(this, L.t("Ohne Mikrofon kann «Hey Claude» nicht zuhören."), Toast.LENGTH_LONG).show();
    }

    private void startHey() {
        HeyService.start(this);
        renderMic("listening");
        Toast.makeText(this, L.t("«Hey Claude» an. Beim ersten Mal lädt es das Sprachmodell (~40 MB). Sag z. B.: «Architect pause», «Architect next» – «Claude» öffnet die Claude-App."), Toast.LENGTH_LONG).show();
        // music / calm / guide open ARC One from the background: Android only allows that with this permission
        if (!Settings.canDrawOverlays(this) && !prefs.getBoolean("hey_overlay_asked", false)) {
            prefs.edit().putBoolean("hey_overlay_asked", true).apply();
            main.postDelayed(() -> {
                Toast.makeText(this, L.t("Damit «music», «calm» und «guide» auch aus anderen Apps gehen: «Über anderen Apps einblenden» erlauben."), Toast.LENGTH_LONG).show();
                try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) { }
            }, 2500);
        }
    }

    private void heyCommand(String h) {
        closeDrawer();
        if ("music".equals(h)) main.postDelayed(this::playMusicOne, 300);
        else if ("calm".equals(h)) openCalm();
        else if ("guide".equals(h)) startActivity(new Intent(this, GuideActivity.class));
        else if ("boxing".equals(h)) startActivity(new Intent(this, RoundTimerActivity.class));
        else if ("norm".equals(h)) startActivity(new Intent(this, NormActivity.class));
        else if ("newgoal".equals(h)) openEditor();
        else if ("done".equals(h) && !prefs.getString("one_text", "").isEmpty()) {
            new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(L.t("Ziel erledigt?"))
                .setMessage(isPrivate() ? "• • • • •" : prefs.getString("one_text", ""))
                .setPositiveButton(L.t("Ja ✓"), (d, w) -> markDone())
                .setNegativeButton(L.t("Nein"), null)
                .show();
        }
    }

    private void renderSiesta() {
        if (siestaBtn == null) return;
        long end = Siesta.endsAt(this);
        if (end > System.currentTimeMillis()) {
            siestaBtn.setText(L.t("Siesta bis ") + new SimpleDateFormat("HH:mm", Locale.GERMAN).format(new Date(end)));
            siestaBtn.setTextColor(RUST);
        } else {
            siestaBtn.setText(L.t("Siesta 90"));
            siestaBtn.setTextColor(INK2);
        }
    }

    /** Tap: start (asking once for Do-Not-Disturb access, so the phone can go quiet), tap again: cancel. */
    private void toggleSiesta() {
        if (Siesta.endsAt(this) > System.currentTimeMillis()) {
            Siesta.stop(this);
            Toast.makeText(this, L.t("Siesta abgebrochen."), Toast.LENGTH_SHORT).show();
            renderSiesta();
            return;
        }
        if (!Siesta.canSilence(this) && !prefs.getBoolean("siesta_asked", false)) {
            prefs.edit().putBoolean("siesta_asked", true).apply();
            Toast.makeText(this, L.t("Einmal erlauben: ARC One darf «Nicht stören» setzen. Dann nochmals Siesta tippen."), Toast.LENGTH_LONG).show();
            try { startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)); return; } catch (Exception ignored) { }
        }
        if (!Siesta.start(this)) {
            Toast.makeText(this, L.t("Wecker ging nicht – bitte «Wecker & Erinnerungen» für ARC One erlauben."), Toast.LENGTH_LONG).show();
            try { startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) { }
            return;
        }
        long end = Siesta.endsAt(this);
        Toast.makeText(this, L.t("Siesta 90 · Wecken um ") + new SimpleDateFormat("HH:mm", Locale.GERMAN).format(new Date(end))
            + (Siesta.canSilence(this) ? L.t(" · Handy ist still.") : ""), Toast.LENGTH_LONG).show();
        renderSiesta();
    }

    private void markDone() {
        String t = prefs.getString("one_text", "");
        if (t.isEmpty()) return;
        JSONArray a = doneList();
        try { a.put(new JSONObject().put("t", t).put("at", now())); } catch (Exception ignored) { }
        JSONArray keep = new JSONArray();
        for (int i = Math.max(0, a.length() - 100); i < a.length(); i++) keep.put(a.opt(i));
        prefs.edit().putString("one_done", keep.toString()).putString("one_text", "").apply();
        GoalSync.push(this);
        Toast.makeText(this, L.t("Erreicht ✓ — was als Nächstes?"), Toast.LENGTH_SHORT).show();
        render();
        openEditor();
    }

    private JSONArray doneList() {
        try { return new JSONArray(prefs.getString("one_done", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    /* ---------------- ⋯ : what you achieved, and how to make this the home ---------------- */

    private void showMenu() {
        closeDrawer();
        final FrameLayout sheet = new FrameLayout(this);
        sheet.setBackgroundColor((0xF5 << 24) | (BG & 0xFFFFFF));
        sheet.setClickable(true);
        ScrollView sv = new ScrollView(this);
        final LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(20), dp(26), dp(20), dp(40));
        sv.addView(c);
        sheet.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        final Runnable closeSheet = () -> root.removeView(sheet);

        // header: title + ✕
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(28, INK, Typeface.create("sans-serif-black", Typeface.NORMAL)); title.setText("ARC One");
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView x = text(26, INK2, Typeface.DEFAULT); x.setText("✕"); x.setPadding(dp(14), dp(4), dp(4), dp(4));
        x.setOnClickListener(v -> closeSheet.run());
        head.addView(x);
        c.addView(head);

        // 1) tools: big, distinct tiles
        c.addView(section(L.t("Werkzeuge")));
        String[][] tools = {
            {"📖", L.t("Guidebook"), "guide"}, {"🥊", L.t("Rundentimer"), "ring"},
            {"⚖️", L.t("Aufwand & Wirkung"), "effort"}, {"✅", L.t("Wie die meisten"), "norm"},
            {"🗓", L.t("Wozu-Journal"), "journal"}, {"🧠", L.t("Atmen"), "calm"},
            {"🛡", L.t("Stark · Hilfe"), "stark"}, {"🎓", L.t("Schule"), "schule"},
            {"🪞", L.t("Wer ich bin"), "ich"}, {"⭐", L.t("Tages-Sterne"), "stars"},
        };
        LinearLayout grid = null;
        for (int i = 0; i < tools.length; i++) {
            if (i % 2 == 0) { grid = new LinearLayout(this); c.addView(grid); }
            final String id = tools[i][2];
            View t = tile(tools[i][0], tools[i][1], v -> {
                closeSheet.run();
                if (id.equals("calm")) { openCalm(); return; }
                if (id.equals("journal")) { startActivity(new Intent(this, JournalActivity.class)); return; }
                if (id.equals("ich")) { startActivity(new Intent(this, IchActivity.class)); return; }
                if (id.equals("stars")) { prefs.edit().putBoolean("stars_on", !prefs.getBoolean("stars_on", true)).apply(); render(); return; }
                if (id.equals("stark") || id.equals("schule")) {     // web tools of the ARC family
                    try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://architect-dna.ch/" + id))); }
                    catch (RuntimeException ignored) { }
                    return;
                }
                Class<?> k = id.equals("guide") ? GuideActivity.class : id.equals("ring") ? RoundTimerActivity.class
                    : id.equals("effort") ? EffortActivity.class : NormActivity.class;
                startActivity(new Intent(this, k));
            });
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, dp(92), 1f);
            tl.setMargins(i % 2 == 0 ? 0 : dp(5), dp(5), i % 2 == 0 ? dp(5) : 0, dp(5));
            grid.addView(t, tl);
        }

        // 2) switches: one row each, with what it does and a real on/off
        c.addView(section(L.t("Helfer")));
        c.addView(toggleRow("⭐", L.t("Tages-Sterne"), L.t("Wasser, Essen, Bewegung, Lernen: ein Tipp pro Tag"),
            prefs.getBoolean("stars_on", true), on -> { prefs.edit().putBoolean("stars_on", on).apply(); renderStars(); }));
        c.addView(toggleRow("🔒", L.t("Privat-Modus"), L.t("Ziel verdeckt – für Tram & Bus"), isPrivate(), on -> setPrivate(on)));
        c.addView(toggleRow("🚋", L.t("Automatisch privat"), L.t("Verdeckt dein Ziel, sobald du fährst (GPS, nur wenn sichtbar)"),
            autoPrivate(), on -> setAutoPrivate(on)));
        c.addView(toggleRow("❓", L.t("«Wozu?»"), L.t("Fragt vor Chrome, Einstellungen & Co."),
            Purpose.prefs(this).getBoolean("purpose_on", true), on -> Purpose.prefs(this).edit().putBoolean("purpose_on", on).apply()));
        c.addView(toggleRow("⏱", L.t("Check-in"), L.t("Fragt nach 10 Min. in anderen Apps"),
            Purpose.awayOn(this), on -> Purpose.prefs(this).edit().putBoolean("away_on", on).apply()));
        c.addView(toggleRow("🎙", L.t("Sprachbefehle «Architect»"), L.t("«Architect pause» · «Claude» öffnet die App · offline"), HeyService.enabled(this), on -> {
            if (on != HeyService.enabled(this)) toggleHey();
        }));
        c.addView(toggleRow("⚡", L.t("Ohne «Architect» (Test)"), L.t("«pause», «chrome», «camera» … allein – nur ohne Musik, nur bei klarem Wort"),
            HeyService.noWake(this), on -> prefs.edit().putBoolean("hey_nowake", on).apply()));

        // 3) history, folded: counts only until you open it
        JSONArray done = doneList();
        JSONArray hist;
        try { hist = new JSONArray(prefs.getString("one_history", "[]")); } catch (Exception e) { hist = new JSONArray(); }
        c.addView(section(L.t("Verlauf")));
        final LinearLayout doneBox = new LinearLayout(this); doneBox.setOrientation(LinearLayout.VERTICAL); doneBox.setVisibility(View.GONE);
        c.addView(linkRow("🏁", L.t("Erreicht"), done.length() == 0 ? L.t("Noch nichts abgehakt") : done.length() + L.t(" Ziele erreicht"),
            v -> doneBox.setVisibility(doneBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE)));
        for (int i = done.length() - 1; i >= 0 && i >= done.length() - 30; i--) {
            JSONObject o = done.optJSONObject(i);
            if (o == null) continue;
            doneBox.addView(histLine("✓  " + (isPrivate() ? "• • • • •" : o.optString("t")),
                new SimpleDateFormat("EEE d. MMM, HH:mm", Locale.GERMAN).format(new Date(o.optLong("at"))), null));
        }
        c.addView(doneBox);
        if (hist.length() > 0) {
            final LinearLayout histBox = new LinearLayout(this); histBox.setOrientation(LinearLayout.VERTICAL); histBox.setVisibility(View.GONE);
            c.addView(linkRow("↺", L.t("Frühere Ziele"), hist.length() + L.t(" · tippen = wieder setzen"),
                v -> histBox.setVisibility(histBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE)));
            for (int i = hist.length() - 1; i >= 0 && i >= hist.length() - 15; i--) {
                JSONObject o = hist.optJSONObject(i);
                if (o == null) continue;
                final String txt = o.optString("t");
                histBox.addView(histLine("↺  " + (isPrivate() ? "• • • • •" : txt),
                    L.t("ersetzt ") + new SimpleDateFormat("EEE d. MMM, HH:mm", Locale.GERMAN).format(new Date(o.optLong("at"))), v -> {
                        closeSheet.run();
                        GoalSync.remember(prefs, prefs.getString("one_text", ""), prefs.getLong("one_since", 0));
                        prefs.edit().putString("one_text", txt).putLong("one_since", now()).putLong("one_checked", now()).apply();
                        GoalSync.push(this);
                        render();
                    }));
            }
            c.addView(histBox);
        }

        // 4) the app itself
        c.addView(section(L.t("App")));
        c.addView(linkRow("🎨", L.t("Look"), L.t("Farben, Schrift, grosse Uhr, eigenes Foto"), v -> { closeSheet.run(); showLooks(); }));
        int dl = prefs.getInt("dmg_left", 0);
        c.addView(linkRow("▮", L.t("Bildschirm-Schaden"), dl == 0 ? L.t("AUS · tippen: linken Streifen freihalten")
            : L.t("Linke ") + dl + L.t(" % bleiben frei · tippen für mehr / aus"), v -> {
            int[] steps = {0, 25, 32, 40, 50};
            int cur = prefs.getInt("dmg_left", 0), nx = 0;
            for (int i = 0; i < steps.length; i++) if (steps[i] == cur) nx = steps[(i + 1) % steps.length];
            prefs.edit().putInt("dmg_left", nx).apply();
            closeSheet.run(); recreate();
        }));
        c.addView(linkRow("▶", L.t("Video auf dem Home"), L.t("In YouTube: Teilen → «Auf ARC One». Live geht auch."), v -> {
            closeSheet.run();
            try { startActivity(getPackageManager().getLaunchIntentForPackage("com.google.android.youtube")); } catch (Exception e) { }
        }));
        c.addView(linkRow("⟳", L.t("Nach Updates suchen"), "ARC One 0." + (updater == null ? "" : updater.current())
            + (updText.isEmpty() ? "" : " · " + updText), v -> {
            closeSheet.run();
            if (updater != null) {
                updater.check(true);
                Toast.makeText(this, L.t("Suche Updates …"), Toast.LENGTH_SHORT).show();
                if (android.os.Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls())
                    updater.fix(() -> { });
            }
        }));
        c.addView(linkRow("⬇", L.t("Update im Browser laden"),
            DiagNote.last.isEmpty() ? L.t("Falls das Update hängt") : L.t("Letzter Fehler: ") + DiagNote.last, v -> {
            closeSheet.run();
            try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/architect-dna-ch/arc-releases/releases?q=one-v&expanded=true"))); } catch (Exception ignored) { }
        }));
        c.addView(linkRow("⌂", L.t("Als Startbildschirm festlegen"), L.t("Android-Einstellung"), v -> {
            try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); } catch (Exception e) { try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) { } }
        }));
        c.addView(linkRow("◆", L.t("Alle ARC-Werkzeuge"), L.t("Öffnet die ARC-DNA-App"), v -> {
            try { startActivity(new Intent().setClassName("ch.architectdna.home", "ch.architectdna.home.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (Exception e) { Toast.makeText(this, L.t("ARC-DNA ist nicht installiert."), Toast.LENGTH_SHORT).show(); }
        }));

        root.addView(sheet, new FrameLayout.LayoutParams(-1, -1));
    }

    /* menu building blocks: a section label, a tool tile, a switch row, a link row, a history line */

    private TextView section(String s) {
        TextView t = text(11, RUST, Typeface.create("monospace", Typeface.BOLD));
        t.setText("— " + s.toUpperCase(Locale.GERMAN));
        t.setLetterSpacing(0.18f);
        t.setPadding(dp(2), dp(26), 0, dp(8));
        return t;
    }

    private View tile(String icon, String label, View.OnClickListener click) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(14), dp(10), dp(10), dp(10));
        GradientDrawable g = new GradientDrawable(); g.setColor(CARD); g.setCornerRadius(dp(16)); g.setStroke(dp(1), LINE);
        t.setBackground(g);
        TextView i = text(24, INK, Typeface.DEFAULT); i.setText(icon);
        TextView l = text(14, INK, Typeface.DEFAULT_BOLD); l.setText(label); l.setPadding(0, dp(6), 0, 0);
        t.addView(i); t.addView(l);
        t.setOnClickListener(v -> { tick(v); click.onClick(v); });
        return t;
    }

    private interface OnToggle { void set(boolean on); }

    private View toggleRow(String icon, String title, String sub, boolean on, OnToggle cb) {
        LinearLayout r = row(icon, title, sub);
        final android.widget.Switch sw = new android.widget.Switch(this);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener((b, v) -> { tick(b); cb.set(v); });
        r.addView(sw);
        r.setOnClickListener(v -> sw.toggle());
        return r;
    }

    /* ---------- damaged screen: keep a left strip empty ---------- */
    private int damageLeft() {
        int pct = prefs == null ? 0 : prefs.getInt("dmg_left", 0);
        return pct <= 0 ? 0 : getResources().getDisplayMetrics().widthPixels * pct / 100;
    }

    /* ---------- video card: a shared YouTube video (or live stream) plays right on the home ---------- */
    private LinearLayout homeCol;
    private FrameLayout videoSlot;
    private android.webkit.WebView video;
    private String videoId = "";

    private void showVideo() {
        if (videoSlot == null) return;
        String id = prefs.getString("yt_id", "");
        if (id.equals(videoId)) return;
        videoSlot.removeAllViews();
        if (video != null) { video.destroy(); video = null; }
        videoId = id;
        videoSlot.setPadding(0, 0, 0, 0);
        if (id.isEmpty()) return;
        FrameLayout card = new FrameLayout(this) {
            @Override protected void onMeasure(int w, int h) {
                int width = MeasureSpec.getSize(w);
                int height = Math.min(width * 9 / 16, getResources().getDisplayMetrics().heightPixels * 2 / 5);
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
            }
        };
        GradientDrawable bg = new GradientDrawable(); bg.setColor(0xFF000000); bg.setCornerRadius(dp(16));
        card.setBackground(bg); card.setClipToOutline(true);
        video = new android.webkit.WebView(this);
        android.webkit.WebSettings ws = video.getSettings();
        ws.setJavaScriptEnabled(true); ws.setDomStorageEnabled(true); ws.setMediaPlaybackRequiresUserGesture(false);
        video.setBackgroundColor(0xFF000000);
        video.setWebChromeClient(new android.webkit.WebChromeClient());
        String html = "<!doctype html><html><body style='margin:0;background:#000'><iframe style='position:fixed;inset:0;width:100%;height:100%;border:0' "
            + "src='https://www.youtube-nocookie.com/embed/" + id + "?autoplay=1&playsinline=1&rel=0' allow='autoplay; encrypted-media; picture-in-picture; fullscreen' allowfullscreen></iframe></body></html>";
        video.loadDataWithBaseURL("https://architect-dna.ch/", html, "text/html", "utf-8", null);
        card.addView(video, new FrameLayout.LayoutParams(-1, -1));
        TextView x = text(15, 0xFFFFFFFF, Typeface.DEFAULT_BOLD); x.setText("✕"); x.setGravity(Gravity.CENTER);
        GradientDrawable xb = new GradientDrawable(); xb.setShape(GradientDrawable.OVAL); xb.setColor(0x99000000); x.setBackground(xb);
        x.setOnClickListener(v -> { prefs.edit().remove("yt_id").apply(); showVideo(); });
        FrameLayout.LayoutParams xl = new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.TOP | Gravity.END); xl.setMargins(0, dp(8), dp(8), 0);
        card.addView(x, xl);
        videoSlot.setPadding(0, dp(16), 0, 0);
        videoSlot.addView(card, new FrameLayout.LayoutParams(-1, -2));
    }

    private View linkRow(String icon, String title, String sub, View.OnClickListener click) {
        LinearLayout r = row(icon, title, sub);
        TextView ch = text(18, INK3, Typeface.DEFAULT); ch.setText("›");
        r.addView(ch);
        r.setOnClickListener(v -> { tick(v); click.onClick(v); });
        return r;
    }

    private LinearLayout row(String icon, String title, String sub) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable g = new GradientDrawable(); g.setColor(CARD); g.setCornerRadius(dp(14));
        r.setBackground(g);
        TextView i = text(18, INK, Typeface.DEFAULT); i.setText(icon); i.setGravity(Gravity.CENTER);
        r.addView(i, new LinearLayout.LayoutParams(dp(34), -2));
        LinearLayout tx = new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL); tx.setPadding(dp(8), 0, dp(8), 0);
        TextView t = text(15, INK, Typeface.DEFAULT_BOLD); t.setText(title);
        TextView s = text(12, INK2, Typeface.DEFAULT); s.setText(sub);
        tx.addView(t); tx.addView(s);
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(6);
        r.setLayoutParams(lp);
        return r;
    }

    private View histLine(String main, String meta, View.OnClickListener click) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(16), dp(8), dp(8), dp(8));
        TextView m = text(15, INK, Typeface.DEFAULT); m.setText(main);
        TextView w = text(11, INK3, Typeface.DEFAULT); w.setText(meta);
        l.addView(m); l.addView(w);
        if (click != null) l.setOnClickListener(click);
        return l;
    }

    /* ---------------- apps: one search field, nothing else ---------------- */

    private void buildDrawer() {
        drawer = new FrameLayout(this);
        drawer.setBackgroundColor(BG);
        drawer.setClickable(true);
        drawer.setVisibility(View.GONE);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(20), dp(24), dp(20), dp(10));
        drawer.addView(c, new FrameLayout.LayoutParams(-1, -1));

        search = new EditText(this);
        search.setHint(L.t("App suchen …"));
        search.setTextColor(INK);
        search.setHintTextColor(INK3);
        search.setTextSize(18);
        search.setSingleLine(true);
        search.setImeOptions(EditorInfo.IME_ACTION_GO);
        GradientDrawable sb = new GradientDrawable(); sb.setColor(CARD); sb.setCornerRadius(dp(14)); sb.setStroke(dp(1), LINE);
        search.setBackground(sb);
        search.setPadding(dp(16), dp(14), dp(16), dp(14));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { fillApps(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        search.setOnEditorActionListener((v, id, e) -> { searchEnter(); return true; });   // Enter: first match, else web
        c.addView(search, new LinearLayout.LayoutParams(-1, -2));

        drawerBody = new FrameLayout(this);
        LinearLayout.LayoutParams svl = new LinearLayout.LayoutParams(-1, 0, 1f); svl.topMargin = dp(10);
        c.addView(drawerBody, svl);

        root.addView(drawer, new FrameLayout.LayoutParams(-1, -1));
    }

    private void openDrawer() {
        useAt = 0;                                          // fresh usage each time the drawer opens
        if (editor.getVisibility() == View.VISIBLE) saveEditor();
        search.setText("");
        openFolder = null;
        fillApps();
        drawer.setVisibility(View.VISIBLE);
        // no auto keyboard: the tiles are visible at once; tap the field to search
    }

    private void closeDrawer() {
        pickSlot = -1;
        if (drawer == null || drawer.getVisibility() != View.VISIBLE) return;
        hideKeyboard(search);
        drawer.setVisibility(View.GONE);
    }

    private void loadApps() {
        List<App> out = new ArrayList<>();
        try {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo r : getPackageManager().queryIntentActivities(q, 0)) {
                if (r.activityInfo == null || getPackageName().equals(r.activityInfo.packageName) && OneHomeActivity.class.getName().equals(r.activityInfo.name)) continue;
                App a = new App();
                a.label = String.valueOf(r.loadLabel(getPackageManager()));
                a.pkg = r.activityInfo.packageName;
                a.cls = r.activityInfo.name;
                try { a.icon = r.loadIcon(getPackageManager()); } catch (Exception ignored) { }
                out.add(a);
            }
        } catch (Exception ignored) { }
        Collections.sort(out, (x, y) -> x.label.compareToIgnoreCase(y.label));
        main.post(() -> { apps.clear(); apps.addAll(out); appsLoadedAt = now(); renderDock(); if (drawer.getVisibility() == View.VISIBLE) fillApps(); });
    }

    private int hourBucket() { return java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) / 3; }

    private String key(App a) { return a.pkg + "/" + a.cls; }

    /** What you open at this time of day (Statistik): this 3-hour window counts triple, all-time once. */
    private List<App> suggested(int n) {
        final int hb = hourBucket();
        usage();
        java.util.Map<App, Float> score = new java.util.HashMap<>();
        for (App a : apps) {
            float v = prefs.getInt("u_" + key(a) + "_" + hb, 0) * 3 + prefs.getInt("n_" + key(a), 0);
            v += usedMin(a) / 15f;                         // + real time in the app over the last week, however it was opened
            if (v > 0) score.put(a, v);
        }
        List<App> out = new ArrayList<>(score.keySet());
        Collections.sort(out, (x, y) -> Float.compare(score.get(y), score.get(x)));
        return out.size() > n ? out.subList(0, n) : out;
    }

    /* Real use from Android (Usage access): apps opened from Gemini, notifications, split screen or another launcher count too. */
    private final java.util.Map<String, long[]> use = new java.util.HashMap<>();     // pkg → {foreground ms (7 days), last used}
    private long useAt;

    private boolean usageAllowed() {
        try {
            android.app.AppOpsManager ops = (android.app.AppOpsManager) getSystemService(APP_OPS_SERVICE);
            return ops.checkOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), getPackageName())
                == android.app.AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) { return false; }
    }

    private void usage() {
        if (now() - useAt < 60_000L) return;
        useAt = now();
        use.clear();
        if (!usageAllowed()) return;
        try {
            android.app.usage.UsageStatsManager um = (android.app.usage.UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
            long t = System.currentTimeMillis();
            for (android.app.usage.UsageStats u : um.queryAndAggregateUsageStats(t - 7L * 86_400_000L, t).values())
                use.put(u.getPackageName(), new long[]{u.getTotalTimeInForeground(), u.getLastTimeUsed()});
        } catch (Exception ignored) { }
    }

    /** One launcher entry per package only: ARC's many apps share a package, so its time can't be split among them. */
    private boolean ownEntry(App a) {
        if (a.pkg.equals(getPackageName()) || a.pkg.startsWith("ch.architectdna")) return false;
        int k = 0;
        for (App b : apps) if (b.pkg.equals(a.pkg) && ++k > 1) return false;
        return true;
    }

    private float usedMin(App a) {
        long[] u = use.get(a.pkg);
        return u == null || !ownEntry(a) ? 0 : u[0] / 60_000f;
    }

    private List<App> lastUsed(int n) {
        usage();
        List<App> out = new ArrayList<>();
        for (App a : apps) { long[] u = use.get(a.pkg); if (u != null && u[1] > 0 && u[0] > 0 && ownEntry(a)) out.add(a); }
        Collections.sort(out, (x, y) -> Long.compare(use.get(y.pkg)[1], use.get(x.pkg)[1]));
        return out.size() > n ? out.subList(0, n) : out;
    }

    private App byKey(String k) {
        if (k == null || k.isEmpty()) return null;
        for (App a : apps) if (key(a).equals(k)) return a;
        return null;
    }

    private void renderDock() {
        if (dockRow == null) return;
        dockRow.removeAllViews();
        List<App> sug = suggested(8);
        java.util.Set<String> used = new java.util.HashSet<>();
        for (int i = 0; i < 4; i++) used.add(prefs.getString("dock" + i, ""));
        int si = 0;
        for (int i = 0; i < 4; i++) {
            final int slot = i;
            App a = byKey(prefs.getString("dock" + i, ""));
            boolean guess = false;
            if (a == null) {                                   // empty slot: a faint suggestion for this hour
                while (si < sug.size() && used.contains(key(sug.get(si)))) si++;
                if (si < sug.size()) { a = sug.get(si++); guess = true; used.add(key(a)); }
            }
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(0, dp(6), 0, dp(6));
            ImageView iv = new ImageView(this);
            cell.addView(iv, new LinearLayout.LayoutParams(dp(44), dp(44)));
            TextView t = text(11, INK2, Typeface.DEFAULT);
            t.setSingleLine(true); t.setEllipsize(android.text.TextUtils.TruncateAt.END); t.setGravity(Gravity.CENTER);
            t.setPadding(dp(2), dp(4), dp(2), 0);
            cell.addView(t, new LinearLayout.LayoutParams(-1, -2));
            if (a != null) {
                final App fa = a;
                if (a.icon != null) iv.setImageDrawable(a.icon);
                t.setText(a.label);
                if (guess) cell.setAlpha(0.55f);
                cell.setOnClickListener(v -> { tick(v); launch(fa); });
            } else {
                GradientDrawable ph = new GradientDrawable(); ph.setShape(GradientDrawable.OVAL); ph.setStroke(dp(1.5f), LINE);
                iv.setBackground(ph);
                t.setText("+");
                cell.setOnClickListener(v -> { tick(v); pickFor(slot); });
            }
            cell.setOnLongClickListener(v -> { confirm(v); pickFor(slot); return true; });
            dockRow.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
        }
    }

    private void pickFor(int slot) {
        pickSlot = slot;
        openDrawer();
        Toast.makeText(this, L.t("App für das Dock wählen"), Toast.LENGTH_SHORT).show();
    }

    private List<App> matches(String q) {
        List<App> out = new ArrayList<>();
        if (q.isEmpty()) { out.addAll(apps); return out; }
        for (App a : apps) if (a.label.toLowerCase(Locale.ROOT).startsWith(q)) out.add(a);     // starts-with first
        for (App a : apps) { String l = a.label.toLowerCase(Locale.ROOT); if (!l.startsWith(q) && l.contains(q)) out.add(a); }
        return out;
    }

    /* ---------- grid + folders (Windows-10 style groups) ---------- */

    private String openFolder;            // folder shown in the drawer, null = all

    /** Folders: name → app keys, in prefs as JSON (order kept). First time: the ARC apps get their own folder. */
    private JSONObject folders() {
        String raw = prefs.getString("folders", null);
        if (raw == null) {
            JSONObject f = new JSONObject();
            JSONArray arc = new JSONArray();
            for (App a : apps) if (a.label.startsWith("ARC")) arc.put(key(a));
            try { if (arc.length() >= 2) f.put("ARC", arc); } catch (Exception ignored) { }
            if (!apps.isEmpty()) prefs.edit().putString("folders", f.toString()).apply();
            return f;
        }
        try { return new JSONObject(raw); } catch (Exception e) { return new JSONObject(); }
    }

    private void saveFolders(JSONObject f) { prefs.edit().putString("folders", f.toString()).apply(); }

    private String folderOf(JSONObject f, String k) {
        java.util.Iterator<String> it = f.keys();
        while (it.hasNext()) {
            String n = it.next();
            JSONArray a = f.optJSONArray(n);
            if (a != null) for (int i = 0; i < a.length(); i++) if (k.equals(a.optString(i))) return n;
        }
        return null;
    }

    private List<App> appsIn(JSONObject f, String name) {
        List<App> out = new ArrayList<>();
        JSONArray a = f.optJSONArray(name);
        if (a != null) for (int i = 0; i < a.length(); i++) { App x = byKey(a.optString(i)); if (x != null) out.add(x); }
        Collections.sort(out, (x, y) -> x.label.compareToIgnoreCase(y.label));
        return out;
    }

    private void moveTo(App app, String folder) {
        JSONObject f = folders();
        String k = key(app);
        java.util.Iterator<String> it = f.keys();
        List<String> names = new ArrayList<>();
        while (it.hasNext()) names.add(it.next());
        try {
            for (String n : names) {
                JSONArray a = f.optJSONArray(n), b = new JSONArray();
                if (a == null) continue;
                for (int i = 0; i < a.length(); i++) if (!k.equals(a.optString(i))) b.put(a.optString(i));
                if (b.length() == 0 && !n.equals(folder)) f.remove(n); else f.put(n, b);
            }
            if (folder != null) {
                JSONArray a = f.optJSONArray(folder);
                if (a == null) { a = new JSONArray(); f.put(folder, a); }
                a.put(k);
            }
        } catch (Exception ignored) { }
        saveFolders(f);
        fillApps();
    }

    private int columns() {
        float wdp = getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density;
        return Math.max(4, Math.min(10, (int) (wdp / 104)));
    }

    /** Search results / picking: icons in rows across the whole width. */
    private void grid(List<View> cells) {
        int cols = columns();
        LinearLayout row = null;
        for (int i = 0; i < cells.size(); i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setPadding(0, dp(4), 0, dp(4));
                appList.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            row.addView(cells.get(i), new LinearLayout.LayoutParams(0, -2, 1f));
        }
        if (row != null) for (int i = cells.size() % cols; i > 0 && i < cols; i++) row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
    }

    private LinearLayout cell(View icon, String label, String sub) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(4), dp(8), dp(4), dp(8));
        c.addView(icon, new LinearLayout.LayoutParams(dp(52), dp(52)));
        TextView t = text(12, INK, Typeface.DEFAULT);
        t.setText(label); t.setGravity(Gravity.CENTER); t.setMaxLines(2); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(0, dp(6), 0, 0);
        c.addView(t, new LinearLayout.LayoutParams(-1, -2));
        if (sub != null) { TextView u = text(10, INK3, Typeface.DEFAULT); u.setText(sub); u.setGravity(Gravity.CENTER); c.addView(u, new LinearLayout.LayoutParams(-1, -2)); }
        return c;
    }

    private View appCell(final App a) {
        ImageView ic = new ImageView(this);
        if (a.icon != null) ic.setImageDrawable(a.icon);
        LinearLayout c = cell(ic, a.label, null);
        c.setOnClickListener(v -> { tick(v); choose(a); });
        c.setOnLongClickListener(v -> { appActions(a, null); return true; });
        return c;
    }

    /* ---------- Start screen: Windows-10 tiles in groups, the A–Z list on the left ---------- */

    private static final int[] ACCENTS = {0xFFB5271E, 0xFF0063B1, 0xFF00796B, 0xFF6B3FA0, 0xFFCA5010, 0xFF2D7D9A, 0xFF8E8CD8, 0xFF498205, 0xFFC30052, 0xFF515C6B};
    private final java.util.Map<String, Integer> tileCol = new java.util.HashMap<>();
    private final java.util.Map<String, Long> installed = new java.util.HashMap<>();

    /** The tile colour: the icon's strongest colour, or an accent when the icon is mostly white/grey. */
    private int tileColour(App a) {
        String k = key(a);
        Integer c = tileCol.get(k);
        if (c != null) return c;
        int out = ACCENTS[Math.abs(k.hashCode()) % ACCENTS.length];
        try {
            if (a.icon != null) {
                android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(24, 24, android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Canvas cv = new android.graphics.Canvas(b);
                a.icon.setBounds(0, 0, 24, 24);
                a.icon.draw(cv);
                float[] hsv = new float[3];
                double r = 0, g = 0, bl = 0, n = 0;
                for (int y = 0; y < 24; y++) for (int x = 0; x < 24; x++) {
                    int px = b.getPixel(x, y);
                    if (Color.alpha(px) < 200) continue;
                    Color.colorToHSV(px, hsv);
                    if (hsv[1] < 0.35f || hsv[2] < 0.25f) continue;
                    double wgt = hsv[1] * hsv[2];
                    r += Color.red(px) * wgt; g += Color.green(px) * wgt; bl += Color.blue(px) * wgt; n += wgt;
                }
                if (n > 8) {
                    int avg = Color.rgb((int) (r / n), (int) (g / n), (int) (bl / n));
                    Color.colorToHSV(avg, hsv);
                    hsv[1] = Math.min(1f, hsv[1] * 1.1f);
                    hsv[2] = Math.min(0.78f, Math.max(0.45f, hsv[2] * 0.85f));
                    out = Color.HSVToColor(hsv);
                }
            }
        } catch (Exception ignored) { }
        tileCol.put(k, out);
        return out;
    }

    /** 0 small 1×1, 1 medium 2×2, 2 wide 4×2, 3 large 4×4 (units of a 6-wide group). */
    private int tileSize(String k, int idx, boolean first) {
        int d = first && idx == 0 ? 3 : idx == 0 ? 2 : 1;
        return prefs.getInt("ts_" + k, d);
    }

    private long installedAt(App a) {
        Long v = installed.get(a.pkg);
        if (v == null) {
            try { v = getPackageManager().getPackageInfo(a.pkg, 0).firstInstallTime; } catch (Exception e) { v = 0L; }
            installed.put(a.pkg, v);
        }
        return v;
    }

    /** First run: sensible groups from what is installed (only once; then they are yours). */
    private void autoGroups() {
        if (prefs.getBoolean("groups_v1", false) || apps.isEmpty()) return;
        JSONObject f = folders();
        String[][] rules = {
            {"Kommunikation", "whatsapp|telegram|proton|contacts|dialer|messag|mms|signal|mail|thunderbird|teams|discord"},
            {"Medien", "camera|music|video|youtube|spotify|edjing|photos|gallery|player|podcast|netflix|soundcloud|dj"},
            {"Google", "^com\\.google|^com\\.android\\.chrome"},
            {"Werkzeuge", "calculator|calendar|clock|deskclock|files|documents|downloads|settings|notes|keep|drive|docs|translate|maps"}};
        try {
            for (String[] r : rules) {
                java.util.regex.Pattern p = java.util.regex.Pattern.compile(r[1]);
                JSONArray a = new JSONArray();
                for (App x : apps) if (folderOf(f, key(x)) == null && p.matcher(x.pkg.toLowerCase(Locale.ROOT)).find()) a.put(key(x));
                if (a.length() >= 2) f.put(r[0], a);
            }
        } catch (Exception ignored) { }
        saveFolders(f);
        prefs.edit().putBoolean("groups_v1", true).apply();
    }

    private View tile(final App a, int size, int unit, int gap) {
        int w = size == 0 ? 1 : size == 1 ? 2 : 4, h = size == 0 ? 1 : size == 3 ? 4 : 2;
        FrameLayout t = new FrameLayout(this);
        int col = tileColour(a);
        GradientDrawable bg = new GradientDrawable(); bg.setColor(trans(col, 0xC2)); bg.setCornerRadius(dp(4));   // see-through tile
        GradientDrawable pressed = new GradientDrawable(); pressed.setColor(0xFFFFFFFF); pressed.setCornerRadius(dp(4));
        t.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x44FFFFFF), bg, pressed));
        int pw = w * unit + (w - 1) * gap, ph = h * unit + (h - 1) * gap;
        ImageView ic = new ImageView(this);
        if (a.icon != null) ic.setImageDrawable(a.icon);
        int is = size == 0 ? (int) (unit * 0.62f) : size == 3 ? (int) (unit * 1.5f) : (int) (unit * 0.82f);
        FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(is, is, Gravity.CENTER);
        if (size != 0) il.bottomMargin = dp(8);
        t.addView(ic, il);
        if (size != 0) {
            TextView l = text(size == 1 ? 11 : 12, 0xFFFFFFFF, Typeface.DEFAULT);
            l.setText(a.label); l.setSingleLine(true); l.setEllipsize(android.text.TextUtils.TruncateAt.END);
            FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.START);
            l.setPadding(dp(7), 0, dp(7), dp(5));
            t.addView(l, ll);
        }
        t.setOnClickListener(v -> { tick(v); choose(a); });
        t.setOnLongClickListener(v -> { tileActions(a); return true; });
        t.setLayoutParams(new FrameLayout.LayoutParams(pw, ph));
        return t;
    }

    /** One group: a header and its tiles packed into a 6-unit-wide grid. Returns its height in px. */
    private int group(LinearLayout into, final String name, List<App> list, int width, boolean dynamic) {
        int gap = dp(4), unit = (width - 5 * gap) / 6;
        TextView h = text(13, INK, Typeface.DEFAULT_BOLD);
        h.setText(name);
        h.setPadding(dp(2), dp(14), 0, dp(8));
        if (!dynamic) {
            h.setOnClickListener(v -> askName(name, nn -> renameFolder(name, nn)));
            h.setOnLongClickListener(v -> { folderActions(name); return true; });
        }
        into.addView(h);
        FrameLayout box = new FrameLayout(this);
        List<boolean[]> occ = new ArrayList<>();
        int rows = 0;
        for (int i = 0; i < list.size(); i++) {
            App a = list.get(i);
            int size = tileSize(key(a), i, dynamic);
            int w = size == 0 ? 1 : size == 1 ? 2 : 4, hh = size == 0 ? 1 : size == 3 ? 4 : 2;
            int pr = -1, pc = -1;
            for (int r = 0; pr < 0; r++) {
                while (occ.size() < r + hh) occ.add(new boolean[6]);
                for (int c = 0; c + w <= 6 && pr < 0; c++) {
                    boolean free = true;
                    for (int y = r; y < r + hh && free; y++) for (int x = c; x < c + w; x++) if (occ.get(y)[x]) { free = false; break; }
                    if (free) { pr = r; pc = c; }
                }
            }
            for (int y = pr; y < pr + hh; y++) for (int x = pc; x < pc + w; x++) occ.get(y)[x] = true;
            rows = Math.max(rows, pr + hh);
            View t = tile(a, size, unit, gap);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) t.getLayoutParams();
            lp.leftMargin = pc * (unit + gap);
            lp.topMargin = pr * (unit + gap);
            box.addView(t, lp);
        }
        int hpx = rows * unit + Math.max(0, rows - 1) * gap;
        into.addView(box, new LinearLayout.LayoutParams(width, hpx));
        return hpx + dp(44);
    }

    /** The A–Z list (left pane on a tablet, under the tiles on a phone). */
    private void azList(LinearLayout into) {
        List<App> most = suggested(6);
        if (!most.isEmpty()) {
            into.addView(section(L.t("Meistgenutzt")));
            for (App a : most) into.addView(listRow(a));
        }
        List<App> last = lastUsed(4);
        if (!last.isEmpty()) {
            into.addView(section(L.t("Zuletzt benutzt")));
            for (App a : last) into.addView(listRow(a));
        } else if (!usageAllowed()) {
            into.addView(section(L.t("Zuletzt benutzt")));
            TextView ask = text(13, RUST, Typeface.DEFAULT);
            ask.setText(L.t("Nutzungszugriff erlauben ›  dann zählt auch Gemini & Co., egal wie du sie öffnest"));
            ask.setPadding(dp(8), dp(8), dp(8), dp(8));
            ask.setOnClickListener(v -> {
                useAt = 0;
                try { startActivity(new Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS).setData(android.net.Uri.parse("package:" + getPackageName()))); }
                catch (Exception e) { startActivity(new Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
            });
            into.addView(ask);
        }
        List<App> recent = new ArrayList<>(apps);
        Collections.sort(recent, (x, y) -> Long.compare(installedAt(y), installedAt(x)));
        into.addView(section(L.t("Zuletzt hinzugefügt")));
        for (int i = 0; i < Math.min(3, recent.size()); i++) into.addView(listRow(recent.get(i)));
        into.addView(section(L.t("Alle Apps")));
        String letter = "";
        for (App a : apps) {
            String l = a.label.isEmpty() ? "#" : a.label.substring(0, 1).toUpperCase(Locale.GERMAN);
            if (!Character.isLetter(l.charAt(0))) l = "#";
            if (!l.equals(letter)) {
                letter = l;
                TextView h = text(15, RUST, Typeface.DEFAULT_BOLD);
                h.setText(l);
                h.setPadding(dp(8), dp(12), 0, dp(2));
                into.addView(h);
            }
            into.addView(listRow(a));
        }
    }

    private View listRow(final App a) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(6), dp(6), dp(6), dp(6));
        ImageView ic = new ImageView(this);
        if (a.icon != null) ic.setImageDrawable(a.icon);
        GradientDrawable ib = new GradientDrawable(); ib.setColor(tileColour(a)); ib.setCornerRadius(dp(3));
        ic.setBackground(ib);
        ic.setPadding(dp(4), dp(4), dp(4), dp(4));
        row.addView(ic, new LinearLayout.LayoutParams(dp(32), dp(32)));
        TextView t = text(14, INK, Typeface.DEFAULT);
        t.setText(a.label); t.setSingleLine(true); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(dp(12), 0, 0, 0);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        row.setOnClickListener(v -> { tick(v); choose(a); });
        row.setOnLongClickListener(v -> { appActions(a, null); return true; });
        return row;
    }

    private ScrollView scroller(LinearLayout content) {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(content);
        return sv;
    }

    private void fillApps() {
        drawerBody.removeAllViews();
        appList = new LinearLayout(this);
        appList.setOrientation(LinearLayout.VERTICAL);
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        if (!q.isEmpty() || pickSlot >= 0) {                     // searching / picking: everything, flat
            drawerBody.addView(scroller(appList), new FrameLayout.LayoutParams(-1, -1));
            List<View> cells = new ArrayList<>();
            for (App a : matches(q)) { cells.add(appCell(a)); if (cells.size() >= 120) break; }
            grid(cells);
            if (cells.isEmpty()) empty();
            return;
        }
        if (apps.isEmpty()) { drawerBody.addView(scroller(appList)); empty(); return; }
        autoGroups();
        openFolder = null;
        JSONObject f = folders();
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        boolean wide = dm.widthPixels > dm.heightPixels && dm.widthPixels / dm.density > 700;
        int total = dm.widthPixels - dp(40);
        int leftW = wide ? (int) (total * 0.24f) : 0, rightW = total - leftW - (wide ? dp(20) : 0);

        LinearLayout split = new LinearLayout(this);
        drawerBody.addView(split, new FrameLayout.LayoutParams(-1, -1));
        if (wide) {
            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            azList(left);
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(leftW, -1); ll.rightMargin = dp(20);
            split.addView(scroller(left), ll);
        }
        // tile groups flow into as many columns as fit, each column as tall as needed (masonry)
        int gapG = dp(22), cols = Math.max(1, (rightW + gapG) / (dp(300) + gapG));
        int groupW = (rightW - (cols - 1) * gapG) / cols;
        LinearLayout colsRow = new LinearLayout(this);
        LinearLayout[] colV = new LinearLayout[cols];
        int[] colH = new int[cols];
        for (int i = 0; i < cols; i++) {
            colV[i] = new LinearLayout(this);
            colV[i].setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(groupW, -2);
            if (i < cols - 1) cl.rightMargin = gapG;
            colsRow.addView(colV[i], cl);
        }
        List<Object[]> groups = new ArrayList<>();
        List<App> top = suggested(5);
        if (!top.isEmpty()) groups.add(new Object[]{L.t("Jetzt oft"), top, true});
        java.util.Iterator<String> it = f.keys();
        while (it.hasNext()) {
            String n = it.next();
            List<App> in = appsIn(f, n);
            if (!in.isEmpty()) groups.add(new Object[]{n, in, false});
        }
        for (Object[] g : groups) {
            int k = 0;
            for (int i = 1; i < cols; i++) if (colH[i] < colH[k]) k = i;
            @SuppressWarnings("unchecked") List<App> l = (List<App>) g[1];
            colH[k] += group(colV[k], (String) g[0], l, groupW, (Boolean) g[2]);
        }
        appList.addView(colsRow);
        TextView hint = text(11, INK3, Typeface.DEFAULT);
        hint.setText(L.t("App lang drücken = an Start anheften · Gruppenname tippen = umbenennen"));
        hint.setPadding(dp(2), dp(18), 0, dp(20));
        appList.addView(hint);
        if (!wide) azList(appList);
        split.addView(scroller(appList), new LinearLayout.LayoutParams(0, -1, 1f));
    }

    private void empty() {
        TextView e = text(14, INK3, Typeface.DEFAULT);
        e.setText(apps.isEmpty() ? L.t("Apps laden …") : L.t("Keine App gefunden. Enter = im Web suchen"));
        e.setPadding(dp(6), dp(16), 0, 0);
        appList.addView(e);
    }

    private void renameFolder(String name, String nn) {
        JSONObject f = folders(), out = new JSONObject();
        java.util.Iterator<String> it = f.keys();
        try { while (it.hasNext()) { String k = it.next(); out.put(k.equals(name) ? nn : k, f.get(k)); } } catch (Exception ignored) { }
        saveFolders(out);
        fillApps();
    }

    /** Long-press a tile: size, group, unpin, plus the usual. */
    private void tileActions(App a) {
        getWindow().getDecorView().performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        boolean pinned = folderOf(folders(), key(a)) != null;
        List<String> items = new ArrayList<>();
        items.add(L.t("Grösse ändern …"));
        items.add(L.t("In andere Gruppe …"));
        if (pinned) items.add(L.t("Von Start lösen"));
        items.add(L.t("Ins Dock"));
        items.add(L.t("App-Info"));
        new android.app.AlertDialog.Builder(this).setTitle(a.label).setItems(items.toArray(new String[0]), (d, w) -> {
            String it = items.get(w);
            if (w == 0) {
                String[] sz = {L.t("Klein"), L.t("Mittel"), L.t("Breit"), L.t("Gross")};
                new android.app.AlertDialog.Builder(this).setTitle(L.t("Grösse")).setItems(sz, (d2, w2) -> {
                    prefs.edit().putInt("ts_" + key(a), w2).apply();
                    fillApps();
                }).show();
            } else if (w == 1) pickFolder(a);
            else if (it.equals(L.t("Von Start lösen"))) moveTo(a, null);
            else if (it.equals(L.t("Ins Dock"))) {
                int free = 0;
                for (int i = 0; i < 4; i++) if (prefs.getString("dock" + i, "").isEmpty()) { free = i; break; }
                prefs.edit().putString("dock" + free, key(a)).apply();
                renderDock();
                Toast.makeText(this, a.label + L.t(" ist jetzt im Dock"), Toast.LENGTH_SHORT).show();
            } else try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + a.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception ignored) { }
        }).show();
    }

    private void folderActions(String name) {
        String[] items = {L.t("Umbenennen"), L.t("Gruppe auflösen")};
        new android.app.AlertDialog.Builder(this).setTitle(name).setItems(items, (d, w) -> {
            if (w == 0) askName(name, nn -> {
                JSONObject f = folders(), out = new JSONObject();
                java.util.Iterator<String> it = f.keys();
                try { while (it.hasNext()) { String k = it.next(); out.put(k.equals(name) ? nn : k, f.get(k)); } } catch (Exception ignored) { }
                saveFolders(out);
                if (name.equals(openFolder)) openFolder = nn;
                fillApps();
            });
            else {
                JSONObject f = folders();
                f.remove(name);
                saveFolders(f);
                openFolder = null;
                fillApps();
            }
        }).show();
    }

    private interface NameDone { void done(String name); }

    private void askName(String preset, NameDone done) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setHint(L.t("Name der Gruppe"));
        if (preset != null) { e.setText(preset); e.setSelectAllOnFocus(true); }
        new android.app.AlertDialog.Builder(this).setTitle(L.t("Gruppe")).setView(e)
            .setPositiveButton("OK", (d, w) -> { String n = e.getText().toString().trim(); if (!n.isEmpty()) done.done(n); })
            .setNegativeButton(L.t("Abbrechen"), null).show();
    }

    private void pickFolder(App a) {
        JSONObject f = folders();
        List<String> names = new ArrayList<>();
        java.util.Iterator<String> it = f.keys();
        while (it.hasNext()) names.add(it.next());
        String cur = folderOf(f, key(a));
        List<String> items = new ArrayList<>();
        items.add(L.t("+ Neue Gruppe"));
        if (cur != null) items.add(L.t("Von Start lösen"));
        for (String n : names) if (!n.equals(cur)) items.add("📁 " + n);
        new android.app.AlertDialog.Builder(this).setTitle(a.label).setItems(items.toArray(new String[0]), (d, w) -> {
            String it2 = items.get(w);
            if (w == 0) askName(null, n -> moveTo(a, n));
            else if (cur != null && w == 1) moveTo(a, null);
            else moveTo(a, it2.substring(3));
        }).show();
    }

    /** Enter in the search: the first match, or a web search when nothing matches. */
    private void searchEnter() {
        String q = search.getText().toString().trim();
        List<App> m = matches(q.toLowerCase(Locale.ROOT));
        if (!m.isEmpty()) { choose(m.get(0)); return; }
        if (q.isEmpty()) return;
        try { startActivity(new Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); closeDrawer(); }
        catch (Exception e) { Toast.makeText(this, L.t("Keine Suche verfügbar."), Toast.LENGTH_SHORT).show(); }
    }

    private void choose(App a) {
        if (pickSlot >= 0) {
            prefs.edit().putString("dock" + pickSlot, key(a)).apply();
            pickSlot = -1;
            renderDock();
            closeDrawer();
            return;
        }
        launch(a);
    }

    /** Long-press an app: dock, folder, info, uninstall. */
    private void appActions(App a, LinearLayout host) {
        getWindow().getDecorView().performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        String[] items = {L.t("Ins Dock"), L.t("📌 An Start anheften …"), L.t("App-Info"), L.t("Löschen")};
        new android.app.AlertDialog.Builder(this).setTitle(a.label).setItems(items, (d, w) -> {
            if (w == 0) {
                int free = 0;
                for (int i = 0; i < 4; i++) if (prefs.getString("dock" + i, "").isEmpty()) { free = i; break; }
                prefs.edit().putString("dock" + free, key(a)).apply();
                renderDock();
                Toast.makeText(this, a.label + L.t(" ist jetzt im Dock"), Toast.LENGTH_SHORT).show();
            } else if (w == 1) pickFolder(a);
            else try {
                startActivity((w == 2
                    ? new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + a.pkg))
                    : new Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:" + a.pkg))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception ignored) { }
        }).show();
    }

    @SuppressWarnings({"WrongConstant"})
    private void expandNotifications() {
        try {
            Object sb = getSystemService("statusbar");
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sb);
        } catch (Exception ignored) { }
    }

    private void launch(App a) {
        if (Purpose.guarded(this, a.pkg)) { askPurpose(a); return; }
        open(a);
    }

    /** Before a feed app: what for? A slim sheet from the bottom in ARC One's own look. One tap on a recent
     *  purpose or "Nur kurz" opens the app; typing is optional (no keyboard forced up). Never blocks. */
    private void askPurpose(final App a) {
        Purpose.asked(this, a.pkg);
        final FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(0x99000000);
        final LinearLayout s = new LinearLayout(this);
        s.setOrientation(LinearLayout.VERTICAL);
        s.setPadding(dp(22), dp(22), dp(22), dp(26));
        GradientDrawable sb = new GradientDrawable(); sb.setColor(CARD); sb.setCornerRadii(new float[]{dp(22), dp(22), dp(22), dp(22), 0, 0, 0, 0});
        s.setBackground(sb);
        s.setClickable(true);
        final Runnable close = () -> { hideKeyboard(s); root.removeView(dim); };
        dim.setOnClickListener(v -> close.run());
        final java.util.function.Consumer<String> go = why -> { close.run(); Purpose.begin(this, why, a.label); open(a); };

        TextView t = text(22, INK, Typeface.create("sans-serif-black", Typeface.NORMAL));
        t.setText(L.t("Wozu ") + a.label + "?");
        s.addView(t);

        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.VERTICAL);
        for (final String r : Purpose.recent(this)) {
            TextView c = pill("↺  " + r, BG, INK2);
            c.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            c.setSingleLine(true);
            c.setEllipsize(android.text.TextUtils.TruncateAt.END);
            c.setOnClickListener(v -> { tick(v); go.accept(r); });
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2); cl.topMargin = dp(8);
            chips.addView(c, cl);
        }
        s.addView(chips);

        final EditText in = new EditText(this);
        in.setHint(L.t("Oder kurz schreiben …"));
        in.setTextColor(INK); in.setHintTextColor(INK3);
        in.setSingleLine(true);
        in.setImeOptions(EditorInfo.IME_ACTION_GO);
        in.setOnEditorActionListener((v, id, e) -> { go.accept(in.getText().toString().trim()); return true; });
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(-1, -2); il.topMargin = dp(10);
        s.addView(in, il);

        LinearLayout row = new LinearLayout(this);
        TextView quick = pill(L.t("Nur kurz →"), INK, BG);
        quick.setOnClickListener(v -> { tick(v); go.accept(in.getText().toString().trim()); });
        TextView no = pill(L.t("Doch nicht"), CARD, INK2);
        no.setOnClickListener(v -> { tick(v); close.run(); });
        row.addView(no, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(0, -2, 1.4f); ql.leftMargin = dp(10);
        row.addView(quick, ql);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.topMargin = dp(16);
        s.addView(row, rl);

        dim.addView(s, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        s.setTranslationY(dp(300));
        s.animate().translationY(0).setDuration(180).start();
    }

    /** Back home with a purpose still open (and at least 3 min later): one slim line, not a dialog. */
    private View purposeBar;
    private void checkPurpose() {
        if (purposeBar != null) { root.removeView(purposeBar); purposeBar = null; }
        String p = Purpose.current(this);
        if (p.isEmpty() || now() - Purpose.since(this) < 3 * 60_000L) return;
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(10), dp(10), dp(10));
        GradientDrawable bb = new GradientDrawable(); bb.setColor(CARD); bb.setCornerRadius(dp(16)); bb.setStroke(dp(1), LINE);
        bar.setBackground(bb);
        TextView q = text(13, INK2, Typeface.DEFAULT);
        q.setText(L.t("Erledigt? ") + p);
        q.setSingleLine(true); q.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(q, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView yes = pill(L.t("Ja ✓"), INK, BG);
        TextView no = pill("✕", CARD, INK3);
        final View[] me = {bar};
        yes.setOnClickListener(v -> { confirm(v); Purpose.end(this); root.removeView(me[0]); purposeBar = null; });
        no.setOnClickListener(v -> { tick(v); Purpose.end(this, "vergessen"); root.removeView(me[0]); purposeBar = null; });
        bar.addView(yes);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-2, -2); nl.leftMargin = dp(6);
        bar.addView(no, nl);
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        fl.setMargins(dp(16), dp(86), dp(16), 0);
        root.addView(bar, fl);
        purposeBar = bar;
    }

    private void open(App a) {
        String k = key(a);
        prefs.edit().putInt("n_" + k, prefs.getInt("n_" + k, 0) + 1)
            .putInt("u_" + k + "_" + hourBucket(), prefs.getInt("u_" + k + "_" + hourBucket(), 0) + 1).apply();
        try {
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(a.pkg, a.cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            closeDrawer();
        } catch (Exception e) {
            Toast.makeText(this, L.t("Konnte die App nicht öffnen."), Toast.LENGTH_SHORT).show();
        }
    }

    /* ---------------- helpers ---------------- */

    private static long now() { return System.currentTimeMillis(); }

    private static String ago(long ms) {
        long m = Math.max(0, ms / 60_000);
        if (m < 1) return L.t("gerade eben");
        if (m < 60) return m + L.t(" Min.");
        long h = m / 60;
        if (h < 24) return h + L.t(" Std. ") + (m % 60) + L.t(" Min.");
        long d = h / 24;
        return d == 1 ? L.t("gestern") : d + L.t(" Tagen");
    }

    private void hideKeyboard(View v) {
        InputMethodManager im = getSystemService(InputMethodManager.class);
        if (im != null) im.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    private TextView text(float sp, int color, Typeface tf) {
        TextView t = new TextView(this);
        t.setTextSize(sp); t.setTextColor(color); t.setTypeface(tf);
        return t;
    }

    /** A thin row of hand-drawn flowers that sway gently (same spirit as the whiteboard doodles). */
    private final class FlowerStrip extends View {
        private final android.graphics.Paint fp = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path fpath = new android.graphics.Path();
        private final int[] petal = {RUST, BRONZE, 0xFF6FB6A0, 0xFFC98BBE, 0xFF8FA7D8};
        FlowerStrip(android.content.Context c) {
            super(c);
            fp.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            fp.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        }
        @Override protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth(), h = getHeight(), t = android.os.SystemClock.uptimeMillis() / 1000f;
            int n = Math.max(4, (int) (w / dp(84)));
            for (int i = 0; i < n; i++) {
                float fx = w * (i + 0.5f) / n, ground = h - dp(2), stem = h * (0.62f + 0.14f * ((i * 7) % 3));
                float sway = (float) Math.sin(t * 1.2 + i) * dp(6);
                fp.setStyle(android.graphics.Paint.Style.STROKE);
                fp.setColor(trans(0xFF6FB07A, 0xCC));
                fp.setStrokeWidth(dp(1.8f));
                fpath.reset();
                fpath.moveTo(fx, ground);
                fpath.quadTo(fx + sway * 0.4f, ground - stem / 2, fx + sway, ground - stem);
                c.drawPath(fpath, fp);
                float hx = fx + sway, hy = ground - stem;
                int col = petal[(i * 3) % petal.length];
                fp.setColor(trans(col, 0xD0));
                for (int k = 0; k < 6; k++) {
                    double a = k * Math.PI / 3 + t * 0.3 * (i % 2 == 0 ? 1 : -1);
                    c.drawCircle(hx + (float) Math.cos(a) * dp(6.5f), hy + (float) Math.sin(a) * dp(6.5f), dp(4.5f), fp);
                }
                fp.setStyle(android.graphics.Paint.Style.FILL);
                fp.setColor(trans(BRONZE, 0xE0));
                c.drawCircle(hx, hy, dp(3.2f), fp);
            }
            postInvalidateDelayed(40);
        }
    }

    private static final int BRONZE = 0xFFBE8C4E;
    private static int trans(int c, int a) { return (c & 0xFFFFFF) | (a << 24); }

    /** Buttons let the wallpaper through now: dark pills are frosted glass, coloured ones keep their colour. */
    private TextView pill(String s, int fill, int ink) {
        TextView t = text(14, ink, Typeface.DEFAULT_BOLD);
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), dp(11), dp(16), dp(11));
        GradientDrawable g = new GradientDrawable(); g.setColor(fill); g.setCornerRadius(dp(22));
        if (fill == CARD) g.setStroke(dp(1), LINE);
        t.setBackground(g);
        return t;
    }

    /** A white → bronze "player" pill: cream sheen, bronze edge and ink. Used for the active day-stars. */
    private TextView playerPill(String s) {
        TextView t = text(14, 0xFF4A3A20, Typeface.DEFAULT_BOLD);
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), dp(11), dp(16), dp(11));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFFFBF7EF, 0xFFE7D6B8});
        g.setCornerRadius(dp(22));
        g.setStroke(dp(1), trans(BRONZE, 0xC0));
        t.setBackground(g);
        return t;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
