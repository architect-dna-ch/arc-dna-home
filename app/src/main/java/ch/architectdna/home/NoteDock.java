package ch.architectdna.home;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * ✎ Quick notes from any app: a bronze tab on the screen edge (like the ARC Play dock). Tap or swipe it
 * inward and a writing pad slides out; write, then send it to the whiteboard (→ BOARD) or just close —
 * the note stays until you clear it. Drag the tab up and down; hold it to flip to the other edge.
 */
final class NoteDock {
    private NoteDock() { }

    static final String ACTION_QUICK = "ch.architectdna.home.QUICK_NOTE";
    static final String FILE = "quicknote.json", SEND = "quicknote_send.json";
    private static final int BRONZE = 0xFFB0793F;

    private static WindowManager wm;
    private static WindowManager.LayoutParams lp;
    private static SharedPreferences prefs;
    private static FrameLayout root;
    private static TextView tab;
    private static LinearLayout panel;
    private static Pad pad;
    private static boolean open, left, hidden;
    private static float density = 2f;
    private static int screenW, screenH;
    private static Context app;

    static boolean on(Context c) {
        return c.getSharedPreferences("home", Context.MODE_PRIVATE).getBoolean("noteDock", true)
            && (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c));
    }

    /** Show the tab (if allowed). Safe to call often. */
    static void show(Context c) {
        if (hidden || !on(c)) return;
        app = c.getApplicationContext();
        if (wm == null) wm = app.getSystemService(WindowManager.class);
        DisplayMetrics m = app.getResources().getDisplayMetrics();
        density = m.density;
        screenW = m.widthPixels;
        screenH = m.heightPixels;
        prefs = app.getSharedPreferences("home", Context.MODE_PRIVATE);
        left = "L".equals(prefs.getString("noteDockSide", "R"));
        if (root == null) build(app);
        if (root.getParent() != null) return;
        lp = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | (left ? Gravity.START : Gravity.END);
        lp.y = prefs.getInt("noteDockY", (int) (screenH * 0.22f));
        collapseViews();
        try { wm.addView(root, lp); } catch (RuntimeException ignored) { }
        exclude();
    }

    static void hide() {
        if (root != null && root.getParent() != null) try { wm.removeView(root); } catch (RuntimeException ignored) { }
    }

    private static float px(float d) { return d * density; }

    private static void exclude() {
        if (Build.VERSION.SDK_INT < 29 || root == null) return;
        root.post(() -> {
            try {
                List<android.graphics.Rect> r = new ArrayList<>();
                r.add(new android.graphics.Rect(0, 0, root.getWidth(), root.getHeight()));
                root.setSystemGestureExclusionRects(r);
            } catch (Exception ignored) { }
        });
    }

    private static void build(Context c) {
        root = new FrameLayout(c);
        tab = new TextView(c);
        tab.setText("✎");
        tab.setTextColor(0xFFFFFFFF);
        tab.setTextSize(15);
        tab.setGravity(Gravity.CENTER);
        tab.setElevation(px(8));
        GradientDrawable tb = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFFD39A5C, BRONZE, 0xFF7C5228});
        tab.setBackground(tb);
        tab.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY, startY;
            boolean moved;
            final Runnable flip = () -> {
                left = !left;
                prefs.edit().putString("noteDockSide", left ? "L" : "R").apply();
                hide();
                show(app);
            };
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX(); downY = e.getRawY(); startY = lp.y; moved = false;
                        v.postDelayed(flip, 650);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        if (Math.abs(dx) > px(24) && Math.abs(dx) > Math.abs(dy) && (left ? dx > 0 : dx < 0)) {
                            v.removeCallbacks(flip);
                            expand();                                        // swiped inward
                            return true;
                        }
                        if (Math.abs(dy) > px(8)) {
                            moved = true;
                            v.removeCallbacks(flip);
                            lp.y = (int) Math.max(px(8), Math.min(screenH - px(120), startY + dy));
                            try { wm.updateViewLayout(root, lp); } catch (RuntimeException ignored) { }
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        v.removeCallbacks(flip);
                        if (moved) { prefs.edit().putInt("noteDockY", lp.y).apply(); exclude(); }
                        else if (!open) expand();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        v.removeCallbacks(flip);
                        return true;
                }
                return false;
            }
        });
        root.addView(tab, new FrameLayout.LayoutParams((int) px(26), (int) px(84)));

        panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable pb = new GradientDrawable();
        pb.setColor(0xFFFFFFFF);
        pb.setStroke((int) px(2), BRONZE);
        pb.setCornerRadius(px(18));
        panel.setBackground(pb);
        panel.setElevation(px(12));
        panel.setPadding((int) px(8), (int) px(6), (int) px(8), (int) px(8));
        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = new TextView(c);
        name.setText(L.t("✎ NOTIZ"));
        name.setTypeface(android.graphics.Typeface.MONOSPACE);
        name.setTextColor(BRONZE);
        name.setTextSize(12);
        name.setPadding((int) px(6), 0, (int) px(6), 0);
        head.addView(name);
        pad = new Pad(c);
        for (int col : new int[]{0xFF1A1A1A, 0xFFB5271E, 0xFF3C8DFF, 0xFF2BBF6A, 0xFFA77BFF, 0xFFF29A1F}) {
            View d = new View(c);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(col);
            d.setBackground(g);
            d.setOnClickListener(v -> pad.colour = col);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams((int) px(24), (int) px(24));
            dl.setMargins((int) px(3), 0, (int) px(3), 0);
            head.addView(d, dl);
        }
        head.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));
        head.addView(btn(c, "↶", v -> pad.undo()));
        head.addView(btn(c, "🗑", v -> pad.clear()));
        head.addView(btn(c, L.t("→ BOARD"), v -> toBoard()));
        head.addView(btn(c, "✕", v -> collapse()));
        panel.addView(head);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, 0, 1f);
        pl.setMargins(0, (int) px(6), 0, 0);
        panel.addView(pad, pl);
        root.addView(panel, new FrameLayout.LayoutParams(-1, -1));
        pad.load();
    }

    private static TextView btn(Context c, String s, View.OnClickListener l) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(0xFF7C5228);
        t.setTextSize(13);
        t.setTypeface(android.graphics.Typeface.MONOSPACE);
        t.setPadding((int) px(9), (int) px(8), (int) px(9), (int) px(8));
        t.setOnClickListener(l);
        return t;
    }

    private static void collapseViews() {
        open = false;
        panel.setVisibility(View.GONE);
        tab.setVisibility(View.VISIBLE);
        lp.width = WindowManager.LayoutParams.WRAP_CONTENT;
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
    }

    private static void expand() {
        if (open || root == null) return;
        open = true;
        tab.setVisibility(View.GONE);
        panel.setVisibility(View.VISIBLE);
        lp.width = (int) Math.min(screenW * 0.5f, px(560));
        lp.height = (int) (screenH * 0.62f);
        lp.y = (int) Math.max(px(24), Math.min(lp.y, screenH - lp.height - px(24)));
        try { wm.updateViewLayout(root, lp); } catch (RuntimeException ignored) { }
        panel.setTranslationX(left ? -lp.width : lp.width);
        panel.animate().translationX(0).setDuration(180).start();
        exclude();
    }

    private static void collapse() {
        if (!open) return;
        pad.save();
        collapseViews();
        lp.y = prefs.getInt("noteDockY", (int) (screenH * 0.22f));
        try { wm.updateViewLayout(root, lp); } catch (RuntimeException ignored) { }
        exclude();
    }

    /** Hand the note to the whiteboard (it lands in the middle of the board you have open) and start fresh. */
    private static void toBoard() {
        if (pad.lines.isEmpty()) { collapse(); return; }
        pad.save();
        try { java.nio.file.Files.copy(new File(app.getFilesDir(), FILE).toPath(), new File(app.getFilesDir(), SEND).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
        catch (Exception e) { return; }
        Intent i = new Intent(app, BoardActivity.class).setAction(ACTION_QUICK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { app.startActivity(i); }
        catch (RuntimeException e) { Toast.makeText(app, String.valueOf(e.getMessage()), Toast.LENGTH_SHORT).show(); return; }
        pad.lines.clear();
        pad.invalidate();
        collapse();
    }

    /** The writing pad: plain ink lines, saved as JSON (colour, width, x/y/pressure points). */
    static final class Pad extends View {
        static final class Line { int colour; float width; float[] pts = new float[60]; int n; }
        final List<Line> lines = new ArrayList<>();
        int colour = 0xFF1A1A1A;
        private Line cur;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Pad(Context c) {
            super(c);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        void undo() { if (!lines.isEmpty()) { lines.remove(lines.size() - 1); invalidate(); save(); } }
        void clear() { lines.clear(); invalidate(); save(); }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (e.getPointerCount() > 1) { cur = null; invalidate(); return true; }
            if (a == MotionEvent.ACTION_DOWN) {
                cur = new Line();
                cur.colour = colour;
                cur.width = 2.6f * getResources().getDisplayMetrics().density;
            }
            if (cur == null) return true;
            for (int h = 0; h < e.getHistorySize(); h++) add(e.getHistoricalX(h), e.getHistoricalY(h), e.getHistoricalPressure(h), e);
            add(e.getX(), e.getY(), e.getPressure(), e);
            if (a == MotionEvent.ACTION_UP) {
                if (cur.n >= 3) lines.add(cur);
                cur = null;
                save();
            }
            invalidate();
            return true;
        }

        private void add(float x, float y, float pr, MotionEvent e) {
            if (cur.n + 3 > cur.pts.length) cur.pts = java.util.Arrays.copyOf(cur.pts, cur.pts.length * 2);
            boolean stylus = e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS;
            cur.pts[cur.n++] = x;
            cur.pts[cur.n++] = y;
            cur.pts[cur.n++] = stylus ? Math.max(0.05f, Math.min(1f, pr)) : 0.5f;
        }

        @Override protected void onDraw(Canvas c) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x14B0793F);
            float g = 24 * getResources().getDisplayMetrics().density;
            for (float y = g; y < getHeight(); y += g) for (float x = g; x < getWidth(); x += g) c.drawCircle(x, y, 1.6f, p);
            p.setStyle(Paint.Style.STROKE);
            for (Line l : lines) draw(c, l);
            if (cur != null) draw(c, cur);
        }

        private void draw(Canvas c, Line l) {
            p.setColor(l.colour);
            p.setStrokeWidth(l.width);
            path.reset();
            for (int k = 0; k + 1 < l.n; k += 3) { if (k == 0) path.moveTo(l.pts[0], l.pts[1]); else path.lineTo(l.pts[k], l.pts[k + 1]); }
            c.drawPath(path, p);
        }

        void save() {
            try {
                JSONArray a = new JSONArray();
                for (Line l : lines) {
                    JSONObject o = new JSONObject();
                    o.put("c", l.colour);
                    o.put("w", l.width);
                    JSONArray pts = new JSONArray();
                    for (int k = 0; k < l.n; k++) pts.put(Math.round(l.pts[k] * 100) / 100.0);
                    o.put("p", pts);
                    a.put(o);
                }
                JSONObject doc = new JSONObject();
                doc.put("w", getWidth());
                doc.put("h", getHeight());
                doc.put("lines", a);
                try (java.io.FileOutputStream f = new java.io.FileOutputStream(new File(getContext().getFilesDir(), FILE))) {
                    f.write(doc.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
            } catch (Exception ignored) { }
        }

        void load() {
            JSONObject doc = read(getContext());
            if (doc == null) return;
            JSONArray a = doc.optJSONArray("lines");
            if (a == null) return;
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                Line l = new Line();
                l.colour = o.optInt("c", 0xFF1A1A1A);
                l.width = (float) o.optDouble("w", 5);
                JSONArray pts = o.optJSONArray("p");
                if (pts == null) continue;
                l.pts = new float[Math.max(3, pts.length())];
                for (int k = 0; k < pts.length(); k++) l.pts[k] = (float) pts.optDouble(k);
                l.n = pts.length();
                lines.add(l);
            }
        }
    }

    static JSONObject read(Context c) { return read(c, FILE); }

    static JSONObject read(Context c, String name) {
        try {
            File f = new File(c.getFilesDir(), name);
            if (!f.exists()) return null;
            byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
            return new JSONObject(new String(b, java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }
}
