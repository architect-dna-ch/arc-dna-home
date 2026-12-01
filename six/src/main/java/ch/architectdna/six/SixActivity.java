package ch.architectdna.six;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Launcher 6 — a calm home.
 *
 * Your own wallpaper behind everything. A big clock (tap: alarms) and the date (tap: calendar), one line
 * you can write on, and a dock of four apps. Swipe up anywhere: every app, with the keyboard already open;
 * Enter starts the first match. Swipe down: notifications. Long-press a dock slot to change it, long-press
 * an app for "in the dock / info / uninstall", long-press empty space for the few settings there are.
 * No pop-ups, no questions, no overlays.
 */
public class SixActivity extends Activity {

    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private FrameLayout root;
    private LinearLayout home, dock;
    private TextView clock, date, note;
    private EditText noteEdit;
    private FrameLayout drawer;
    private EditText search;
    private LinearLayout list;
    private final List<App> apps = new ArrayList<>();
    private final Map<String, Drawable> icons = new HashMap<>();
    private int pickSlot = -1;                         // choosing an app for a dock slot
    private SelfUpdater updater;

    private boolean dark;
    private int ink, ink2, sheetBg, sheetInk, sheetInk2, sheetLine, accent = 0xFFE0573B;

    static final class App {
        final String label, pkg, cls;
        App(String l, String p, String c) { label = l; pkg = p; cls = c; }
        String key() { return pkg + "/" + cls; }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("six", MODE_PRIVATE);
        dark = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
            == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        ink = 0xFFFFFFFF; ink2 = 0xCCFFFFFF;                // on the wallpaper: always light, with a soft shadow
        sheetBg = dark ? 0xF2121212 : 0xF5F6F5F2;
        sheetInk = dark ? 0xFFF2F0EB : 0xFF1A1A1A;
        sheetInk2 = dark ? 0xFF9C9892 : 0xFF6B6863;
        sheetLine = dark ? 0xFF2A2826 : 0xFFE2E0DA;

        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);

        root = new FrameLayout(this);
        // a soft scrim top and bottom, so white text reads on any wallpaper
        GradientDrawable scrim = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0x66000000, 0x00000000, 0x00000000, 0x80000000});
        root.setBackground(scrim);
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            home.setPadding(dp(28) + ins.getSystemWindowInsetLeft(), dp(36) + ins.getSystemWindowInsetTop(),
                dp(28) + ins.getSystemWindowInsetRight(), dp(22) + ins.getSystemWindowInsetBottom());
            if (drawer != null) drawer.setPadding(ins.getSystemWindowInsetLeft(), ins.getSystemWindowInsetTop(),
                ins.getSystemWindowInsetRight(), ins.getSystemWindowInsetBottom());
            return ins;
        });

        buildHome();
        buildDrawer();
        setContentView(root);

        updater = new SelfUpdater(this, "six-v", (txt, need) -> { });
        loadApps();
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(pkgChanged, f);
    }

    private final BroadcastReceiver pkgChanged = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { loadApps(); }
    };

    @Override protected void onDestroy() { try { unregisterReceiver(pkgChanged); } catch (Exception ignored) { } super.onDestroy(); }

    @Override
    protected void onResume() {
        super.onResume();
        tick.run();
        renderNote();
        renderDock();
        if (updater != null) updater.check(false);
    }

    @Override protected void onPause() { super.onPause(); main.removeCallbacks(tick); }

    /** Home pressed while already home: close whatever is open. */
    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (SelfUpdater.ACTION.equals(i.getAction())) { updater.onStatus(i); return; }
        closeDrawer();
        stopNoteEdit(true);
    }

    @Override public void onBackPressed() { if (drawer.getVisibility() == View.VISIBLE) closeDrawer(); else stopNoteEdit(true); }

    /* ---------------- home ---------------- */

    private void buildHome() {
        home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        root.addView(home, new FrameLayout.LayoutParams(-1, -1));

        clock = shadowed(text(prefs.getInt("clockSize", 84), ink, clockFace()));
        clock.setLetterSpacing(-0.02f);
        clock.setIncludeFontPadding(false);
        clock.setOnClickListener(v -> { tick(v); open(new Intent(AlarmClock.ACTION_SHOW_ALARMS)); });
        home.addView(clock);
        date = shadowed(text(17, ink2, Typeface.create("sans-serif", Typeface.NORMAL)));
        date.setOnClickListener(v -> { tick(v); open(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR)); });
        home.addView(date);

        // one line you can write on
        note = shadowed(text(19, ink, Typeface.create("sans-serif-medium", Typeface.NORMAL)));
        note.setPadding(0, dp(26), 0, dp(6));
        note.setOnClickListener(v -> startNoteEdit());
        home.addView(note);
        noteEdit = new EditText(this);
        noteEdit.setTextColor(ink);
        noteEdit.setHintTextColor(0x99FFFFFF);
        noteEdit.setTextSize(19);
        noteEdit.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        noteEdit.setBackground(null);
        noteEdit.setPadding(0, dp(26), 0, dp(6));
        noteEdit.setHint("Was zählt heute?");
        noteEdit.setSingleLine(true);
        noteEdit.setImeOptions(EditorInfo.IME_ACTION_DONE);
        noteEdit.setOnEditorActionListener((v, id, e) -> { stopNoteEdit(true); return true; });
        noteEdit.setVisibility(View.GONE);
        home.addView(noteEdit);

        View space = new View(this);
        home.addView(space, new LinearLayout.LayoutParams(-1, 0, 1f));

        TextView hint = shadowed(text(11, 0x99FFFFFF, Typeface.create("sans-serif-medium", Typeface.NORMAL)));
        hint.setText("⌃  alle Apps");
        hint.setGravity(Gravity.CENTER);
        hint.setLetterSpacing(0.12f);
        hint.setOnClickListener(v -> openDrawer());
        home.addView(hint, new LinearLayout.LayoutParams(-1, -2));

        dock = new LinearLayout(this);
        dock.setPadding(dp(8), dp(12), dp(8), dp(12));
        GradientDrawable db = new GradientDrawable(); db.setColor(0x33FFFFFF); db.setCornerRadius(dp(28));
        dock.setBackground(db);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, -2); dl.topMargin = dp(10);
        home.addView(dock, dl);

        // gestures: up = apps, down = notifications, long-press = settings
        final GestureDetector g = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onFling(MotionEvent a, MotionEvent e, float vx, float vy) {
                if (Math.abs(vy) < Math.abs(vx)) return false;
                if (vy < -700) { openDrawer(); return true; }
                if (vy > 700) { expandNotifications(); return true; }
                return false;
            }
            @Override public void onLongPress(MotionEvent e) { home.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); showSettings(); }
        });
        home.setOnTouchListener((v, e) -> g.onTouchEvent(e));
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            Date d = new Date();
            clock.setText(new SimpleDateFormat("HH:mm", Locale.GERMAN).format(d));
            date.setText(new SimpleDateFormat("EEEE, d. MMMM", L.de() ? Locale.GERMAN : Locale.ENGLISH).format(d));
            long now = System.currentTimeMillis();
            main.postDelayed(this, 60_000 - now % 60_000 + 50);
        }
    };

    private void renderNote() {
        String n = prefs.getString("note", "");
        note.setText(n.isEmpty() ? "Tippen, um etwas zu notieren" : n);
        note.setAlpha(n.isEmpty() ? 0.55f : 1f);
    }

    private void startNoteEdit() {
        note.setVisibility(View.GONE);
        noteEdit.setVisibility(View.VISIBLE);
        noteEdit.setText(prefs.getString("note", ""));
        noteEdit.setSelection(noteEdit.getText().length());
        noteEdit.requestFocus();
        showKeys(noteEdit);
    }

    private void stopNoteEdit(boolean save) {
        if (noteEdit.getVisibility() != View.VISIBLE) return;
        if (save) prefs.edit().putString("note", noteEdit.getText().toString().trim()).apply();
        hideKeys(noteEdit);
        noteEdit.setVisibility(View.GONE);
        note.setVisibility(View.VISIBLE);
        renderNote();
    }

    /* ---------------- dock ---------------- */

    private void renderDock() {
        dock.removeAllViews();
        for (int i = 0; i < 4; i++) {
            final int slot = i;
            String key = prefs.getString("dock" + i, "");
            App a = find(key);
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            ImageView iv = new ImageView(this);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(52), dp(52));
            cell.addView(iv, il);
            TextView t = text(11, ink, Typeface.create("sans-serif-medium", Typeface.NORMAL));
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(2), dp(4), dp(2), 0);
            cell.addView(t, new LinearLayout.LayoutParams(-1, -2));
            if (a != null) {
                iv.setImageDrawable(icon(a));
                t.setText(a.label);
                cell.setOnClickListener(v -> { tick(v); launch(a); });
            } else {
                GradientDrawable ph = new GradientDrawable(); ph.setShape(GradientDrawable.OVAL); ph.setStroke(dp(1.5f), 0x88FFFFFF);
                iv.setBackground(ph);
                t.setText("+");
                cell.setOnClickListener(v -> { tick(v); pickFor(slot); });
            }
            cell.setOnLongClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); pickFor(slot); return true; });
            dock.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
        }
    }

    private void pickFor(int slot) {
        pickSlot = slot;
        openDrawer();
        Toast.makeText(this, "App für das Dock wählen", Toast.LENGTH_SHORT).show();
    }

    /* ---------------- drawer ---------------- */

    private void buildDrawer() {
        drawer = new FrameLayout(this);
        drawer.setBackgroundColor(sheetBg);
        drawer.setVisibility(View.GONE);
        drawer.setClickable(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(14), dp(18), 0);
        drawer.addView(col, new FrameLayout.LayoutParams(-1, -1));

        search = new EditText(this);
        search.setHint("Suchen");
        search.setTextColor(sheetInk);
        search.setHintTextColor(sheetInk2);
        search.setTextSize(20);
        search.setSingleLine(true);
        search.setImeOptions(EditorInfo.IME_ACTION_GO);
        search.setPadding(dp(18), dp(14), dp(18), dp(14));
        GradientDrawable sb = new GradientDrawable(); sb.setColor(dark ? 0xFF1E1D1B : 0xFFFFFFFF); sb.setCornerRadius(dp(26)); sb.setStroke(dp(1), sheetLine);
        search.setBackground(sb);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { renderList(); }
            @Override public void afterTextChanged(Editable e) { }
        });
        search.setOnEditorActionListener((v, id, e) -> {          // Enter = the first match
            List<App> m = matches();
            if (!m.isEmpty()) choose(m.get(0));
            return true;
        });
        col.addView(search, new LinearLayout.LayoutParams(-1, -2));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(8), 0, dp(40));
        sv.addView(list);
        // pull down at the top of the list closes the drawer
        final float[] y0 = {0};
        sv.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) y0[0] = sv.getScrollY() == 0 ? e.getRawY() : -1;
            if (e.getActionMasked() == MotionEvent.ACTION_UP && y0[0] >= 0 && e.getRawY() - y0[0] > dp(120)) { closeDrawer(); return true; }
            return false;
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, 0, 1f); sl.topMargin = dp(6);
        col.addView(sv, sl);
        root.addView(drawer, new FrameLayout.LayoutParams(-1, -1));
    }

    private void openDrawer() {
        stopNoteEdit(true);
        if (drawer.getVisibility() == View.VISIBLE) return;
        search.setText("");
        renderList();
        drawer.setVisibility(View.VISIBLE);
        drawer.setAlpha(0f);
        drawer.setTranslationY(dp(60));
        drawer.animate().alpha(1f).translationY(0).setDuration(170).start();
        search.requestFocus();
        showKeys(search);
    }

    private void closeDrawer() {
        if (drawer.getVisibility() != View.VISIBLE) return;
        hideKeys(search);
        pickSlot = -1;
        drawer.animate().alpha(0f).translationY(dp(40)).setDuration(140).withEndAction(() -> drawer.setVisibility(View.GONE)).start();
    }

    private List<App> matches() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<App> out = new ArrayList<>();
        if (q.isEmpty()) { out.addAll(apps); return out; }
        for (App a : apps) if (a.label.toLowerCase(Locale.ROOT).startsWith(q)) out.add(a);       // starts-with first
        for (App a : apps) { String l = a.label.toLowerCase(Locale.ROOT); if (!l.startsWith(q) && l.contains(q)) out.add(a); }
        return out;
    }

    private void renderList() {
        list.removeAllViews();
        String q = search.getText().toString().trim();
        if (q.isEmpty() && pickSlot < 0) {
            List<App> top = mostUsed(5);
            if (!top.isEmpty()) {
                list.addView(label("ZULETZT OFT"));
                LinearLayout row = new LinearLayout(this);
                for (App a : top) row.addView(tile(a), new LinearLayout.LayoutParams(0, -2, 1f));
                list.addView(row);
                list.addView(label("ALLE APPS"));
            }
        }
        List<App> m = matches();
        for (App a : m) list.addView(row(a));
        if (m.isEmpty()) {
            TextView none = text(15, sheetInk2, Typeface.DEFAULT);
            none.setText("Keine App gefunden. Enter = im Web suchen");
            none.setPadding(dp(8), dp(18), 0, 0);
            list.addView(none);
            search.setOnEditorActionListener((v, id, e) -> {
                String s = search.getText().toString().trim();
                if (s.isEmpty()) return true;
                open(new Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, s));
                closeDrawer();
                return true;
            });
        } else {
            search.setOnEditorActionListener((v, id, e) -> { List<App> mm = matches(); if (!mm.isEmpty()) choose(mm.get(0)); return true; });
        }
    }

    private TextView label(String s) {
        TextView t = text(11, sheetInk2, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setText(s);
        t.setLetterSpacing(0.16f);
        t.setPadding(dp(8), dp(16), 0, dp(6));
        return t;
    }

    private View tile(App a) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setPadding(0, dp(6), 0, dp(6));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(icon(a));
        c.addView(iv, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView t = text(11, sheetInk, Typeface.DEFAULT);
        t.setText(a.label); t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END); t.setGravity(Gravity.CENTER);
        t.setPadding(dp(2), dp(4), dp(2), 0);
        c.addView(t, new LinearLayout.LayoutParams(-1, -2));
        c.setOnClickListener(v -> { tick(v); choose(a); });
        c.setOnLongClickListener(v -> { actions(a, c); return true; });
        return c;
    }

    private View row(App a) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(8), dp(9), dp(8), dp(9));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(icon(a));
        line.addView(iv, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView t = text(17, sheetInk, Typeface.DEFAULT);
        t.setText(a.label);
        t.setPadding(dp(16), 0, 0, 0);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        line.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(line);
        line.setOnClickListener(v -> { tick(v); choose(a); });
        line.setOnLongClickListener(v -> { actions(a, r); return true; });
        return r;
    }

    /** Long-press: three plain actions right under the app (no dialog). */
    private void actions(App a, LinearLayout host) {
        host.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        if (host.getTag() != null) { host.removeView((View) host.getTag()); host.setTag(null); return; }
        LinearLayout acts = new LinearLayout(this);
        acts.setPadding(dp(8), 0, dp(8), dp(10));
        String[][] labels = {{"Ins Dock", "dock"}, {"App-Info", "info"}, {"Löschen", "del"}};
        for (String[] l : labels) {
            TextView b = pill(l[0]);
            b.setOnClickListener(v -> {
                tick(v);
                if (l[1].equals("dock")) {
                    int free = 0;
                    for (int i = 0; i < 4; i++) if (prefs.getString("dock" + i, "").isEmpty()) { free = i; break; }
                    prefs.edit().putString("dock" + free, a.key()).apply();
                    renderDock();
                    Toast.makeText(this, a.label + " ist jetzt im Dock", Toast.LENGTH_SHORT).show();
                } else if (l[1].equals("info")) {
                    open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg)));
                } else {
                    open(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg)));
                }
                host.removeView(acts); host.setTag(null);
            });
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, -2, 1f); bl.rightMargin = dp(6);
            acts.addView(b, bl);
        }
        host.addView(acts);
        host.setTag(acts);
    }

    private void choose(App a) {
        if (pickSlot >= 0) {
            prefs.edit().putString("dock" + pickSlot, a.key()).apply();
            pickSlot = -1;
            renderDock();
            closeDrawer();
            return;
        }
        launch(a);
    }

    /* ---------------- settings (long-press on empty space) ---------------- */

    private void showSettings() {
        final FrameLayout s = new FrameLayout(this);
        s.setBackgroundColor(0x66000000);
        s.setClickable(true);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(22), dp(22), dp(22), dp(30));
        GradientDrawable cb = new GradientDrawable(); cb.setColor(sheetBg | 0xFF000000); cb.setCornerRadii(new float[]{dp(24), dp(24), dp(24), dp(24), 0, 0, 0, 0});
        c.setBackground(cb);
        c.setClickable(true);
        Runnable close = () -> root.removeView(s);
        s.setOnClickListener(v -> close.run());

        TextView h = text(22, sheetInk, Typeface.create("sans-serif-black", Typeface.NORMAL));
        h.setText("Launcher 6");
        c.addView(h);

        c.addView(label("UHR"));
        LinearLayout faces = new LinearLayout(this);
        String[][] fs = {{"Dünn", "thin"}, {"Serif", "serif"}, {"Mono", "mono"}, {"Fett", "bold"}};
        for (String[] f : fs) {
            TextView b = pill(f[0]);
            if (f[1].equals(prefs.getString("face", "thin"))) b.setTextColor(accent);
            b.setOnClickListener(v -> { prefs.edit().putString("face", f[1]).apply(); recreate(); });
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, -2, 1f); bl.rightMargin = dp(6);
            faces.addView(b, bl);
        }
        c.addView(faces);
        LinearLayout sizes = new LinearLayout(this);
        int[] sz = {64, 84, 108};
        String[] szl = {"Klein", "Mittel", "Gross"};
        for (int i = 0; i < 3; i++) {
            final int v0 = sz[i];
            TextView b = pill(szl[i]);
            if (prefs.getInt("clockSize", 84) == v0) b.setTextColor(accent);
            b.setOnClickListener(v -> { prefs.edit().putInt("clockSize", v0).apply(); recreate(); });
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, -2, 1f); bl.rightMargin = dp(6); bl.topMargin = dp(8);
            sizes.addView(b, bl);
        }
        c.addView(sizes);

        c.addView(label("MEHR"));
        c.addView(link("Hintergrundbild ändern", () -> open(new Intent(Intent.ACTION_SET_WALLPAPER))));
        c.addView(link("Als Startbildschirm festlegen", () -> open(new Intent(Settings.ACTION_HOME_SETTINGS))));
        c.addView(link("Nach Updates suchen", () -> { if (updater != null) { updater.check(true); Toast.makeText(this, "Suche Updates …", Toast.LENGTH_SHORT).show(); } }));
        c.addView(link("Dock leeren", () -> { SharedPreferences.Editor e = prefs.edit(); for (int i = 0; i < 4; i++) e.remove("dock" + i); e.apply(); renderDock(); }));

        s.addView(c, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        root.addView(s, new FrameLayout.LayoutParams(-1, -1));
        c.setTranslationY(dp(300));
        c.animate().translationY(0).setDuration(180).start();
    }

    private TextView link(String s, Runnable r) {
        TextView t = text(17, sheetInk, Typeface.DEFAULT);
        t.setText(s);
        t.setPadding(dp(2), dp(13), dp(2), dp(13));
        t.setOnClickListener(v -> { tick(v); r.run(); });
        return t;
    }

    /* ---------------- apps ---------------- */

    private void loadApps() {
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            List<ResolveInfo> ris = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
            List<App> out = new ArrayList<>();
            for (ResolveInfo ri : ris) {
                if (ri.activityInfo == null || getPackageName().equals(ri.activityInfo.packageName)) continue;
                out.add(new App(String.valueOf(ri.loadLabel(pm)), ri.activityInfo.packageName, ri.activityInfo.name));
            }
            final Collator col = Collator.getInstance(Locale.GERMAN);
            Collections.sort(out, (x, y) -> col.compare(x.label, y.label));
            main.post(() -> {
                apps.clear(); apps.addAll(out);
                renderDock();
                if (drawer.getVisibility() == View.VISIBLE) renderList();
            });
        }, "six-apps").start();
    }

    private App find(String key) {
        if (key == null || key.isEmpty()) return null;
        for (App a : apps) if (a.key().equals(key)) return a;
        return null;
    }

    private Drawable icon(App a) {
        Drawable d = icons.get(a.key());
        if (d == null) {
            try { d = getPackageManager().getActivityIcon(new ComponentName(a.pkg, a.cls)); }
            catch (Exception e) { d = getPackageManager().getDefaultActivityIcon(); }
            icons.put(a.key(), d);
        }
        return d;
    }

    private List<App> mostUsed(int n) {
        List<App> out = new ArrayList<>(apps);
        Collections.sort(out, (x, y) -> Integer.compare(prefs.getInt("n_" + y.key(), 0), prefs.getInt("n_" + x.key(), 0)));
        List<App> top = new ArrayList<>();
        for (App a : out) { if (top.size() >= n || prefs.getInt("n_" + a.key(), 0) == 0) break; top.add(a); }
        return top;
    }

    private void launch(App a) {
        prefs.edit().putInt("n_" + a.key(), prefs.getInt("n_" + a.key(), 0) + 1).apply();
        try {
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(a.pkg, a.cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            main.postDelayed(this::closeDrawer, 250);
        } catch (Exception e) {
            Toast.makeText(this, "Konnte die App nicht öffnen.", Toast.LENGTH_SHORT).show();
        }
    }

    private void open(Intent i) {
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { Toast.makeText(this, "Nicht verfügbar.", Toast.LENGTH_SHORT).show(); }
    }

    @SuppressWarnings({"WrongConstant", "JavaReflectionMemberAccess"})
    private void expandNotifications() {
        try {
            Object sb = getSystemService("statusbar");
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sb);
        } catch (Exception ignored) { }
    }

    /* ---------------- helpers ---------------- */

    private Typeface clockFace() {
        switch (prefs.getString("face", "thin")) {
            case "serif": return Typeface.create("serif", Typeface.NORMAL);
            case "mono": return Typeface.create("monospace", Typeface.NORMAL);
            case "bold": return Typeface.create("sans-serif-black", Typeface.NORMAL);
            default: return Typeface.create("sans-serif-thin", Typeface.NORMAL);
        }
    }

    private TextView shadowed(TextView t) { t.setShadowLayer(dp(6), 0, dp(1), 0x66000000); return t; }

    private TextView text(float sp, int colour, Typeface tf) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setTypeface(tf);
        return t;
    }

    private TextView pill(String s) {
        TextView t = text(14, sheetInk, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(dp(8), dp(11), dp(8), dp(11));
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(20)); g.setStroke(dp(1), sheetLine); g.setColor(dark ? 0xFF1E1D1B : 0xFFFFFFFF);
        t.setBackground(g);
        return t;
    }

    private void showKeys(View v) {
        v.postDelayed(() -> {
            InputMethodManager im = getSystemService(InputMethodManager.class);
            if (im != null) im.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT);
        }, 120);
    }

    private void hideKeys(View v) {
        InputMethodManager im = getSystemService(InputMethodManager.class);
        if (im != null) im.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    private static void tick(View v) { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
