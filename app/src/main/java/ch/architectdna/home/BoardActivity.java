package ch.architectdna.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.os.SystemClock;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Whiteboard, native: draw with a finger or stylus (pressure makes the line thicker), two fingers
 * move and zoom the endless board. Colours from the ARC-DNA palette, a few widths, eraser, undo /
 * redo. Every board is saved on the device and gets a pseudo doctor title ("Dr. Overloaded",
 * renamable by tapping it). Share sends the board as a picture.
 */
public class BoardActivity extends Activity {

    static final String[] TITLES = {"Dr. Overloaded", L.t("Dr. Überladen"), "Prof. Chaos", L.t("Dr. Kritzel"), "Dr. Deadline",
        "Prof. Brainstorm", L.t("Dr. Kaffee"), L.t("Dr. Später"), L.t("Prof. Pfeil"), L.t("Dr. Zuviel"), "Dr. Tabula Rasa", "Prof. Plan B",
        L.t("Dr. Mindmap"), L.t("Dr. Gekritzel"), L.t("Prof. Eigentlich"), "Dr. Multitask", L.t("Dr. Notfall"), L.t("Prof. Skizze")};

    private SharedPreferences prefs;
    private boolean night;
    private int bg, card, line, ink, ink2, ink3, rust;
    private int[] colours;
    private Board board;
    private TextView title;
    private String boardId;
    private final List<View> colourDots = new ArrayList<>(), widthChips = new ArrayList<>();
    private TextView eraserChip, snapChip, lassoChip, markerChip;
    /** 🖍 MARKER: a see-through, wide highlighter in the chosen colour (black/ink → yellow). */
    private boolean marker;

    /* ---------- strokes ---------- */

    static final class Stroke {
        int colour;
        float width;
        boolean eraser;
        /** A picture instead of a line: file in board_img/, pts = x, y, width, height on the board. */
        String image;
        float[] pts = new float[64];     // x, y, pressure …
        int n;

        void add(float x, float y, float p) {
            if (n + 3 > pts.length) pts = java.util.Arrays.copyOf(pts, pts.length * 2);
            pts[n++] = x;
            pts[n++] = y;
            pts[n++] = p;
        }
    }

    private final List<Stroke> strokes = new ArrayList<>(), redo = new ArrayList<>();
    private int colour;
    private float width = 4;
    private boolean eraser;
    private boolean snap;        // GLATT: clean up rough circles, lines and boxes when the pen lifts

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, R.anim.app_slide_up, R.anim.home_hold);
        else overridePendingTransition(R.anim.app_slide_up, R.anim.home_hold);
        prefs = getSharedPreferences("board", MODE_PRIVATE);
        night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        bg = night ? 0xFF121211 : 0xFFFAFAF8;
        card = night ? 0xFF1C1C1A : 0xFFFFFFFF;
        line = night ? 0xFF2C2C2A : 0xFFE0E0D8;
        ink = night ? 0xFFEDEDE8 : 0xFF1A1A1A;
        ink2 = night ? 0xFFA5A5A0 : 0xFF5A5A58;
        ink3 = night ? 0xFF6F6E69 : 0xFF9A9A98;
        rust = night ? 0xFFD9472F : 0xFFB5271E;
        if (!night && softNow()) {
            // 🌙 SANFT: a warm, dimmed paper for late learning – still light, just not glaring
            bg = 0xFFD8D0BF;
            card = 0xFFE3DCCC;
            line = 0xFFC2B8A3;
            ink3 = 0xFF8A8270;
        }
        colours = new int[]{ink, rust, 0xFFFFC400, 0xFF2BBF6A, 0xFF3C8DFF, 0xFFA77BFF, 0xFFF29A1F};
        colour = ink;
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(bg);
        board = new Board();
        root.addView(board, new FrameLayout.LayoutParams(-1, -1));
        pageMarks = new PageMarks();
        root.addView(pageMarks, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout ui = new LinearLayout(this);
        ui.setOrientation(LinearLayout.VERTICAL);
        guide = new Guide();
        root.addView(guide, new FrameLayout.LayoutParams(-1, -1));
        mischief = new Mischief();
        root.addView(mischief, new FrameLayout.LayoutParams(-1, -1));
        snake = new SnakeHunt(this, new SnakeHunt.Host() {
            @Override public List<float[]> walls() { return inkOnScreen(); }
            @Override public void ended(int caught, int best) { board.post(() -> snakeOver(caught, best)); }
        });
        root.addView(snake, new FrameLayout.LayoutParams(-1, -1));
        geo = new DrawTools(this, paperCell()[0] / 5f, ink, BRONZE);          // 📏 📐 🧭 lying on the board
        root.addView(geo, new FrameLayout.LayoutParams(-1, -1));
        // drag text from the app beside the board (split screen) straight onto it
        board.setOnDragListener((v, ev) -> {
            switch (ev.getAction()) {
                case android.view.DragEvent.ACTION_DRAG_STARTED:
                    return ev.getClipDescription() != null && (ev.getClipDescription().hasMimeType("text/*")
                        || ev.getClipDescription().hasMimeType(android.content.ClipDescription.MIMETYPE_TEXT_PLAIN));
                case android.view.DragEvent.ACTION_DROP: {
                    android.content.ClipData cd = ev.getClipData();
                    if (cd == null || cd.getItemCount() == 0) return false;
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < cd.getItemCount(); i++) {
                        CharSequence t = cd.getItemAt(i).coerceToText(this);
                        if (t != null) sb.append(i > 0 ? "\n" : "").append(t);
                    }
                    placeText(sb.toString(), ev.getX(), ev.getY());
                    return true;
                }
                default: return true;
            }
        });
        battleRoot = root;
        root.addView(ui, new FrameLayout.LayoutParams(-1, -1));

        // Top: label, the board's doctor title (tap = rename), boards, share.
        // A sticky header band so the chips sit on their own strip, not directly on the photo underneath.
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(16), dp(12), dp(10), dp(10));
        GradientDrawable topBand = new GradientDrawable();
        topBand.setColor((0xF2 << 24) | (bg & 0xFFFFFF));   // near-opaque board colour: content reads below, not through
        topBand.setStroke(dp(1), (0x30 << 24) | (0x000000));
        top.setBackground(topBand);
        top.setElevation(dp(4));
        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        LinearLayout labelRow = new LinearLayout(this);
        labelRow.setGravity(Gravity.CENTER_VERTICAL);
        View dash = new View(this);
        dash.setBackgroundColor(rust);
        labelRow.addView(dash, new LinearLayout.LayoutParams(dp(22), dp(2)));
        TextView label = mono(10, ink3);
        label.setText("WHITEBOARD");
        label.setLetterSpacing(0.24f);
        label.setPadding(dp(10), 0, 0, 0);
        labelRow.addView(label);
        heading.addView(labelRow);
        title = new TextView(this);
        title.setTextColor(ink);
        title.setTextSize(24);
        title.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
        title.setLetterSpacing(-0.03f);
        title.setOnClickListener(v -> rename());
        heading.addView(title);
        // Chips on their own sideways-scrolling row; narrow (portrait) screens put the title above them.
        boolean wideTop = getResources().getConfiguration().screenWidthDp >= 960;
        LinearLayout chips = new LinearLayout(this);
        chips.setGravity((wideTop ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL);
        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.setFillViewport(true);
        chipScroll.addView(chips, new FrameLayout.LayoutParams(-2, -2));
        if (wideTop) {
            top.addView(heading, new LinearLayout.LayoutParams(-2, -2));
            top.addView(chipScroll, new LinearLayout.LayoutParams(0, -2, 1f));
        } else {
            // split screen / narrow: one slim row – short title, chips scroll beside it
            labelRow.setVisibility(View.GONE);
            title.setTextSize(17);
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            title.setMaxWidth(dp(130));
            top.setPadding(dp(12), dp(6), dp(6), dp(6));
            top.addView(heading, new LinearLayout.LayoutParams(-2, -2));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -2, 1f);
            cl.setMargins(dp(8), 0, 0, 0);
            top.addView(chipScroll, cl);
        }
        // grouped by what they do: board · insert · learn · view · play
        group(chips, "BOARD", true);
        chips.addView(chip("BOARDS", v -> showBoards()));
        chips.addView(chip(L.t("+ NEU"), v -> newBoard()));
        chips.addView(chip(L.t("TEILEN"), v -> share()));
        group(chips, L.t("EINFÜGEN"), false);
        View camChip = chip(L.t("📷 SCAN"), v -> startActivityForResult(new Intent(this, ScanActivity.class), SCAN_FULL));
        camChip.setOnLongClickListener(v -> {                                 // hold: Google's edge-crop scanner or the live camera bubble
            new AlertDialog.Builder(this).setItems(new String[]{L.t("📄 Google-Scanner (Ränder zuschneiden)"), L.t("🫧 Live-Kamera-Blase")},
                (d, w) -> { if (w == 0) scanDoc(); else toggleCam(); }).show();
            return true;
        });
        chips.addView(camChip);
        chips.addView(chip(L.t("+ BILD"), v -> pickImage()));
        chips.addView(chip(L.t("+ PDF"), v -> pickPdf()));
        chips.addView(chip(L.t("📄 WORD"), v -> pickDoc()));
        chips.addView(chip(L.t("😀 STICKER"), v -> stickerToggle()));
        chips.addView(chip(L.t("✚ VORLAGE"), v -> templateMenu()));
        chips.addView(chip(L.t("📋 TEXT"), v -> pasteDialog()));
        group(chips, L.t("LERNEN"), false);
        chips.addView(chip(L.t("✨ KI"), v -> aiMenu()));
        chips.addView(chip(L.t("✳ CLAUDE"), v -> share("com.anthropic.claude")));
        abrufChip = chip(L.t("🧠 ABRUF"), v -> abrufBounce());
        abrufChip.setOnLongClickListener(v -> { if (abrufBefore != null) { abrufBefore = null; abrufChip.setText(L.t("🧠 ABRUF")); flyTo(backTx, backTy); } return true; });
        chips.addView(abrufChip);
        chips.addView(chip(L.t("✏ LERNEN"), v -> pickGuide()));
        chips.addView(chip(L.t("🗺 ÜBERSICHT"), v -> tourToggle()));
        chips.addView(chip(L.t("🧮 RECHNER"), v -> calcToggle()));
        group(chips, L.t("ANSICHT"), false);
        cloudChip = chip(cloudLabel(), v -> {
            prefs.edit().putBoolean("clouds", !prefs.getBoolean("clouds", true)).apply();
            cloudChip.setText(cloudLabel());
            board.invalidate();
        });
        chips.addView(cloudChip);
        chips.addView(chip(L.t("☰ EBENEN"), v -> layersToggle()));
        chips.addView(chip(softLabel(), v -> {
            int m = (prefs.getInt("soft", 0) + 1) % 3;                    // aus → an → auto (20–7 Uhr)
            prefs.edit().putInt("soft", m).apply();
            save();
            Toast.makeText(this, m == 0 ? L.t("🌙 Sanftes Papier aus") : m == 1 ? L.t("🌙 Sanftes Papier an")
                : L.t("🌙 Sanftes Papier automatisch von 20 bis 7 Uhr"), Toast.LENGTH_SHORT).show();
            recreate();
        }));
        TextView cleanChip = chip(L.t("✍ SAUBER"), v -> cleanToggle());
        cleanChip.setOnLongClickListener(v -> { cleanLanguage(); return true; });
        chips.addView(cleanChip);
        headChip = chip(L.t("🙂 KOPF"), v -> headToggle());
        headChip.setOnLongClickListener(v -> {
            boolean f = !prefs.getBoolean("headFlipX", false);
            prefs.edit().putBoolean("headFlipX", f).apply();
            Toast.makeText(this, L.t("Links/rechts getauscht"), Toast.LENGTH_SHORT).show();
            return true;
        });
        chips.addView(headChip);
        group(chips, L.t("SPIEL"), false);
        buddyChip = chip(buddyLabel(), v -> {
            if (mischief.foxHere()) {
                mischief.callPolice();             // the fox is about: the robo police comes
                return;
            }
            prefs.edit().putBoolean("buddy", !prefs.getBoolean("buddy", false)).apply();
            buddyChip.setText(buddyLabel());
            mischief.planNext();
            if (prefs.getBoolean("buddy", false)) Toast.makeText(this, L.t("Fuchs darf Chaos machen. Viel Glück."), Toast.LENGTH_SHORT).show();
        });
        chips.addView(buddyChip);
        chips.addView(chip(L.t("⚔ KAMPF"), v -> battle()));
        chips.addView(chip(L.t("🐍 JAGD"), v -> snakeToggle()));
        ui.addView(top);
        ui.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1f));

        // Bottom toolbar: colours, widths, eraser, undo / redo, clear.
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(card);
        barBg.setStroke(dp(1), line);
        barBg.setCornerRadius(dp(28));
        bar.setBackground(barBg);
        for (int c : colours) {
            View dot = new View(this);
            dot.setOnClickListener(v -> {
                colour = c;
                eraser = false;
                paintTools();
            });
            dot.setTag(c);
            colourDots.add(dot);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(36), dp(36));
            lp.setMargins(dp(2), 0, dp(2), 0);
            bar.addView(dot, lp);
        }
        // 🎨 more colours: the last one you picked sits here as its own dot
        View more = new View(this);
        int lastPick = prefs.getInt("pickColour", 0xFF8D6E63);
        more.setTag(lastPick);
        colourDots.add(more);
        more.setOnClickListener(v -> { colour = (Integer) more.getTag(); eraser = false; paintTools(); });
        more.setOnLongClickListener(v -> { colourPicker(more); return true; });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(36), dp(36));
        mlp.setMargins(dp(2), 0, dp(2), 0);
        bar.addView(more, mlp);
        TextView plus = chipView("🎨");
        plus.setOnClickListener(v -> colourPicker(more));
        bar.addView(plus);
        bar.addView(divider());
        float[] widths = {2, 4, 9, 18};
        // Narrow screen: colours on top, tools below, both inside the pill (nothing runs off the edge).
        LinearLayout tools = bar;
        if (getResources().getConfiguration().screenWidthDp < 600) {
            tools = new LinearLayout(this);
            tools.setGravity(Gravity.CENTER);
            bar.removeViewAt(bar.getChildCount() - 1);      // the divider
        }
        LinearLayout row2 = tools;
        boolean narrowBar = row2 != bar;
        if (narrowBar) bar.addView(divider());
        for (float w : widths) {
            TextView t = chipView(w == 2 ? "·" : w == 4 ? "•" : w == 9 ? "●" : "⬤");
            t.setTag(w);
            t.setOnClickListener(v -> {
                width = w;
                paintTools();
            });
            widthChips.add(t);
            bar.addView(t);                                  // sizes sit with the colours (what the pen looks like)
        }
        if (row2 == bar) bar.addView(divider());
        markerChip = chipView(narrowBar ? "🖍" : L.t("🖍 MARKER"));
        markerChip.setOnClickListener(v -> {
            marker = !marker;
            if (marker) { eraser = false; if (lasso) { lasso = false; clearSel(); } }
            paintTools();
        });
        row2.addView(markerChip);
        eraserChip = chipView(narrowBar ? "⌫" : L.t("RADIERER"));
        eraserChip.setOnClickListener(v -> {
            eraser = !eraser;
            if (eraser) marker = false;
            if (eraser && lasso) { lasso = false; clearSel(); }
            paintTools();
        });
        eraserChip.setOnLongClickListener(v -> {
            boolean on = !prefs.getBoolean("scribble", true);
            prefs.edit().putBoolean("scribble", on).apply();
            Toast.makeText(this, on ? L.t("✍ Wegkritzeln AN") : L.t("✍ Wegkritzeln AUS – nur noch Radierer löscht"), Toast.LENGTH_SHORT).show();
            return true;
        });
        row2.addView(eraserChip);
        lassoChip = chipView(narrowBar ? "⬚" : L.t("⬚ LASSO"));
        lassoChip.setOnClickListener(v -> {
            lasso = !lasso;
            if (lasso) { eraser = false; marker = false; Toast.makeText(this, L.t("Einkreisen → ziehen = verschieben · Ecke ⤡ = kleiner / grösser"), Toast.LENGTH_SHORT).show(); }
            else clearSel();
            paintTools();
        });
        row2.addView(lassoChip);
        snapChip = chipView(narrowBar ? "◯" : "◯ GLATT");
        snapChip.setOnClickListener(v -> {
            snap = !snap;
            paintTools();
            Toast.makeText(this, snap ? L.t("Formen werden geglättet") : L.t("Formen-Glätten aus"), Toast.LENGTH_SHORT).show();
        });
        row2.addView(snapChip);
        geoChip = chipView(narrowBar ? "📐" : L.t("📐 GEO"));
        geoChip.setOnClickListener(v -> new AlertDialog.Builder(this)
            .setItems(new String[]{L.t("📏 Lineal"), L.t("📐 Geodreieck"), L.t("🧭 Zirkel"), L.t("✕ Weg damit")}, (d, w) -> {
                geo.setMode(w == 0 ? DrawTools.RULER : w == 1 ? DrawTools.SET_SQUARE : w == 2 ? DrawTools.COMPASS : DrawTools.OFF);
                if (w < 3) Toast.makeText(this, w == 2 ? L.t("🧭 Nadel hinziehen · Stift ansetzen = Radius · rundherum zeichnen")
                    : L.t("Finger schiebt · zwei Finger drehen · Stift an der Kante = gerade Linie"), Toast.LENGTH_LONG).show();
                paintTools();
            }).show());
        row2.addView(geoChip);
        TextView undo = chipView("↶");
        undo.setOnClickListener(v -> doUndo());
        row2.addView(undo);
        TextView again = chipView("↷");
        again.setOnClickListener(v -> doRedo());
        row2.addView(again);
        TextView clear = chipView(row2 == bar ? L.t("LEEREN") : "✕");
        clear.setOnClickListener(v -> Toast.makeText(this, L.t("Lange drücken = Board leeren"), Toast.LENGTH_SHORT).show());
        clear.setOnLongClickListener(v -> {
            redo.clear();
            redo.addAll(strokes);
            java.util.Collections.reverse(redo);
            strokes.clear();
            board.rebuild();
            save();
            Toast.makeText(this, L.t("Geleert · ↷ holt alles zurück"), Toast.LENGTH_SHORT).show();
            return true;
        });
        row2.addView(clear);
        if (row2 != bar) {
            LinearLayout both = new LinearLayout(this);
            both.setOrientation(LinearLayout.VERTICAL);
            both.setGravity(Gravity.CENTER_HORIZONTAL);
            both.setPadding(dp(10), dp(8), dp(10), dp(8));
            both.setBackground(bar.getBackground());
            bar.setBackground(null);
            bar.setPadding(0, 0, 0, dp(6));
            bar.setGravity(Gravity.CENTER);
            both.addView(bar);
            both.addView(row2);
            hs.addView(both);
        } else hs.addView(bar);
        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        bottom.setPadding(dp(10), 0, dp(10), dp(14));
        bottom.addView(hs);
        ui.addView(bottom);
        bottomBar = bottom;

        // Split screen: a Word file on the left, the board on the right (the divider drags).
        LinearLayout split = new LinearLayout(this);
        split.setBackgroundColor(bg);
        docPane = new LinearLayout(this);
        docPane.setOrientation(LinearLayout.VERTICAL);
        docPane.setBackgroundColor(card);
        docPane.setVisibility(View.GONE);
        LinearLayout docHead = new LinearLayout(this);
        docHead.setGravity(Gravity.CENTER_VERTICAL);
        docHead.setPadding(dp(14), dp(10), dp(8), dp(10));
        docName = mono(11, ink2);
        docName.setSingleLine(true);
        docName.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        docHead.addView(docName, new LinearLayout.LayoutParams(0, -2, 1f));
        docHead.addView(chip(L.t("→ BOARD"), v -> docToBoard()));
        docHead.addView(chip("✕", v -> closeDoc()));
        docPane.addView(docHead);
        docWeb = new android.webkit.WebView(this);
        docWeb.getSettings().setJavaScriptEnabled(false);
        docWeb.getSettings().setBuiltInZoomControls(true);
        docWeb.getSettings().setDisplayZoomControls(false);
        docWeb.getSettings().setAllowFileAccess(false);
        docWeb.setBackgroundColor(night ? 0xFF121211 : 0xFFFFFFFF);
        docPane.addView(docWeb, new LinearLayout.LayoutParams(-1, 0, 1f));
        docGrip = new View(this) {
            final Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                gp.setColor(line);
                c.drawRect(getWidth() / 2f - dp(1) / 2f, 0, getWidth() / 2f + dp(1) / 2f, getHeight(), gp);
                gp.setColor(ink3);
                c.drawRoundRect(getWidth() / 2f - dp(3), getHeight() / 2f - dp(28), getWidth() / 2f + dp(3), getHeight() / 2f + dp(28), dp(3), dp(3), gp);
            }
        };
        docGrip.setBackgroundColor(bg);
        docGrip.setVisibility(View.GONE);
        docGrip.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                int w = Math.max(dp(220), Math.min(split.getWidth() - dp(260), (int) e.getRawX()));
                docPane.getLayoutParams().width = w;
                docPane.requestLayout();
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                prefs.edit().putInt("docW", docPane.getLayoutParams().width).apply();
            }
            return true;
        });
        boolean wide = getResources().getConfiguration().screenWidthDp >= 700;
        if (!wide) split.setOrientation(LinearLayout.VERTICAL);         // phone / portrait: doc on top
        split.addView(docPane, wide ? new LinearLayout.LayoutParams(prefs.getInt("docW", (int) (getResources().getDisplayMetrics().widthPixels * 0.45f)), -1)
                                    : new LinearLayout.LayoutParams(-1, 0, 0.45f));
        split.addView(docGrip, wide ? new LinearLayout.LayoutParams(dp(16), -1) : new LinearLayout.LayoutParams(-1, dp(1)));
        split.addView(root, wide ? new LinearLayout.LayoutParams(0, -1, 1f) : new LinearLayout.LayoutParams(-1, 0, 0.55f));
        setContentView(split);
        paperChip = paperFab();
        FrameLayout.LayoutParams fabL = new FrameLayout.LayoutParams(dp(64), dp(64), Gravity.BOTTOM | Gravity.END);
        fabL.setMargins(0, 0, dp(22), dp(130));
        root.addView(paperChip, fabL);
        getWindow().getDecorView();   // must exist before getInsetsController() (Android 16 NPE)
        if (Build.VERSION.SDK_INT >= 30 && getWindow().getInsetsController() != null && !night) {
            int light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            getWindow().getInsetsController().setSystemBarsAppearance(light, light);
        }
        root.setOnApplyWindowInsetsListener((v, in) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                ui.setPadding(docPane.getVisibility() == View.VISIBLE ? 0 : i.left, i.top, i.right, i.bottom);
                docPane.setPadding(i.left, i.top, 0, i.bottom);
            }
            return in;
        });

        boardId = prefs.getString("current", null);
        if (boardId == null || !boardFile(boardId).exists() && listBoards().length() == 0) newBoard();
        else open(boardId);
        paintTools();
        if (prefs.getBoolean("docOpen", false) && new File(getFilesDir(), "board_doc.docx").exists()
            && !Intent.ACTION_VIEW.equals(getIntent().getAction())) new Thread(this::showDoc, "arc-board-doc").start();
        takeShared(getIntent());
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (cam != null) cam.stop();
        if (head != null) headStop();
        if (player != null) { player.release(); player = null; playing = null; }
        save();
    }

    @Override
    protected void onResume() {
        super.onResume();
        NoteDock.show(this);
        LinkReceiver.keepOnWhileLinked(this);           // plugged into the Mac for ARC Link: the screen stays on
        if (cam != null) cam.start();
    }

    @Override
    protected void onDestroy() {
        if (cam != null) cam.destroy();
        super.onDestroy();
    }

    /* ---------- 🙂 KOPF: turn or tilt your head to move over the page – left, right, up, down ---------- */

    private android.widget.TextView headChip;
    private HeadTracker head;
    private float headP0 = Float.NaN, headY0, headVx, headVy;
    private int headCalib;
    private long headLast;

    private void headToggle() {
        if (head != null) { headStop(); Toast.makeText(this, L.t("Kopf-Steuerung aus"), Toast.LENGTH_SHORT).show(); return; }
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.CAMERA}, 47);
            return;
        }
        headP0 = Float.NaN;
        headCalib = 0;
        headVx = headVy = 0;
        head = new HeadTracker(this, new HeadTracker.Listener() {
            @Override public void onTilt(float degrees) { }
            @Override public void onGaze(float vertical) { }
            @Override public void onLost() { headVx = headVy = 0; headZoom = 0; }
            @Override public void onError(String message) {
                Toast.makeText(BoardActivity.this, message, Toast.LENGTH_SHORT).show();
                headStop();
            }
            @Override public void onPose(float pitch, float yaw) { headPose(pitch, yaw); }
            @Override public void onEyes(float wide, float closed) { headEyes(wide, closed); }
        });
        head.setEyes(true);
        eyeW0 = Float.NaN;
        eyeCalib = 0;
        headZoom = 0;
        shutSince = 0;
        head.start(HeadTracker.Mode.NOD);
        headChip.setText(L.t("🙂 KOPF · AN"));
        Toast.makeText(this, L.t("Kurz gerade schauen … Kopf neigen/drehen = bewegen · Augen weit auf = näher · Augen zu = weiter weg"), Toast.LENGTH_LONG).show();
        headLast = SystemClock.uptimeMillis();
        board.postOnAnimation(headTick);
    }

    private void headStop() {
        if (head != null) head.stop();
        head = null;
        headVx = headVy = 0;
        headZoom = 0;
        board.removeCallbacks(headTick);
        if (headChip != null) headChip.setText(L.t("🙂 KOPF"));
    }

    /** Neutral = how you hold your head in the first second; a dead zone keeps reading still. */
    private void headPose(float pitch, float yaw) {
        if (headCalib < 8) {
            headP0 = Float.isNaN(headP0) ? pitch : headP0 + (pitch - headP0) * 0.3f;
            headY0 = headCalib == 0 ? yaw : headY0 + (yaw - headY0) * 0.3f;
            headCalib++;
            if (headCalib == 8) Toast.makeText(this, L.t("🙂 Bereit"), Toast.LENGTH_SHORT).show();
            return;
        }
        float dp = pitch - headP0, dy = yaw - headY0;
        if (prefs.getBoolean("headFlipX", false)) dy = -dy;
        float max = dp(900);
        headVy = speed(dp, max);           // looking down (pitch < neutral) → the page moves up
        headVx = speed(dy, max);
        if (Math.abs(dp) < 4 && Math.abs(dy) < 4) {                  // calm and straight: neutral follows slowly
            headP0 += (pitch - headP0) * 0.01f;
            headY0 += (yaw - headY0) * 0.01f;
        }
    }

    /* 👀 eyes: wide open = zoom in, shut (longer than a blink) = zoom out */
    private float eyeW0 = Float.NaN, headZoom;
    private int eyeCalib;
    private long shutSince;

    private void headEyes(float wide, float closed) {
        if (eyeCalib < 10) {                                         // your normal eyes = neutral
            if (closed < 0.4f) { eyeW0 = Float.isNaN(eyeW0) ? wide : eyeW0 + (wide - eyeW0) * 0.3f; eyeCalib++; }
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (closed > 0.55f) {
            if (shutSince == 0) shutSince = now;
            headZoom = now - shutSince > 450 ? -0.9f : 0;           // a normal blink is ~150 ms: ignored
            return;
        }
        shutSince = 0;
        float extra = wide - eyeW0;
        float on = 0.06f * prefs.getFloat("eyeSens", 1f);           // much more eager than before (was 0.22)
        headZoom = extra > on ? Math.min(1f, (extra - on) / 0.12f + 0.4f) * 1.1f : 0;
        if (extra < on * 0.5f) eyeW0 += (wide - eyeW0) * 0.01f;     // neutral drifts slowly with you
    }

    private static float speed(float deg, float max) {
        float a = Math.abs(deg) - 7;                                 // dead zone ±7°
        if (a <= 0) return 0;
        float f = Math.min(1f, a / 15f);
        return Math.signum(deg) * f * f * max;
    }

    private final Runnable headTick = new Runnable() {
        @Override public void run() {
            if (head == null) return;
            long now = SystemClock.uptimeMillis();
            float dt = Math.min(0.05f, (now - headLast) / 1000f);
            headLast = now;
            if ((headVx != 0 || headVy != 0 || headZoom != 0) && board.current == null && !board.panning && placing == null) {
                board.tx += headVx * dt;
                board.ty += headVy * dt;
                if (headZoom != 0 && !paperOn()) {                   // around the screen centre
                    float z = Math.max(0.2f, Math.min(6f, board.zoom * (float) Math.exp(headZoom * dt))), f = z / board.zoom;
                    float cx = board.getWidth() / 2f, cy = board.getHeight() / 2f;
                    board.tx = cx - (cx - board.tx) * f;
                    board.ty = cy - (cy - board.ty) * f;
                    board.zoom = z;
                }
                board.update();
            }
            board.postOnAnimation(this);
        }
    };

    /* ---------- 📷 camera bubble: a live window over the board, the shot lands where it floats ---------- */

    private CamBubble cam;

    private void toggleCam() {
        if (cam != null) { closeCam(); return; }
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.CAMERA}, 43);
            return;
        }
        FrameLayout root = (FrameLayout) board.getParent();
        cam = new CamBubble(this, new CamBubble.Listener() {
            @Override public void onShot(Bitmap shot, float l, float t, float w, float h) { placeShot(shot, l, t, w, h); }
            @Override public void onClose() { closeCam(); }
        });
        int w = Math.min(root.getWidth() * 3 / 5, dp(620)), h = Math.min(root.getHeight() / 2, w * 3 / 4);
        root.addView(cam, new FrameLayout.LayoutParams(w, h));
        cam.setX(prefs.getFloat("camX", (root.getWidth() - w) / 2f));
        cam.setY(prefs.getFloat("camY", root.getHeight() - h - dp(110)));
        cam.start();
    }

    private void closeCam() {
        if (cam == null) return;
        prefs.edit().putFloat("camX", cam.getX()).putFloat("camY", cam.getY()).apply();
        cam.destroy();
        ((FrameLayout) cam.getParent()).removeView(cam);
        cam = null;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 43 && res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) toggleCam();
        if (code == 49 && res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) recordVoice();
        if (code == 47 && res.length > 0 && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) headToggle();
    }

    /** The photo goes on the board exactly where the bubble was; then it's yours to move and size. */
    private float placeAng;

    /* ---------- 😀 STICKER: emojis from a side panel, placed like stickers – drag, pinch to size, twist to tilt ---------- */

    private static final String[] EMOJI = {
        "⭐", "✅", "❌", "❗", "❓", "💡", "🔥", "💯", "👍", "👎", "💪", "🎯", "📌", "📎", "✏️", "📚", "🧠", "⚠️",
        "❤️", "🤍", "😀", "😅", "😊", "😢", "😡", "😴", "🤔", "🙏", "🤲", "🕌", "🌙", "☕", "🍎", "🏆", "🥇", "🎉",
        "✨", "➡️", "⬅️", "⬆️", "⬇️", "↩️", "🔁", "⏰", "📅", "📝", "👀", "🤝", "⚖️", "🏁", "🚀", "🌱", "🧩"};
    private android.widget.ScrollView stickerPanel;

    private void stickerToggle() {
        FrameLayout root = (FrameLayout) board.getParent();
        if (stickerPanel != null) { root.removeView(stickerPanel); stickerPanel = null; return; }
        android.widget.GridLayout g = new android.widget.GridLayout(this);
        g.setColumnCount(3);
        g.setPadding(dp(6), dp(8), dp(6), dp(8));
        TextView mic = new TextView(this);
        mic.setText("🎙");
        mic.setTextSize(28);
        mic.setGravity(Gravity.CENTER);
        GradientDrawable micBg = new GradientDrawable();
        micBg.setColor(rust);
        micBg.setCornerRadius(dp(14));
        mic.setBackground(micBg);
        mic.setOnClickListener(v -> recordVoice());
        g.addView(mic, new android.widget.GridLayout.LayoutParams(new android.view.ViewGroup.LayoutParams(dp(52), dp(52))));
        for (String em : EMOJI) {
            TextView t = new TextView(this);
            t.setText(em);
            t.setTextSize(28);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> stickEmoji(em));
            g.addView(t, new android.widget.GridLayout.LayoutParams(new android.view.ViewGroup.LayoutParams(dp(52), dp(52))));
        }
        stickerPanel = new android.widget.ScrollView(this);
        stickerPanel.addView(g);
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(card);
        bgd.setStroke(dp(1), rust);
        bgd.setCornerRadius(dp(18));
        stickerPanel.setBackground(bgd);
        stickerPanel.setElevation(dp(8));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(176), -1, Gravity.END);
        lp.setMargins(0, dp(150), dp(30), dp(110));
        root.addView(stickerPanel, lp);
        Toast.makeText(this, L.t("Tippen = aufkleben · ziehen = schieben · zwei Finger: grösser + drehen"), Toast.LENGTH_LONG).show();
    }

    /* ---------- ☰ EBENEN: every cloud as a layer on the side, like Photoshop – tick, then arrange or select ---------- */

    private android.widget.ScrollView layersPanel;

    /* ---------- ✍ SAUBER: your handwriting read on the tablet and shown as tidy text on ruled paper, side by side ---------- */

    private android.widget.LinearLayout cleanPanel;
    private TextView cleanText, cleanState;
    private com.google.mlkit.vision.digitalink.DigitalInkRecognizer inkReader;
    private String inkLang;
    private final Runnable cleanRefresh = this::cleanRead;
    private static final String[][] INK_LANGS = {{"de-CH", "Deutsch"}, {"en-US", "English"}, {"fr-FR", "Français"}};

    private void cleanToggle() {
        FrameLayout root = (FrameLayout) board.getParent();
        if (cleanPanel != null) { root.removeView(cleanPanel); cleanPanel = null; board.removeCallbacks(cleanRefresh); return; }
        if (layersPanel != null) layersToggle();
        cleanPanel = new LinearLayout(this);
        cleanPanel.setOrientation(LinearLayout.VERTICAL);
        cleanPanel.setPadding(dp(18), dp(12), dp(18), dp(12));
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        cleanState = mono(10, ink3);
        bar.addView(cleanState, new LinearLayout.LayoutParams(0, -2, 1f));
        bar.addView(chip("↻", v -> cleanRead()));
        bar.addView(chip(L.t("⧉ KOPIE"), v -> {
            android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
            if (cm != null && cleanText != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("ARC", cleanText.getText()));
            Toast.makeText(this, L.t("Text kopiert"), Toast.LENGTH_SHORT).show();
        }));
        bar.addView(chip("✕", v -> cleanToggle()));
        cleanPanel.addView(bar);
        cleanText = new TextView(this) {
            private final Paint rule = new Paint();
            @Override protected void onDraw(Canvas c) {          // ruled paper: one line under every text line
                rule.setColor(0x447FA6CC);
                rule.setStrokeWidth(Math.max(1, dp(0.8f)));
                int lh = getLineHeight(), n = Math.max(getLineCount(), getHeight() / Math.max(1, lh));
                for (int i = 0; i < n; i++) {
                    float y = getPaddingTop() + (i + 1) * lh - lh * 0.22f;
                    c.drawLine(0, y, getWidth(), y, rule);
                }
                super.onDraw(c);
            }
        };
        cleanText.setTypeface(android.graphics.Typeface.create("casual", android.graphics.Typeface.NORMAL));
        cleanText.setTextSize(21);
        cleanText.setTextColor(ink);
        cleanText.setLineSpacing(dp(10), 1f);
        cleanText.setTextIsSelectable(true);
        cleanText.setPadding(dp(4), dp(10), dp(4), dp(40));
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(cleanText, new FrameLayout.LayoutParams(-1, -2));
        cleanPanel.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(0xFFFFFEFA);
        bgd.setStroke(dp(1), line);
        bgd.setCornerRadius(dp(14));
        cleanPanel.setBackground(bgd);
        cleanPanel.setElevation(dp(8));
        boolean wide = root.getWidth() > root.getHeight();
        FrameLayout.LayoutParams lp = wide ? new FrameLayout.LayoutParams(root.getWidth() * 2 / 5, -1, Gravity.END)
            : new FrameLayout.LayoutParams(-1, root.getHeight() * 2 / 5, Gravity.BOTTOM);
        if (wide) lp.setMargins(0, dp(150), dp(12), dp(110)); else lp.setMargins(dp(12), 0, dp(12), dp(110));
        root.addView(cleanPanel, lp);
        cleanRead();
    }

    private void cleanLanguage() {
        String[] names = new String[INK_LANGS.length];
        for (int i = 0; i < names.length; i++) names[i] = INK_LANGS[i][1];
        new AlertDialog.Builder(this).setTitle(L.t("Handschrift-Sprache")).setItems(names, (d, w) -> {
            prefs.edit().putString("inkLang", INK_LANGS[w][0]).apply();
            if (inkReader != null) { inkReader.close(); inkReader = null; }
            if (cleanPanel != null) cleanRead();
        }).show();
    }

    /** The ink to read: the lasso selection, else everything; in reading order, line by line. */
    private List<List<Stroke>> inkLines() {
        List<Stroke> ink = new ArrayList<>();
        for (Stroke o : sel.isEmpty() ? strokes : sel)
            if (o.image == null && !o.eraser && o.n >= 3 && (o.colour >>> 24) == 0xFF) ink.add(o);
        // clouds first (each exercise a paragraph), then lines inside by height, words by x
        board.cluster();
        List<float[]> cl = new ArrayList<>(board.clusters);
        java.util.Collections.sort(cl, (a, b) -> Math.abs(a[1] - b[1]) > dp(40) ? Float.compare(a[1], b[1]) : Float.compare(a[0], b[0]));
        List<List<Stroke>> lines = new ArrayList<>();
        java.util.Set<Stroke> used = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        List<List<Stroke>> groups = new ArrayList<>();
        for (float[] c : cl) {
            List<Stroke> g = new ArrayList<>();
            for (Stroke o : ink) {
                if (used.contains(o)) continue;
                RectF q = box(o);
                if (q.centerX() >= c[0] - 1 && q.centerX() <= c[2] + 1 && q.centerY() >= c[1] - 1 && q.centerY() <= c[3] + 1) { g.add(o); used.add(o); }
            }
            if (!g.isEmpty()) groups.add(g);
        }
        List<Stroke> rest = new ArrayList<>();
        for (Stroke o : ink) if (!used.contains(o)) rest.add(o);
        if (!rest.isEmpty()) groups.add(rest);
        for (List<Stroke> g : groups) {
            lines.addAll(groupLines(g));
            lines.add(null);                                   // paragraph break
        }
        return lines;
    }

    /** Handwriting split into lines, top to bottom; inside a line the strokes in the order they were written. */
    private List<List<Stroke>> groupLines(List<Stroke> g) {
        List<List<Stroke>> out = new ArrayList<>();
        if (g.isEmpty()) return out;
        java.util.IdentityHashMap<Stroke, Integer> order = new java.util.IdentityHashMap<>();
        for (int i = 0; i < strokes.size(); i++) order.put(strokes.get(i), i);
            // typical letter height in this cloud (median of the bigger strokes)
            List<Float> hs = new ArrayList<>();
            for (Stroke o : g) hs.add(box(o).height());
            java.util.Collections.sort(hs);
            float H = Math.max(dp(8), hs.get(Math.min(hs.size() - 1, hs.size() * 2 / 3)));
            // pass 1: normal letters start or join lines (a line = a band: centre, left, right, count, letter height)
            List<List<Stroke>> gl = new ArrayList<>();
            List<float[]> band = new ArrayList<>();
            List<Stroke> small = new ArrayList<>(), tall = new ArrayList<>();
            List<Stroke> big = new ArrayList<>(g);
            java.util.Collections.sort(big, (a, b) -> Float.compare(box(a).centerY(), box(b).centerY()));
            for (Stroke o : big) {
                RectF q = box(o);
                if (q.height() < 0.4f * H) { small.add(o); continue; }                                  // dots, umlauts, commas, underlines
                if (q.height() > 1.6f * H && q.width() < q.height() * 0.8f) { tall.add(o); continue; } // y, g, f, ß reaching down
                int hit = -1; float best = Float.MAX_VALUE;
                for (int k = 0; k < band.size(); k++) {
                    float[] b = band.get(k);
                    float d = Math.abs(b[0] - q.centerY());
                    if (d < 0.6f * Math.max(b[4], q.height()) && d < best) { best = d; hit = k; }
                }
                if (hit < 0) { gl.add(new ArrayList<>()); band.add(new float[]{q.centerY(), q.left, q.right, 0, q.height()}); hit = gl.size() - 1; }
                float[] b = band.get(hit);
                b[0] = (b[0] * b[3] + q.centerY()) / (b[3] + 1);
                b[4] = (b[4] * b[3] + q.height()) / (b[3] + 1);
                b[1] = Math.min(b[1], q.left); b[2] = Math.max(b[2], q.right); b[3]++;
                gl.get(hit).add(o);
            }
            // pass 2: long down-strokes belong to the line their top sits in
            for (Stroke o : tall) {
                RectF q = box(o);
                int hit = -1; float best = Float.MAX_VALUE;
                for (int k = 0; k < band.size(); k++) {
                    float[] b = band.get(k);
                    if (q.right < b[1] - b[4] * 2 || q.left > b[2] + b[4] * 2) continue;
                    float d = Math.abs(b[0] - (q.top + b[4] * 0.5f));
                    if (d < 0.9f * b[4] && d < best) { best = d; hit = k; }
                }
                if (hit < 0) { gl.add(new ArrayList<>()); band.add(new float[]{q.centerY(), q.left, q.right, 1, Math.min(q.height(), H)}); hit = gl.size() - 1; }
                gl.get(hit).add(o);
            }
            // pass 3: small marks go to the nearest line they sit over or under
            for (Stroke o : small) {
                RectF q = box(o);
                int hit = -1; float best = Float.MAX_VALUE;
                for (int k = 0; k < band.size(); k++) {
                    float[] b = band.get(k);
                    if (q.right < b[1] - b[4] || q.left > b[2] + b[4]) continue;
                    float d = Math.abs(b[0] - q.centerY());
                    if (d < 1.4f * b[4] && d < best) { best = d; hit = k; }
                }
                if (hit >= 0) gl.get(hit).add(o);
            }
            // lines top to bottom; inside a line the strokes in the order you wrote them
            List<Integer> idx = new ArrayList<>();
            for (int k = 0; k < gl.size(); k++) idx.add(k);
            java.util.Collections.sort(idx, (a, b) -> Float.compare(band.get(a)[0], band.get(b)[0]));
            for (int k : idx) {
                List<Stroke> line = gl.get(k);
                java.util.Collections.sort(line, (a, b) -> Integer.compare(order.getOrDefault(a, 0), order.getOrDefault(b, 0)));
                out.add(line);
            }
        return out;
    }

    /** Typical letter height of some strokes (2/3 quantile, so dots don't pull it down). */
    private float typicalH(List<Stroke> g) {
        List<Float> hs = new ArrayList<>();
        for (Stroke o : g) hs.add(box(o).height());
        if (hs.isEmpty()) return dp(20);
        java.util.Collections.sort(hs);
        return Math.max(dp(8), hs.get(Math.min(hs.size() - 1, hs.size() * 2 / 3)));
    }

    /** Calmer lines: two gentle smoothing passes over x, y and pressure (ends stay put), so shaky letters flow. */
    private static void smoothPts(float[] p, int n) {
        int m = n / 3;
        if (m < 5) return;
        for (int pass = 0; pass < 3; pass++) {
            float[] c = java.util.Arrays.copyOf(p, n);
            for (int i = 1; i < m - 1; i++)
                for (int d = 0; d < 3; d++)
                    p[i * 3 + d] = (c[(i - 1) * 3 + d] + 2 * c[i * 3 + d] + c[(i + 1) * 3 + d]) / 4f;
        }
        // even pressure: the width wobble is what makes ink look scratchy
        float avg = 0;
        for (int i = 0; i < m; i++) avg += p[i * 3 + 2];
        avg /= m;
        for (int i = 0; i < m; i++) p[i * 3 + 2] = p[i * 3 + 2] * 0.35f + avg * 0.65f;
    }

    /* ---------- ✒ SCHÖN: your own handwriting, tidied – straight lines, one letter size, even spacing ---------- */

    /** Separate pieces of writing: table cells, columns, notes far apart. Lines (rules) between them keep them apart. */
    private List<List<Stroke>> textBlocks(List<Stroke> text, List<Stroke> rules, float T) {
        List<RectF> bx = new ArrayList<>();
        List<List<Stroke>> bs = new ArrayList<>();
        for (Stroke o : text) { bx.add(new RectF(box(o))); List<Stroke> l = new ArrayList<>(); l.add(o); bs.add(l); }
        List<RectF> rb = new ArrayList<>();
        for (Stroke o : rules) rb.add(box(o));
        float gx = 1.3f * T, gy = 0.8f * T;
        boolean merged = true;
        while (merged) {
            merged = false;
            outer:
            for (int i = 0; i < bx.size(); i++) for (int j = i + 1; j < bx.size(); j++) {
                RectF a = bx.get(i), b = bx.get(j);
                if (!(a.left - gx < b.right && b.left - gx < a.right && a.top - gy < b.bottom && b.top - gy < a.bottom)) continue;
                boolean cut = false;
                for (RectF r : rb) {
                    if (r.height() > r.width()) {
                        float x = r.centerX();
                        if ((a.centerX() < x) != (b.centerX() < x) && r.top < Math.max(a.bottom, b.bottom) && r.bottom > Math.min(a.top, b.top)) { cut = true; break; }
                    } else {
                        float y = r.centerY();
                        if ((a.centerY() < y) != (b.centerY() < y) && r.left < Math.max(a.right, b.right) && r.right > Math.min(a.left, b.left)) { cut = true; break; }
                    }
                }
                if (cut) continue;
                a.union(b);
                bs.get(i).addAll(bs.get(j));
                bx.remove(j);
                bs.remove(j);
                merged = true;
                break outer;
            }
        }
        return bs;
    }

    /** One block: straight baselines, every word on its line, one letter size, even word gaps. */
    private void tidyBlock(List<Stroke> ink, float T, java.util.IdentityHashMap<Stroke, float[]> target, java.util.IdentityHashMap<Stroke, Float> targetW) {
        List<List<Stroke>> lines = groupLines(ink);
        float left = Float.MAX_VALUE;
        for (Stroke o : ink) left = Math.min(left, box(o).left);
        float prevY = 0, prevT = 0;
        for (int li = 0; li < lines.size(); li++) {
            List<Stroke> line = lines.get(li);
            float h = typicalH(line);
            // baseline: least squares through the bottoms of the normal-sized strokes
            double sx = 0, sy = 0, sxx = 0, sxy = 0; int n = 0;
            for (Stroke o : line) {
                RectF q = box(o);
                if (q.height() < 0.4f * h || q.height() > 1.4f * h) continue;
                sx += q.centerX(); sy += q.bottom; sxx += q.centerX() * q.centerX(); sxy += q.centerX() * q.bottom; n++;
            }
            double slope = 0, icpt;
            if (n >= 2 && sxx * n - sx * sx > 1) slope = (n * sxy - sx * sy) / (n * sxx - sx * sx);
            slope = Math.max(-0.27, Math.min(0.27, slope));     // at most ~15°
            if (n > 0) icpt = (sy - slope * sx) / n;
            else { RectF q = box(line.get(0)); icpt = q.bottom; }
            float ang = (float) Math.atan(slope), cos = (float) Math.cos(-ang), sin = (float) Math.sin(-ang);
            RectF lb = null;
            for (Stroke o : line) { RectF q = box(o); if (lb == null) lb = new RectF(q); else lb.union(q); }
            float ox = lb.left, oy = (float) (icpt + slope * lb.left);            // left end of the baseline
            float lt = h > 1.5f * T ? Math.min(h, 1.9f * T) : T;          // headings stay bigger, the rest one size
            float k = Math.max(0.6f, Math.min(1.7f, lt / h));
            // words: strokes by x, a gap wider than ~half a letter starts a new word
            List<Stroke> byX = new ArrayList<>(line);
            java.util.Collections.sort(byX, (a, b) -> Float.compare(box(a).left, box(b).left));
            java.util.IdentityHashMap<Stroke, Float> shift = new java.util.IdentityHashMap<>();
            java.util.IdentityHashMap<Stroke, Integer> word = new java.util.IdentityHashMap<>();
            float right = -Float.MAX_VALUE, extra = 0; int wi = 0;
            for (Stroke o : byX) {
                RectF q = box(o);
                if (right > -Float.MAX_VALUE && q.left - right > 0.55f * h) { extra += 0.75f * h - (q.left - right); wi++; }   // even word gaps
                shift.put(o, extra);
                word.put(o, wi);
                right = Math.max(right, q.right);
            }
            // straightened copy of every stroke (relative to the baseline's left end)
            java.util.IdentityHashMap<Stroke, float[]> rot = new java.util.IdentityHashMap<>();
            for (Stroke o : line) {
                float[] r = new float[o.n];
                for (int q = 0; q + 1 < o.n; q += 3) {
                    float x = o.pts[q] - ox, y = o.pts[q + 1] - oy;
                    r[q] = x * cos - y * sin; r[q + 1] = x * sin + y * cos;
                }
                rot.put(o, r);
            }
            // each word sits on the same baseline: its own baseline = median bottom of its normal letters
            float[] wbase = new float[wi + 1];
            for (int w = 0; w <= wi; w++) {
                List<Float> bots = new ArrayList<>(), ys = new ArrayList<>();
                for (Stroke o : line) {
                    if (word.get(o) != w) continue;
                    float[] r = rot.get(o);
                    float t0 = Float.MAX_VALUE, b0 = -Float.MAX_VALUE;
                    for (int q = 0; q + 1 < o.n; q += 3) { t0 = Math.min(t0, r[q + 1]); b0 = Math.max(b0, r[q + 1]); ys.add(r[q + 1]); }
                    float sh0 = b0 - t0;
                    if (sh0 >= 0.4f * h && sh0 <= 1.4f * h) bots.add(b0);
                }
                List<Float> src = bots.isEmpty() ? ys : bots;
                if (src.isEmpty()) continue;
                java.util.Collections.sort(src);
                wbase[w] = bots.isEmpty() ? src.get(Math.min(src.size() - 1, (int) (src.size() * 0.8f))) : src.get(src.size() / 2);
                if (Math.abs(wbase[w]) > 1.5f * h) wbase[w] = 0;    // something odd: leave that word on the fitted line
            }
            // lines keep their place (tables, columns stay where they are); only too-tight lines are pushed apart
            float ny = li == 0 ? oy : Math.max(oy, prevY + Math.max(prevT, lt) * 1.5f);
            prevY = ny;
            prevT = lt;
            for (Stroke o : line) {
                float[] t = java.util.Arrays.copyOf(o.pts, o.pts.length);
                float sh = shift.get(o), wb = wbase[word.get(o)];
                float[] r = rot.get(o);
                for (int q = 0; q + 1 < o.n; q += 3) {
                    t[q] = left + (r[q] + sh) * k;
                    t[q + 1] = ny + (r[q + 1] - wb) * k;
                }
                smoothPts(t, o.n);
                target.put(o, t);
                targetW.put(o, o.width * (0.5f + 0.5f * k));
            }
        }
    }

    private void selBeautify() {
        List<Stroke> ink = new ArrayList<>();
        for (Stroke o : sel) if (o.image == null && !o.eraser && o.n >= 3 && !isAi(o)) ink.add(o);
        if (ink.isEmpty()) { Toast.makeText(this, L.t("Keine Handschrift ausgewählt"), Toast.LENGTH_SHORT).show(); return; }
        float T = typicalH(ink);                                // one letter size for everything
        // long thin strokes (table lines, dividers, long arrows) stay exactly where they are
        List<Stroke> rules = new ArrayList<>(), text = new ArrayList<>();
        for (Stroke o : ink) {
            RectF q = box(o);
            float lng = Math.max(q.width(), q.height()), shrt = Math.min(q.width(), q.height());
            if (lng > 5f * T && shrt < 0.45f * lng) rules.add(o); else text.add(o);
        }
        if (text.isEmpty()) { Toast.makeText(this, L.t("Keine Handschrift ausgewählt"), Toast.LENGTH_SHORT).show(); return; }
        java.util.IdentityHashMap<Stroke, float[]> target = new java.util.IdentityHashMap<>();
        java.util.IdentityHashMap<Stroke, Float> targetW = new java.util.IdentityHashMap<>();
        for (List<Stroke> block : textBlocks(text, rules, T)) tidyBlock(block, T, target, targetW);
        Move m = new Move();
        List<float[]> from = new ArrayList<>();
        for (Stroke o : target.keySet()) { m.moved.add(o); m.old.add(java.util.Arrays.copyOf(o.pts, o.pts.length)); m.oldW.add(o.width); from.add(java.util.Arrays.copyOf(o.pts, o.pts.length)); }
        m.count = strokes.size();
        pushMove(m);
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0, 1);
        a.setDuration(600);
        a.setInterpolator(new android.view.animation.DecelerateInterpolator());
        a.addUpdateListener(an -> {
            float f = (float) an.getAnimatedValue();
            for (int i = 0; i < m.moved.size(); i++) {
                Stroke o = m.moved.get(i);
                float[] s0 = from.get(i), t = target.get(o);
                for (int q = 0; q < o.n; q++) o.pts[q] = (q % 3 == 2) ? s0[q] : s0[q] + (t[q] - s0[q]) * f;
                o.width = m.oldW.get(i) + (targetW.get(o) - m.oldW.get(i)) * f;
            }
            board.rebuild();
        });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator an) { board.rebuild(); save(); showSelBar(); }
        });
        a.start();
        Toast.makeText(this, L.t("✒ Schön gemacht · ↶ = wie vorher"), Toast.LENGTH_SHORT).show();
    }

    private void cleanRead() {
        if (cleanPanel == null) return;
        String lang = prefs.getString("inkLang", "de-CH");
        cleanState.setText(L.t("✍ LIEST … · lange drücken auf SAUBER = Sprache"));
        try {
            if (inkReader == null || !lang.equals(inkLang)) {
                com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier id =
                    com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier.fromLanguageTag(lang);
                if (id == null) id = com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier.fromLanguageTag("de-DE");
                com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel model =
                    com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel.builder(id).build();
                com.google.mlkit.common.model.RemoteModelManager mm = com.google.mlkit.common.model.RemoteModelManager.getInstance();
                mm.isModelDownloaded(model).addOnSuccessListener(have -> {
                    if (have) { cleanReader(model, lang); return; }
                    cleanState.setText(L.t("✍ LÄDT HANDSCHRIFT-MODELL (EINMALIG, ~20 MB) …"));
                    mm.download(model, new com.google.mlkit.common.model.DownloadConditions.Builder().build())
                        .addOnSuccessListener(x -> cleanReader(model, lang))
                        .addOnFailureListener(e -> cleanState.setText(L.t("✍ MODELL-DOWNLOAD GING NICHT – INTERNET?")));
                });
                return;
            }
            cleanRun();
        } catch (Exception e) {
            cleanState.setText("✍ " + e.getMessage());
        }
    }

    private void cleanReader(com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel model, String lang) {
        if (inkReader != null) inkReader.close();
        inkReader = com.google.mlkit.vision.digitalink.DigitalInkRecognition.getClient(
            com.google.mlkit.vision.digitalink.DigitalInkRecognizerOptions.builder(model).build());
        inkLang = lang;
        cleanRun();
    }

    private void cleanRun() {
        if (cleanPanel == null || inkReader == null) return;
        List<List<Stroke>> lines = inkLines();
        List<com.google.android.gms.tasks.Task<com.google.mlkit.vision.digitalink.RecognitionResult>> tasks = new ArrayList<>();
        List<Integer> at = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            List<Stroke> line = lines.get(i);
            if (line == null || line.isEmpty()) continue;
            com.google.mlkit.vision.digitalink.Ink.Builder ib = com.google.mlkit.vision.digitalink.Ink.builder();
            long t = 0;
            for (Stroke o : line) {
                com.google.mlkit.vision.digitalink.Ink.Stroke.Builder sb = com.google.mlkit.vision.digitalink.Ink.Stroke.builder();
                for (int k = 0; k + 1 < o.n; k += 3) sb.addPoint(com.google.mlkit.vision.digitalink.Ink.Point.create(o.pts[k], o.pts[k + 1], t += 12));
                ib.addStroke(sb.build());
                t += 150;
            }
            RectF lb = null;
            for (Stroke o : line) { RectF q = box(o); if (lb == null) lb = new RectF(q); else lb.union(q); }
            com.google.mlkit.vision.digitalink.RecognitionContext rc = com.google.mlkit.vision.digitalink.RecognitionContext.builder()
                .setPreContext("")
                .setWritingArea(new com.google.mlkit.vision.digitalink.WritingArea(Math.max(1, lb.width()), Math.max(1, lb.height() * 1.4f)))
                .build();
            tasks.add(inkReader.recognize(ib.build(), rc));
            at.add(i);
        }
        if (tasks.isEmpty()) { cleanText.setText(""); cleanState.setText(L.t("✍ NOCH NICHTS GESCHRIEBEN")); return; }
        com.google.android.gms.tasks.Tasks.whenAllComplete(tasks).addOnCompleteListener(all -> {
            if (cleanPanel == null) return;
            String[] got = new String[lines.size()];
            for (int j = 0; j < tasks.size(); j++) {
                com.google.android.gms.tasks.Task<com.google.mlkit.vision.digitalink.RecognitionResult> tk = tasks.get(j);
                if (tk.isSuccessful() && tk.getResult() != null && !tk.getResult().getCandidates().isEmpty())
                    got[at.get(j)] = tk.getResult().getCandidates().get(0).getText();
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i) == null) { if (sb.length() > 0 && !sb.toString().endsWith("\n\n")) sb.append('\n'); continue; }
                if (got[i] != null && !got[i].trim().isEmpty()) sb.append(got[i].trim()).append('\n');
            }
            cleanText.setText(sb.toString().trim());
            cleanState.setText((sel.isEmpty() ? L.t("✍ GANZES BOARD") : L.t("✍ AUSWAHL")) + " · " + inkLang + L.t(" · lange drücken = Sprache"));
        });
    }
    private final List<float[]> layerPick = new ArrayList<>();

    private void layersToggle() {
        FrameLayout root = (FrameLayout) board.getParent();
        if (layersPanel != null) { root.removeView(layersPanel); layersPanel = null; return; }
        if (stickerPanel != null) stickerToggle();
        board.cluster();
        layerPick.clear();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(8), dp(8), dp(8), dp(8));
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER);
        TextView all = chip(L.t("☑ ALLE"), null), arrange = chip(L.t("▦ ORDNEN"), null), pick = chip(L.t("⬚ WÄHLEN"), null);
        bar.addView(all);
        bar.addView(arrange);
        bar.addView(pick);
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.addView(bar);
        col.addView(hs);
        List<android.widget.CheckBox> boxes = new ArrayList<>();
        List<float[]> list = new ArrayList<>(board.clusters);
        if (list.isEmpty()) { TextView t = new TextView(this); t.setText(L.t("Noch keine Wolken – schreib etwas")); t.setPadding(dp(8), dp(16), dp(8), 0); col.addView(t); }
        int[] tints = {0xFF3C8DFF, 0xFFA77BFF, 0xFF2BBF6A, 0xFFF29A1F, rust};
        for (int i = 0; i < list.size(); i++) {
            float[] c = list.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(6), 0, dp(6));
            android.widget.CheckBox cb = new android.widget.CheckBox(this);
            cb.setOnCheckedChangeListener((b, on) -> { if (on) { if (!layerPick.contains(c)) layerPick.add(c); } else layerPick.remove(c); });
            boxes.add(cb);
            row.addView(cb);
            android.widget.ImageView thumb = new android.widget.ImageView(this);
            thumb.setImageBitmap(layerThumb(c, dp(96), dp(64)));
            GradientDrawable tb = new GradientDrawable();
            tb.setColor(0xFFFFFFFF);
            tb.setStroke(dp(2), tints[i % tints.length]);
            tb.setCornerRadius(dp(6));
            thumb.setBackground(tb);
            thumb.setPadding(dp(2), dp(2), dp(2), dp(2));
            row.addView(thumb, new LinearLayout.LayoutParams(dp(100), dp(68)));
            TextView name = new TextView(this);
            name.setText(L.t("Task ") + (i + 1));
            name.setTextColor(ink);
            name.setPadding(dp(8), 0, 0, 0);
            row.addView(name);
            row.setOnClickListener(v -> {                       // tap = fly there
                float cx = (c[0] + c[2]) / 2, cy = (c[1] + c[3]) / 2;
                flyTo(board.getWidth() * 0.4f - cx * board.zoom, board.getHeight() / 2f - cy * board.zoom);
            });
            col.addView(row);
        }
        all.setOnClickListener(v -> { boolean on = layerPick.size() < list.size(); for (android.widget.CheckBox b : boxes) b.setChecked(on); });
        arrange.setOnClickListener(v -> {
            if (layerPick.size() < 2) { Toast.makeText(this, L.t("Mindestens zwei Ebenen ankreuzen"), Toast.LENGTH_SHORT).show(); return; }
            List<float[]> go = new ArrayList<>(layerPick);
            layersToggle();
            arrangeClusters(go);
        });
        pick.setOnClickListener(v -> {                          // the ticked clouds become a lasso selection: copy, colour, delete …
            if (layerPick.isEmpty()) return;
            sel.clear();
            for (Stroke o : strokes) {
                if (o.eraser) continue;
                RectF q = box(o);
                for (float[] c : layerPick) if (q.centerX() >= c[0] - 1 && q.centerX() <= c[2] + 1 && q.centerY() >= c[1] - 1 && q.centerY() <= c[3] + 1) { sel.add(o); break; }
            }
            layersToggle();
            board.invalidate();
            showSelBar();
        });
        layersPanel = new android.widget.ScrollView(this);
        layersPanel.addView(col);
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(card);
        bgd.setStroke(dp(1), rust);
        bgd.setCornerRadius(dp(18));
        layersPanel.setBackground(bgd);
        layersPanel.setElevation(dp(8));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(300), -1, Gravity.END);
        lp.setMargins(0, dp(150), dp(30), dp(110));
        root.addView(layersPanel, lp);
    }

    private Bitmap layerThumb(float[] c, int w, int h) {
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        cv.drawColor(0xFFFFFFFF);
        float bw = Math.max(1, c[2] - c[0]), bh = Math.max(1, c[3] - c[1]), k = Math.min(w / bw, h / bh);
        cv.translate((w - bw * k) / 2, (h - bh * k) / 2);
        cv.scale(k, k);
        cv.translate(-c[0], -c[1]);
        cv.clipRect(c[0], c[1], c[2], c[3]);
        board.drawLayered(cv, strokes);
        return bm;
    }

    /* ---------- 🎙 voice note behind a sticker: record, it lands as 🗣 on the board, tap = play ---------- */

    private android.media.MediaRecorder rec;
    private android.media.MediaPlayer player;
    private String playing;

    private void recordVoice() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 49);
            return;
        }
        String id = "voice_" + Long.toString(System.currentTimeMillis(), 36);
        File audio = new File(pictureDir(), id + ".m4a");
        try {
            rec = Build.VERSION.SDK_INT >= 31 ? new android.media.MediaRecorder(this) : new android.media.MediaRecorder();
            rec.setAudioSource(android.media.MediaRecorder.AudioSource.MIC);
            rec.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4);
            rec.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC);
            rec.setAudioEncodingBitRate(64_000);
            rec.setAudioSamplingRate(44_100);
            rec.setOutputFile(audio.getPath());
            rec.prepare();
            rec.start();
        } catch (Exception e) {
            rec = null;
            Toast.makeText(this, L.t("Mikrofon nicht verfügbar"), Toast.LENGTH_SHORT).show();
            return;
        }
        long t0 = SystemClock.elapsedRealtime();
        TextView clock = new TextView(this);
        clock.setTextSize(30);
        clock.setGravity(Gravity.CENTER);
        clock.setPadding(0, dp(18), 0, dp(6));
        Runnable[] tick = new Runnable[1];
        tick[0] = () -> {
            long sec = (SystemClock.elapsedRealtime() - t0) / 1000;
            clock.setText(String.format(java.util.Locale.ROOT, "🔴  %d:%02d", sec / 60, sec % 60));
            clock.postDelayed(tick[0], 500);
        };
        tick[0].run();
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle(L.t("🎙 Sprachnotiz")).setView(clock).setCancelable(false)
            .setPositiveButton(L.t("■ STOPP"), (d, w) -> {
                clock.removeCallbacks(tick[0]);
                long ms = SystemClock.elapsedRealtime() - t0;
                stopRec();
                if (ms < 700) { audio.delete(); return; }
                placeVoice(id, ms);
            })
            .setNegativeButton(L.t("Verwerfen"), (d, w) -> { clock.removeCallbacks(tick[0]); stopRec(); audio.delete(); })
            .create();
        dlg.show();
    }

    private void stopRec() {
        if (rec == null) return;
        try { rec.stop(); } catch (Exception ignored) { }
        rec.release();
        rec = null;
    }

    /** The sticker: 🗣 with a small ▶ and the length, saved as voice_<id>.png next to voice_<id>.m4a. */
    private void placeVoice(String id, long ms) {
        Bitmap bm = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(176);
        tp.setTextAlign(Paint.Align.CENTER);
        c.drawText("🗣️", 120, 170, tp);
        Paint badge = new Paint(Paint.ANTI_ALIAS_FLAG);
        badge.setColor(rust);
        c.drawRoundRect(new RectF(96, 196, 252, 250), 27, 27, badge);
        badge.setColor(0xFFFFFFFF);
        badge.setTextSize(40);
        badge.setFakeBoldText(true);
        long sec = Math.max(1, ms / 1000);
        c.drawText(String.format(java.util.Locale.ROOT, "▶ %d:%02d", sec / 60, sec % 60), 110, 237, badge);
        String name = id + ".png";
        try (FileOutputStream out = new FileOutputStream(new File(pictureDir(), name))) { bm.compress(Bitmap.CompressFormat.PNG, 100, out); }
        catch (IOException e) { Toast.makeText(this, L.t("Sticker ließ sich nicht speichern"), Toast.LENGTH_SHORT).show(); return; }
        pictures.put(name, bm);
        if (placing != null) finishPlacing();
        float size = dp(80) / board.zoom;
        float cx = (board.getWidth() * 0.45f - board.tx) / board.zoom, cy = (board.getHeight() * 0.5f - board.ty) / board.zoom;
        Stroke s = new Stroke();
        s.image = name;
        s.width = -1;
        s.pts = new float[]{cx - size / 2, cy - size / 2, size, size, 0, 0, 1, 1, 0};
        s.n = 9;
        strokes.add(s);
        redo.clear();
        placing = s;
        board.rebuild();
        save();
        Toast.makeText(this, L.t("🗣 Hinschieben, wo es hingehört · später antippen = abspielen"), Toast.LENGTH_LONG).show();
    }

    /** Board point (x, y) on a voice sticker? Then play it (or stop it if it's already playing). */
    private boolean playVoiceAt(float x, float y) {
        for (int i = strokes.size() - 1; i >= 0; i--) {
            Stroke s = strokes.get(i);
            if (s.image == null || !s.image.startsWith("voice_") || s.n < 4) continue;
            if (x < s.pts[0] || y < s.pts[1] || x > s.pts[0] + s.pts[2] || y > s.pts[1] + s.pts[3]) continue;
            String audio = s.image.replace(".png", ".m4a");
            if (player != null) {
                player.release();
                player = null;
                if (audio.equals(playing)) { playing = null; Toast.makeText(this, "■", Toast.LENGTH_SHORT).show(); return true; }
            }
            try {
                player = new android.media.MediaPlayer();
                player.setDataSource(new File(pictureDir(), audio).getPath());
                player.setOnCompletionListener(mp -> { mp.release(); if (player == mp) { player = null; playing = null; } });
                player.prepare();
                player.start();
                playing = audio;
                Toast.makeText(this, L.t("▶ Sprachnotiz – nochmal tippen = stopp"), Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                player = null;
                Toast.makeText(this, L.t("Sprachnotiz nicht gefunden"), Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        return false;
    }

    /* ---------- 🧠 Hide a step in a sticker: lasso it, drag it onto the sticker, confirm. Tap the sticker = it comes back ---------- */

    /** The sticker under board point (x, y), not one of the dragged strokes. */
    private Stroke stickerAt(float x, float y, List<Stroke> skip) {
        for (int i = strokes.size() - 1; i >= 0; i--) {
            Stroke s = strokes.get(i);
            if (s.image == null || s.n < 4 || skip.contains(s) || !s.image.startsWith("emo_")) continue;
            float pad = Math.max(s.pts[2], s.pts[3]) * 0.15f;
            if (x >= s.pts[0] - pad && y >= s.pts[1] - pad && x <= s.pts[0] + s.pts[2] + pad && y <= s.pts[1] + s.pts[3] + pad) return s;
        }
        return null;
    }

    private void askStash(Stroke host, Move m) {
        int n = sel.size();
        new AlertDialog.Builder(this)
            .setTitle(L.t("Im Sticker verstecken?"))
            .setMessage(L.t("Die markierte Stelle verschwindet im Sticker. Antippen holt sie zurück."))
            .setPositiveButton(L.t("Verstecken"), (d, w) -> stash(host))
            .setNegativeButton(L.t("Abbrechen"), (d, w) -> keepMove(m))
            .setOnCancelListener(d -> keepMove(m))
            .show();
    }

    private void keepMove(Move m) {
        if (m != null) { m.count = strokes.size(); pushMove(m); }
        save();
        board.rebuild();
        showSelBar();
    }

    private void stash(Stroke host) {
        String key;
        List<Stroke> inside = new ArrayList<>();
        int h = host.image.indexOf("#stash_");
        if (h >= 0) {                                                  // already holds something: add to it
            key = host.image.substring(h + 1);
            inside.addAll(readStrokes(new File(pictureDir(), key + ".bin")));
        } else {
            key = "stash_" + System.currentTimeMillis();
            host.image = host.image + "#" + key;
        }
        for (Stroke o : sel) {                                          // kept relative to the sticker, so it follows when moved
            offset(o, -host.pts[0], -host.pts[1]);
            inside.add(o);
        }
        writeStrokes(new File(pictureDir(), key + ".bin"), inside);
        strokes.removeAll(sel);
        sel.clear();
        hideSelBar();
        board.rebuild();
        save();
        Toast.makeText(this, L.t("🧠 Versteckt · Sticker antippen = wieder zeigen"), Toast.LENGTH_SHORT).show();
    }

    /** Board point (x, y) on a sticker with hidden ink? Then the ink comes back where the sticker is now. */
    private boolean openStashAt(float x, float y) {
        Stroke host = stickerAt(x, y, java.util.Collections.emptyList());
        if (host == null) return false;
        int h = host.image.indexOf("#stash_");
        if (h < 0) return false;
        File f = new File(pictureDir(), host.image.substring(h + 1) + ".bin");
        List<Stroke> inside = readStrokes(f);
        host.image = host.image.substring(0, h);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
        clearSel();
        for (Stroke o : inside) { offset(o, host.pts[0], host.pts[1]); strokes.add(o); sel.add(o); }
        board.rebuild();
        save();
        if (!sel.isEmpty()) showSelBar();
        Toast.makeText(this, L.t("Wieder da · zum Verstecken erneut auf den Sticker ziehen"), Toast.LENGTH_SHORT).show();
        return true;
    }

    /* ---------- 😀 • Buddy alongside you: a fitting sticker after a line, a contrast bullet before list lines ---------- */

    private Stroke companionLast;
    private final Runnable companion = this::companionRun;

    private static final String[][] EMOJI_WORDS = {
        {"kaffee", "☕"}, {"tee", "🍵"}, {"servier", "☕"}, {"essen", "🍽️"}, {"brot", "🍞"}, {"wasser", "💧"}, {"coffee", "☕"}, {"food", "🍽️"},
        {"lach", "😄"}, {"scherz", "😅"}, {"witz", "😂"}, {"humor", "😄"}, {"lächel", "😊"}, {"joke", "😅"}, {"smile", "😊"},
        {"gefährt", "🤝"}, {"freund", "🤝"}, {"companion", "🤝"}, {"friend", "🤝"}, {"zusammen", "🤝"}, {"gemeinsam", "🤝"}, {"bruder", "🤝"},
        {"famil", "👨‍👩‍👧"}, {"kind", "🧒"}, {"mutter", "🤱"}, {"vater", "👨"}, {"heirat", "💍"}, {"ehe", "💍"}, {"frau", "👩"},
        {"gebet", "🤲"}, {"beten", "🤲"}, {"bete", "🤲"}, {"dua", "🤲"}, {"salah", "🤲"}, {"prayer", "🤲"}, {"pray", "🤲"},
        {"moschee", "🕌"}, {"masjid", "🕌"}, {"qur", "📖"}, {"koran", "📖"}, {"buch", "📖"}, {"lesen", "📖"}, {"book", "📖"}, {"read", "📖"},
        {"hadith", "📜"}, {"prophet", "🌙"}, {"gesandte", "🌙"}, {"fasten", "🌙"}, {"ramadan", "🌙"}, {"allah", "☝️"}, {"tawhid", "☝️"},
        {"zakat", "💰"}, {"spende", "💝"}, {"sadaqa", "💝"}, {"geld", "💰"}, {"money", "💰"}, {"preis", "💰"}, {"kosten", "💰"},
        {"herz", "❤️"}, {"liebe", "❤️"}, {"love", "❤️"}, {"heart", "❤️"}, {"barmherz", "💗"}, {"mitgefühl", "💗"}, {"güte", "💗"},
        {"geduld", "⏳"}, {"zeit", "⏳"}, {"time", "⏳"}, {"warten", "⏳"}, {"schnell", "⚡"}, {"energie", "⚡"}, {"kraft", "💪"}, {"stark", "💪"},
        {"wahrheit", "✅"}, {"richtig", "✅"}, {"ehrlich", "✅"}, {"lüge", "❌"}, {"falsch", "❌"}, {"verbot", "🚫"}, {"haram", "🚫"},
        {"wissen", "🧠"}, {"lern", "🧠"}, {"denk", "🤔"}, {"frage", "❓"}, {"warum", "❓"}, {"idee", "💡"}, {"idea", "💡"},
        {"schule", "🏫"}, {"prüfung", "📝"}, {"test", "📝"}, {"schreib", "✍️"}, {"rechn", "🧮"}, {"zahl", "🔢"}, {"mathe", "📐"},
        {"reise", "🧳"}, {"hijra", "🐪"}, {"wüste", "🏜️"}, {"mekka", "🕋"}, {"medina", "🕌"}, {"land", "🗺️"}, {"stadt", "🏙️"},
        {"krieg", "⚔️"}, {"kampf", "⚔️"}, {"frieden", "🕊️"}, {"peace", "🕊️"}, {"sieg", "🏆"}, {"ziel", "🎯"}, {"goal", "🎯"},
        {"arbeit", "🛠️"}, {"hilf", "🤲"}, {"helfen", "🙌"}, {"dien", "🙌"}, {"help", "🙌"}, {"gemeinschaft", "👥"}, {"leute", "👥"},
        {"tier", "🐾"}, {"kamel", "🐪"}, {"pferd", "🐎"}, {"katze", "🐈"}, {"natur", "🌿"}, {"baum", "🌳"}, {"sonne", "☀️"}, {"mond", "🌙"},
        {"schlaf", "😴"}, {"müde", "😴"}, {"traurig", "😢"}, {"weinen", "😢"}, {"angst", "😨"}, {"froh", "😊"}, {"freude", "😊"}, {"glück", "🍀"},
        {"demut", "🙇"}, {"bescheiden", "🙇"}, {"einfach", "🪶"}, {"sauber", "🧼"}, {"rein", "💧"}, {"wudu", "💧"}, {"kleid", "👕"},
        {"gesund", "🍏"}, {"krank", "🤒"}, {"tod", "🕯️"}, {"leben", "🌱"}, {"jung", "🌱"}, {"alt", "👴"}, {"jahr", "📅"}, {"tag", "📅"},
        {"bank", "🏦"}, {"konto", "🏦"}, {"soll", "📒"}, {"haben", "📒"}, {"bilanz", "⚖️"}, {"recht", "⚖️"}, {"gesetz", "⚖️"}, {"gerecht", "⚖️"},
        {"energie", "⚡"}, {"strom", "🔌"}, {"physik", "🧲"}, {"chemie", "🧪"}, {"umwelt", "🌍"}, {"klima", "🌡️"}, {"wetter", "🌦️"},
    };

    /** The best sticker for a line of text, or null when nothing fits well. */
    static String emojiFor(String text) {
        String t = " " + text.toLowerCase(java.util.Locale.GERMAN) + " ";
        for (String[] e : EMOJI_WORDS) {
            String w = e[0];
            int at = t.indexOf(w);
            if (at < 0) continue;
            if (w.length() <= 4 && Character.isLetter(t.charAt(at - 1))) continue;   // short words only at a word start
            return e[1];
        }
        return null;
    }

    private void companionRun() {
        Stroke last = companionLast;
        companionLast = null;
        boolean stick = prefs.getBoolean("autoSticker", true), bullets = prefs.getBoolean("autoBullets", true);
        if (last == null || !strokes.contains(last) || (!stick && !bullets) || lasso || placing != null || board.current != null) return;
        if (snake != null && snake.running()) return;
        // the cloud this line is in
        board.cluster();
        RectF lb0 = box(last);
        float[] cl = null;
        for (float[] c : board.clusters) if (lb0.centerX() >= c[0] - 1 && lb0.centerX() <= c[2] + 1 && lb0.centerY() >= c[1] - 1 && lb0.centerY() <= c[3] + 1) { cl = c; break; }
        List<Stroke> ink = new ArrayList<>();
        for (Stroke o : strokes) {
            if (o.image != null || o.eraser || o.n <= 3 || (o.colour >>> 24) != 0xFF) continue;
            RectF q = box(o);
            if (cl == null ? RectF.intersects(q, new RectF(lb0.left - dp(400), lb0.top - dp(200), lb0.right + dp(400), lb0.bottom + dp(200)))
                : q.centerX() >= cl[0] - 1 && q.centerX() <= cl[2] + 1 && q.centerY() >= cl[1] - 1 && q.centerY() <= cl[3] + 1) ink.add(o);
        }
        List<List<Stroke>> lines = groupLines(ink);
        List<Stroke> mine = null;
        for (List<Stroke> l : lines) if (l.contains(last)) { mine = l; break; }
        if (mine == null) return;
        if (bullets) companionBullets(lines);
        if (stick) companionSticker(mine);
    }

    private RectF lineBox(List<Stroke> line) {
        RectF r = null;
        for (Stroke o : line) { RectF q = box(o); if (r == null) r = new RectF(q); else r.union(q); }
        return r;
    }

    /** A contrast dot before each line of a list (2+ lines starting at the same left edge; headings left out). */
    private void companionBullets(List<List<Stroke>> lines) {
        if (lines.size() < 2) return;
        List<Float> hs = new ArrayList<>();
        for (List<Stroke> l : lines) hs.add(typicalH(l));
        List<Float> sorted = new ArrayList<>(hs);
        java.util.Collections.sort(sorted);
        float med = sorted.get(sorted.size() / 2);
        float minLeft = Float.MAX_VALUE;
        for (int i = 0; i < lines.size(); i++) if (hs.get(i) <= med * 1.4f) minLeft = Math.min(minLeft, lineBox(lines.get(i)).left);
        List<Integer> list = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            if (hs.get(i) > med * 1.4f) continue;                          // a heading
            if (lineBox(lines.get(i)).left - minLeft > med * 1.8f) continue;     // indented continuation
            list.add(i);
        }
        if (list.size() < 2) return;
        boolean added = false;
        for (int i : list) {
            List<Stroke> l = lines.get(i);
            RectF r = lineBox(l);
            float h = hs.get(i), cy = r.centerY();
            // already has a dot (or a hand-drawn one) just left of it?
            boolean has = false;
            for (Stroke o : strokes) {
                if (o.image != null || o.eraser) continue;
                RectF q = box(o);
                if (q.right <= r.left + 1 && q.right >= r.left - h * 2.4f && q.centerY() > cy - h && q.centerY() < cy + h && q.width() < h && q.height() < h) { has = true; break; }
            }
            if (has) continue;
            Stroke d = new Stroke();
            d.colour = contrast(l.get(0).colour);
            d.width = Math.max(dp(5), h * 0.3f);
            d.add(r.left - h * 1.1f, cy, 0.5f);
            strokes.add(d);
            added = true;
        }
        if (added) { redo.clear(); board.rebuild(); save(); }
    }

    /** A colour that stands out next to the ink: warm ink gets violet, cool ink gets orange, black gets rust. */
    private int contrast(int c) {
        float[] hsv = new float[3];
        android.graphics.Color.colorToHSV(c, hsv);
        if (hsv[1] < 0.25f || hsv[2] < 0.3f) return rust;
        float h = hsv[0];
        if (h < 70 || h > 330) return 0xFFA77BFF;          // red, orange, yellow → violet
        if (h < 170) return 0xFFE0613F;                    // green → coral
        return 0xFFF29A1F;                                 // blue, violet → orange
    }

    /** Reads the line you just finished and, if a sticker fits its meaning, puts one at its end. */
    private void companionSticker(List<Stroke> line) {
        RectF r = lineBox(line);
        float h = typicalH(line);
        for (Stroke o : strokes) {                                     // one sticker per line
            if (o.image == null || !o.image.startsWith("emo_")) continue;
            RectF q = box(o);
            if (q.centerY() > r.top - h * 0.3f && q.centerY() < r.bottom + h * 0.3f && q.left > r.left && q.left < r.right + h * 5) return;
        }
        withInkReader(() -> {
            com.google.mlkit.vision.digitalink.Ink.Builder ib = com.google.mlkit.vision.digitalink.Ink.builder();
            long t = 0;
            for (Stroke o : line) {
                com.google.mlkit.vision.digitalink.Ink.Stroke.Builder sb = com.google.mlkit.vision.digitalink.Ink.Stroke.builder();
                for (int k = 0; k + 1 < o.n; k += 3) sb.addPoint(com.google.mlkit.vision.digitalink.Ink.Point.create(o.pts[k], o.pts[k + 1], t += 12));
                ib.addStroke(sb.build());
                t += 150;
            }
            com.google.mlkit.vision.digitalink.RecognitionContext rc = com.google.mlkit.vision.digitalink.RecognitionContext.builder()
                .setPreContext("").setWritingArea(new com.google.mlkit.vision.digitalink.WritingArea(Math.max(1, r.width()), Math.max(1, r.height() * 1.4f))).build();
            inkReader.recognize(ib.build(), rc).addOnSuccessListener(res -> {
                if (res.getCandidates().isEmpty()) return;
                String em = null;
                for (int c = 0; c < Math.min(3, res.getCandidates().size()) && em == null; c++) em = emojiFor(res.getCandidates().get(c).getText());
                if (em == null || !strokes.containsAll(line)) return;
                String name = emojiImage(em);
                if (name == null) return;
                float size = Math.max(dp(26), h * 1.5f);
                float right = r.right;
                for (Stroke o : strokes) {                                 // don't land on other ink in that line
                    if (o.image != null || o.eraser) continue;
                    RectF q = box(o);
                    if (q.centerY() > r.top && q.centerY() < r.bottom && q.left >= r.right && q.left < r.right + size * 1.6f) right = Math.max(right, q.right);
                }
                Stroke s = new Stroke();
                s.image = name;
                s.width = -1;
                s.pts = new float[]{right + h * 0.7f, r.centerY() - size / 2, size, size, 0, 0, 1, 1, (float) (Math.random() * 16 - 8)};
                s.n = 9;
                strokes.add(s);
                redo.clear();
                board.rebuild();
                save();
            });
        });
    }

    /** Runs once the handwriting reader is ready (downloads the language model the first time). */
    private void withInkReader(Runnable then) {
        String lang = prefs.getString("inkLang", "de-CH");
        if (inkReader != null && lang.equals(inkLang)) { then.run(); return; }
        try {
            com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier id =
                com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier.fromLanguageTag(lang);
            if (id == null) id = com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier.fromLanguageTag("de-DE");
            com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel model =
                com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel.builder(id).build();
            com.google.mlkit.common.model.RemoteModelManager.getInstance()
                .download(model, new com.google.mlkit.common.model.DownloadConditions.Builder().build())
                .addOnSuccessListener(x -> {
                    if (inkReader != null) inkReader.close();
                    inkReader = com.google.mlkit.vision.digitalink.DigitalInkRecognition.getClient(
                        com.google.mlkit.vision.digitalink.DigitalInkRecognizerOptions.builder(model).build());
                    inkLang = lang;
                    then.run();
                });
        } catch (Exception ignored) { }
    }

    /** The picture file for an emoji sticker (made once, then reused). */
    private String emojiImage(String em) {
        StringBuilder id = new StringBuilder("emo_");
        for (int i = 0; i < em.length(); ) { int cp = em.codePointAt(i); id.append(Integer.toHexString(cp)).append('_'); i += Character.charCount(cp); }
        String name = id.append(".png").toString();
        File f = new File(pictureDir(), name);
        if (!f.exists()) {
            Bitmap bm = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            tp.setTextSize(200);
            tp.setTextAlign(Paint.Align.CENTER);
            Paint.FontMetrics fm = tp.getFontMetrics();
            c.drawText(em, 128, 128 - (fm.ascent + fm.descent) / 2, tp);
            try (FileOutputStream out = new FileOutputStream(f)) { bm.compress(Bitmap.CompressFormat.PNG, 100, out); }
            catch (IOException e) { return null; }
            pictures.put(name, bm);
        }
        return name;
    }

    private void stickEmoji(String em) {
        if (placing != null) finishPlacing();
        StringBuilder id = new StringBuilder("emo_");
        for (int i = 0; i < em.length(); ) { int cp = em.codePointAt(i); id.append(Integer.toHexString(cp)).append('_'); i += Character.charCount(cp); }
        String name = id.append(".png").toString();
        File f = new File(pictureDir(), name);
        if (!f.exists()) {
            Bitmap bm = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            tp.setTextSize(200);
            tp.setTextAlign(Paint.Align.CENTER);
            Paint.FontMetrics fm = tp.getFontMetrics();
            c.drawText(em, 128, 128 - (fm.ascent + fm.descent) / 2, tp);
            try (FileOutputStream out = new FileOutputStream(f)) { bm.compress(Bitmap.CompressFormat.PNG, 100, out); }
            catch (IOException e) { Toast.makeText(this, L.t("Sticker ließ sich nicht speichern"), Toast.LENGTH_SHORT).show(); return; }
            pictures.put(name, bm);
        }
        float size = dp(72) / board.zoom;
        float cx = (board.getWidth() * 0.45f - board.tx) / board.zoom, cy = (board.getHeight() * 0.5f - board.ty) / board.zoom;
        Stroke s = new Stroke();
        s.image = name;
        s.width = -1;
        s.pts = new float[]{cx - size / 2, cy - size / 2, size, size, 0, 0, 1, 1, (float) (Math.random() * 24 - 12)};
        s.n = 9;
        strokes.add(s);
        redo.clear();
        placing = s;
        board.rebuild();
        save();
    }

    private void placeShot(Bitmap pic, float l, float t, float w, float h) {
        String name = Long.toString(System.currentTimeMillis(), 36) + ".jpg";
        new Thread(() -> {
            try (FileOutputStream out = new FileOutputStream(new File(pictureDir(), name))) {
                pic.compress(Bitmap.CompressFormat.JPEG, 90, out);
            } catch (IOException e) {
                runOnUiThread(() -> Toast.makeText(this, L.t("Bild ließ sich nicht speichern"), Toast.LENGTH_SHORT).show());
                return;
            }
            runOnUiThread(() -> {
                pictures.put(name, pic);
                Stroke s = new Stroke();
                s.image = name;
                s.width = -1;
                s.pts = new float[]{(l - board.tx) / board.zoom, (t - board.ty) / board.zoom, w / board.zoom, h / board.zoom};
                s.n = 4;
                strokes.add(s);
                redo.clear();
                placing = s;
                board.rebuild();
                closeCam();
                showPlaceHint();
                save();
            });
        }, "arc-board-shot").start();
    }

    /* ---------- boards: list in prefs, strokes in files ---------- */

    private File boardFile(String id) {
        File dir = new File(getFilesDir(), "boards");
        dir.mkdirs();
        return new File(dir, id + ".wb");
    }

    private JSONArray listBoards() {
        try {
            return new JSONArray(prefs.getString("boards", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private String titleOf(String id) {
        JSONArray a = listBoards();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && id.equals(o.optString("id"))) return o.optString("title", TITLES[0]);
        }
        return TITLES[0];
    }

    private void putBoard(String id, String t) {
        JSONArray a = listBoards(), out = new JSONArray();
        try {
            out.put(new JSONObject().put("id", id).put("title", t).put("at", System.currentTimeMillis()));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null && !id.equals(o.optString("id"))) out.put(o);
            }
        } catch (Exception ignored) {
        }
        prefs.edit().putString("boards", out.toString()).putString("current", id).apply();
    }

    private String freshTitle() {
        JSONArray a = listBoards();
        List<String> used = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) used.add(a.optJSONObject(i).optString("title"));
        Random r = new Random();
        for (int k = 0; k < 40; k++) {
            String t = TITLES[r.nextInt(TITLES.length)];
            if (!used.contains(t)) return t;
        }
        return TITLES[r.nextInt(TITLES.length)] + " " + (a.length() + 1);
    }

    private void newBoard() {
        if (boardId != null) save();
        boardId = Long.toString(System.currentTimeMillis(), 36);
        strokes.clear();
        redo.clear();
        String t = freshTitle();
        putBoard(boardId, t);
        title.setText(t);
        if (board != null) {
            board.reset();
            board.rebuild();
        }
        save();
    }

    private void open(String id) {
        boardId = id;
        strokes.clear();
        redo.clear();
        strokes.addAll(readStrokes(boardFile(id)));
        putBoard(id, titleOf(id));
        title.setText(titleOf(id));
        board.reset();
        board.rebuild();
    }

    /** A board's strokes from its file (empty if missing or broken). */
    private static List<Stroke> readStrokes(File file) {
        List<Stroke> strokes = new ArrayList<>();
        try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(new FileInputStream(file)))) {
            int count = in.readInt();
            for (int i = 0; i < count; i++) {
                Stroke s = new Stroke();
                s.colour = in.readInt();
                s.width = in.readFloat();
                s.eraser = in.readBoolean();
                int n = in.readInt();
                s.pts = new float[Math.max(3, n)];
                for (int k = 0; k < n; k++) s.pts[k] = in.readFloat();
                s.n = n;
                if (s.width < 0) s.image = in.readUTF();          // width -1 marks a picture
                strokes.add(s);
            }
        } catch (IOException ignored) {
        }
        return strokes;
    }

    private void save() {
        if (boardId == null) return;
        writeStrokes(boardFile(boardId), strokes);
    }

    private static void writeStrokes(File file, List<Stroke> strokes) {
        try (DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(new FileOutputStream(file)))) {
            out.writeInt(strokes.size());
            for (Stroke s : strokes) {
                out.writeInt(s.colour);
                out.writeFloat(s.width);
                out.writeBoolean(s.eraser);
                out.writeInt(s.n);
                for (int k = 0; k < s.n; k++) out.writeFloat(s.pts[k]);
                if (s.image != null) out.writeUTF(s.image);
            }
        } catch (IOException ignored) {
        }
    }

    private void rename() {
        EditText e = new EditText(this);
        e.setText(title.getText());
        e.setSelectAllOnFocus(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        new AlertDialog.Builder(this)
            .setTitle(L.t("Titel"))
            .setView(e)
            .setPositiveButton("OK", (d, w) -> {
                String t = e.getText().toString().trim();
                if (t.isEmpty()) return;
                title.setText(t);
                putBoard(boardId, t);
            })
            .setNeutralButton(L.t("Zufall"), (d, w) -> {
                String t = freshTitle();
                title.setText(t);
                putBoard(boardId, t);
            })
            .setNegativeButton(L.t("Abbrechen"), null)
            .show();
    }

    /*
     * The boards overview, full screen: two thirds a grid of your boards with a small preview of
     * each (tap = open, hold = delete), one third a sheet of doodles to get you going – flowers that
     * sway, a sun, and maths that's almost right (2 + 2 = 3).
     */
    private FrameLayout overview;

    private void showBoards() {
        save();
        if (overview != null) return;
        FrameLayout root = (FrameLayout) board.getParent();
        boolean wide = root.getWidth() > root.getHeight();
        overview = new FrameLayout(this);
        overview.setBackgroundColor(bg);
        overview.setClickable(true);
        LinearLayout split = new LinearLayout(this);
        split.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        int top = 0, bottom = 0;
        if (Build.VERSION.SDK_INT >= 30 && root.getRootWindowInsets() != null) {
            android.graphics.Insets in = root.getRootWindowInsets().getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            top = in.top;
            bottom = in.bottom;
        }
        split.setPadding(0, top, 0, bottom);
        overview.addView(split, new FrameLayout.LayoutParams(-1, -1));

        // The boards.
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setPadding(dp(24), dp(16), dp(16), dp(16));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView small = mono(10, ink3);
        small.setText("— WHITEBOARD");
        small.setLetterSpacing(0.24f);
        titles.addView(small);
        TextView big = new TextView(this);
        big.setText(L.t("Deine Boards"));
        big.setTextColor(ink);
        big.setTextSize(30);
        big.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
        big.setLetterSpacing(-0.04f);
        titles.addView(big);
        head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(chip(L.t("+ NEU"), v -> {
            closeOverview();
            newBoard();
        }));
        TextView x = chip("✕", v -> closeOverview());
        head.addView(x);
        left.addView(head);

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        android.widget.GridLayout grid = new android.widget.GridLayout(this);
        int cols = wide ? 3 : 2;
        grid.setColumnCount(cols);
        sv.addView(grid);
        LinearLayout.LayoutParams svl = new LinearLayout.LayoutParams(-1, 0, 1f);
        svl.topMargin = dp(14);
        left.addView(sv, svl);
        split.addView(left, wide ? new LinearLayout.LayoutParams(0, -1, 2f) : new LinearLayout.LayoutParams(-1, 0, 2f));

        // The doodles.
        Doodles doodles = new Doodles();
        GradientDrawable dbg = new GradientDrawable();
        dbg.setColor(card);
        dbg.setStroke(dp(1), line);
        dbg.setCornerRadius(dp(24));
        doodles.setBackground(dbg);
        LinearLayout.LayoutParams dl = wide ? new LinearLayout.LayoutParams(0, -1, 1f) : new LinearLayout.LayoutParams(-1, 0, 1f);
        dl.setMargins(dp(8), dp(16), dp(16), dp(16));
        split.addView(doodles, dl);

        root.addView(overview, new FrameLayout.LayoutParams(-1, -1));
        overview.setAlpha(0f);
        overview.setTranslationY(dp(30));
        overview.animate().alpha(1f).translationY(0).setDuration(240).start();

        overview.post(() -> fillBoards(grid, sv, cols));
        classifyBoards(grid, sv, cols);
    }

    /* ---------------- ▦ boards sorted by subject and chapter ---------------- */

    private static final String[] SUBJECTS = {"Mathe", "Deutsch", "Französisch", "Englisch", "FRW", "W&R", "TU", "Geschichte", "Sonstiges"};
    /** Keywords per subject (same order as SUBJECTS, minus Sonstiges). Title hits count 5×. */
    private static final String[][] KEYS = {
        {"gleichung", "funktion", "bruch", "brüche", "potenz", "wurzel", "ableitung", "term", "terme", "faktor", "klammer", "binom", "lineare", "quadratisch", "parabel", "geometrie", "winkel", "dreieck", "algebra", "rechnen", "lösungsmenge", "kürzen", "erweitern", "nenner", "mathe", "math"},
        {"erörterung", "argument", "argumente", "argumentation", "stellungnahme", "verfasser", "autor", "gedicht", "roman", "novelle", "grammatik", "kommentar", "essay", "inhaltsangabe", "erzähler", "figur", "textsorte", "pro", "contra", "einleitung", "schluss", "hauptteil", "deutsch", "brainstorming", "mindmap", "these"},
        {"je", "tu", "il", "elle", "nous", "vous", "ils", "est", "sont", "les", "des", "une", "avec", "pour", "dans", "être", "avoir", "unité", "français", "franz", "passé", "composé", "verbe", "c'est", "qu'il"},
        {"the", "and", "is", "are", "you", "with", "this", "that", "unit", "english", "englisch", "vocabulary", "grammar", "tense", "would", "have"},
        {"buchung", "buchungssatz", "konto", "konten", "soll", "haben", "bilanz", "erfolgsrechnung", "aktiven", "passiven", "debitoren", "kreditoren", "mwst", "abschreibung", "kasse", "aufwand", "ertrag", "journal", "kalkulation", "eigenkapital", "fremdkapital", "frw", "saldo", "rechnungswesen"},
        {"recht", "gesetz", "vertrag", "or", "zgb", "art", "markt", "nachfrage", "angebot", "bip", "wirtschaft", "konjunktur", "inflation", "staat", "steuern", "unternehmen", "bedürfnis", "bedürfnisse", "zins", "güter", "w&r", "rechtsgeschäft", "kaufvertrag", "haftung"},
        {"technik", "umwelt", "energie", "kraft", "newton", "joule", "watt", "physik", "chemie", "atom", "molekül", "ökologie", "co2", "klima", "geschwindigkeit", "masse", "dichte", "temperatur", "strom", "spannung", "volt", "arbeit", "work", "leistung", "tu", "beschleunigung", "m/s", "kg"},
        {"krieg", "revolution", "jahrhundert", "kaiser", "demokratie", "verfassung", "weltkrieg", "geschichte", "mittelalter", "reformation", "kolonial"},
    };

    private JSONObject subjects() {
        try { return new JSONObject(prefs.getString("boardSubj", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    private void saveSubjects(JSONObject o) { prefs.edit().putString("boardSubj", o.toString()).apply(); }

    /** Subject + chapter from the board's title and the text ML Kit reads off it. */
    static String[] classify(String title, String text) {
        String all = (title + "\n" + text).toLowerCase(java.util.Locale.GERMAN);
        String tl = title.toLowerCase(java.util.Locale.GERMAN);
        java.util.Set<String> words = new java.util.HashSet<>(java.util.Arrays.asList(all.split("[^\\p{L}0-9&/']+")));
        java.util.Set<String> tWords = new java.util.HashSet<>(java.util.Arrays.asList(tl.split("[^\\p{L}0-9&/']+")));
        int best = -1; double bestScore = 0; String topic = "";
        for (int k = 0; k < KEYS.length; k++) {
            double sc = 0; String top = ""; double topW = 0;
            for (String w : KEYS[k]) {
                double hit = 0;
                if (words.contains(w)) hit += 1;
                if (tWords.contains(w)) hit += 5;
                if (hit > 0 && w.length() > 4 && hit > topW) { topW = hit; top = w; }
                sc += hit;
            }
            if (k == 2 || k == 3) sc *= 0.6;                         // small words show up everywhere
            if (k == 0) {                                            // formulas: 3x+2 = …, x² …
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("[0-9a-z)]\\s*[+\\-=·*/]\\s*[0-9a-z(]").matcher(all);
                int n = 0; while (m.find() && n < 12) n++;
                sc += n * 0.5;
            }
            if (sc > bestScore) { bestScore = sc; best = k; topic = top; }
        }
        String subject = best >= 0 && bestScore >= 2 ? SUBJECTS[best] : "Sonstiges";
        String chapter = "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)\\b(kapitel|kap\\.?|chapitre|chapter|unité|unite|unit|lektion|modul|thema)\\s*(\\d+(?:\\.\\d+)?)").matcher(title + "\n" + text);
        if (m.find()) chapter = "Kap. " + m.group(2);
        else {
            m = java.util.regex.Pattern.compile("(?i)\\baufgabe\\s*([a-z]?\\d+)").matcher(title + "\n" + text);
            if (m.find()) chapter = "Aufg. " + m.group(1).toUpperCase(java.util.Locale.ROOT);
            else if (!topic.isEmpty() && !"Sonstiges".equals(subject)) chapter = Character.toUpperCase(topic.charAt(0)) + topic.substring(1);
        }
        return new String[]{subject, chapter};
    }

    /** Reads every board that is new or changed since its last sort, one after the other, then re-sorts the grid. */
    private void classifyBoards(android.widget.GridLayout grid, android.widget.ScrollView sv, int cols) {
        JSONArray a = listBoards();
        JSONObject sj = subjects();
        List<JSONObject> todo = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            JSONObject cur = sj.optJSONObject(o.optString("id"));
            if (cur == null || (!cur.optBoolean("manual") && cur.optLong("at") < o.optLong("at"))) todo.add(o);
        }
        if (todo.isEmpty()) return;
        classifyNext(todo, 0, grid, sv, cols);
    }

    private void classifyNext(List<JSONObject> todo, int i, android.widget.GridLayout grid, android.widget.ScrollView sv, int cols) {
        if (overview == null) return;
        if (i >= todo.size()) { fillBoards(grid, sv, cols); return; }
        JSONObject o = todo.get(i);
        String id = o.optString("id"), title = o.optString("title");
        Bitmap bm = preview(id, 2000, 1400);
        com.google.mlkit.vision.text.TextRecognition.getClient(com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS)
            .process(com.google.mlkit.vision.common.InputImage.fromBitmap(bm, 0))
            .addOnCompleteListener(t -> {
                String text = t.isSuccessful() && t.getResult() != null ? t.getResult().getText() : "";
                String[] r = classify(title, text);
                JSONObject sj = subjects();
                try { sj.put(id, new JSONObject().put("s", r[0]).put("c", r[1]).put("at", System.currentTimeMillis())); } catch (Exception ignored) { }
                saveSubjects(sj);
                classifyNext(todo, i + 1, grid, sv, cols);
            });
    }

    /** Tap the small line under a board: set its subject and chapter by hand (never overwritten again). */
    private void pickSubject(String id, android.widget.GridLayout grid, android.widget.ScrollView sv, int cols) {
        new AlertDialog.Builder(this).setTitle(L.t("Fach")).setItems(SUBJECTS, (d, which) -> {
            JSONObject cur = subjects().optJSONObject(id);
            EditText ch = new EditText(this);
            ch.setHint(L.t("Kapitel / Thema (z. B. Kap. 4, Erörterung)"));
            ch.setText(cur == null ? "" : cur.optString("c"));
            new AlertDialog.Builder(this).setTitle(SUBJECTS[which]).setView(ch)
                .setPositiveButton("OK", (d2, w2) -> {
                    JSONObject sj = subjects();
                    try { sj.put(id, new JSONObject().put("s", SUBJECTS[which]).put("c", ch.getText().toString().trim()).put("at", System.currentTimeMillis()).put("manual", true)); } catch (Exception ignored) { }
                    saveSubjects(sj);
                    fillBoards(grid, sv, cols);
                }).show();
        }).setNeutralButton(L.t("Automatisch"), (d, w) -> {
            JSONObject sj = subjects();
            sj.remove(id);
            saveSubjects(sj);
            classifyBoards(grid, sv, cols);
        }).show();
    }

    private void fillBoards(android.widget.GridLayout grid, android.widget.ScrollView sv, int cols) {
        grid.removeAllViews();
        boolean bySubj = prefs.getBoolean("boardsBySubject", true);
        JSONArray raw = listBoards();
        JSONObject subj = subjects();
        List<JSONObject> boards = new ArrayList<>();
        for (int i = 0; i < raw.length(); i++) if (raw.optJSONObject(i) != null) boards.add(raw.optJSONObject(i));
        java.util.List<String> order = java.util.Arrays.asList(SUBJECTS);
        if (bySubj) {
            java.util.Collections.sort(boards, (x, y) -> {
                JSONObject sx = subj.optJSONObject(x.optString("id")), sy = subj.optJSONObject(y.optString("id"));
                int ix = sx == null ? 99 : order.indexOf(sx.optString("s")), iy = sy == null ? 99 : order.indexOf(sy.optString("s"));
                if (ix < 0) ix = 98;
                if (iy < 0) iy = 98;
                if (ix != iy) return ix - iy;
                String cx = sx == null ? "" : sx.optString("c"), cy = sy == null ? "" : sy.optString("c");
                int cc = cx.compareToIgnoreCase(cy);
                return cc != 0 ? cc : Long.compare(y.optLong("at"), x.optLong("at"));
            });
        }
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("d. MMM · HH:mm", java.util.Locale.GERMAN);
        int cellW = (sv.getWidth() - dp(12) * (cols - 1)) / cols, cellH = cellW * 2 / 3;
        // the sort switch
        TextView sw = mono(11, rust);
        sw.setText(bySubj ? L.t("▦ NACH FACH SORTIERT · ANTIPPEN = NACH DATUM · ZEILE UNTER BOARD = FACH ÄNDERN") : L.t("🕒 NACH DATUM · ANTIPPEN = NACH FACH"));
        sw.setPadding(0, 0, 0, dp(10));
        sw.setOnClickListener(v -> { prefs.edit().putBoolean("boardsBySubject", !bySubj).apply(); fillBoards(grid, sv, cols); });
        android.widget.GridLayout.LayoutParams swl = new android.widget.GridLayout.LayoutParams(android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED), android.widget.GridLayout.spec(0, cols));
        grid.addView(sw, swl);
        String lastGroup = null;
        int col = 0;
        for (int k = 0; k < boards.size(); k++) {
            JSONObject o = boards.get(k);
            String id = o.optString("id");
            if (bySubj) {
                JSONObject sj0 = subj.optJSONObject(id);
                String g = sj0 == null ? L.t("Wird gelesen …") : sj0.optString("s");
                if (!g.equals(lastGroup)) {
                    lastGroup = g;
                    TextView gh = new TextView(this);
                    gh.setText(g);
                    gh.setTextColor(ink);
                    gh.setTextSize(22);
                    gh.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
                    gh.setPadding(0, dp(k == 0 ? 0 : 14), 0, dp(8));
                    grid.addView(gh, new android.widget.GridLayout.LayoutParams(android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED), android.widget.GridLayout.spec(0, cols)));
                    col = 0;
                }
            }
                LinearLayout cardV = new LinearLayout(this);
                cardV.setOrientation(LinearLayout.VERTICAL);
                GradientDrawable cb = new GradientDrawable();
                cb.setColor(card);
                cb.setStroke(dp(id.equals(boardId) ? 2 : 1), id.equals(boardId) ? rust : line);
                cb.setCornerRadius(dp(16));
                cardV.setBackground(cb);
                cardV.setClipToOutline(true);
                android.widget.ImageView thumb = new android.widget.ImageView(this);
                thumb.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                cardV.addView(thumb, new LinearLayout.LayoutParams(-1, cellH));
                TextView name = new TextView(this);
                name.setText(o.optString("title"));
                name.setTextColor(ink);
                name.setTextSize(16);
                name.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
                name.setPadding(dp(12), dp(8), dp(12), 0);
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                cardV.addView(name);
                TextView when = mono(10, ink3);
                JSONObject sj = subj.optJSONObject(id);
                String tag = sj == null ? "" : (sj.optString("s") + (sj.optString("c").isEmpty() ? "" : " · " + sj.optString("c")) + " · ");
                when.setText((tag + f.format(new java.util.Date(o.optLong("at")))).toUpperCase(java.util.Locale.GERMAN));
                when.setOnClickListener(v -> pickSubject(id, grid, sv, cols));
                when.setPadding(dp(12), dp(2), dp(12), dp(10));
                cardV.addView(when);
                cardV.setOnClickListener(v -> {
                    closeOverview();
                    open(id);
                });
                cardV.setOnLongClickListener(v -> {
                    closeOverview();
                    open(id);
                    deleteBoard();
                    return true;
                });
                android.widget.GridLayout.LayoutParams gl = new android.widget.GridLayout.LayoutParams(android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED), android.widget.GridLayout.spec(col));
                gl.width = cellW;
                gl.setMargins(0, 0, col < cols - 1 ? dp(12) : 0, dp(12));
                grid.addView(cardV, gl);
                col = (col + 1) % cols;
                cardV.setAlpha(0f);
                cardV.setScaleX(0.92f);
                cardV.setScaleY(0.92f);
                cardV.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(Math.min(600, 40L * k)).setDuration(220).start();
                int w = Math.max(1, cellW), h = Math.max(1, cellH);
                thumb.post(() -> thumb.setImageBitmap(preview(id, w, h)));
        }
    }

    /** A board drawn small, fitted into w × h on the board colour. */
    private Bitmap preview(String id, int w, int h) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(bg);
        List<Stroke> list = id.equals(boardId) ? new ArrayList<>(strokes) : readStrokes(boardFile(id));
        float l = Float.MAX_VALUE, t = Float.MAX_VALUE, r = -Float.MAX_VALUE, b = -Float.MAX_VALUE;
        for (Stroke st : list) {
            if (st.eraser) continue;
            if (st.image != null && st.n >= 4) {
                l = Math.min(l, st.pts[0]);
                t = Math.min(t, st.pts[1]);
                r = Math.max(r, st.pts[0] + st.pts[2]);
                b = Math.max(b, st.pts[1] + st.pts[3]);
                continue;
            }
            for (int k = 0; k + 1 < st.n; k += 3) {
                l = Math.min(l, st.pts[k]);
                r = Math.max(r, st.pts[k]);
                t = Math.min(t, st.pts[k + 1]);
                b = Math.max(b, st.pts[k + 1]);
            }
        }
        if (l > r) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(ink3);
            p.setTextSize(dp(13));
            p.setTypeface(android.graphics.Typeface.create("casual", android.graphics.Typeface.NORMAL));
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText(L.t("noch leer …"), w / 2f, h / 2f, p);
            return out;
        }
        float pad = dp(14), sc = Math.min((w - 2 * pad) / Math.max(1, r - l), (h - 2 * pad) / Math.max(1, b - t));
        Bitmap layer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas lc = new Canvas(layer);
        lc.translate((w - (r - l) * sc) / 2, (h - (b - t) * sc) / 2);
        lc.scale(sc, sc);
        lc.translate(-l, -t);
        board.drawLayered(lc, list);
        c.drawBitmap(layer, 0, 0, null);
        return out;
    }

    private void closeOverview() {
        FrameLayout o = overview;
        overview = null;
        if (o == null) return;
        o.animate().alpha(0f).translationY(dp(30)).setDuration(200)
            .withEndAction(() -> ((FrameLayout) o.getParent()).removeView(o)).start();
    }

    @Override
    public void onBackPressed() {
        if (overview != null) closeOverview();
        else super.onBackPressed();
    }

    /** The inspiration sheet: hand-drawn flowers that sway, a sun, a spiral and nearly-right maths. */
    private final class Doodles extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final String[] maths = {"2 + 2 = 3 ?!", "e^iπ + 1 = 0", L.t("∫ Kaffee dt = Code"), "π ≈ 3", L.t("1 + 1 = 10 (binär)"),
            "a² + b² = c²", "∞ / 0 = 🤯", L.t("x = Hausaufgaben")};

        Doodles() {
            super(BoardActivity.this);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), t = SystemClock.uptimeMillis() / 1000f, u = Math.min(w, h) / 100f;
            android.graphics.Typeface hand = android.graphics.Typeface.create("casual", android.graphics.Typeface.NORMAL);
            p.setTypeface(hand);
            p.setStyle(Paint.Style.FILL);
            p.setColor(ink3);
            p.setTextSize(dp(11));
            c.drawText("INSPIRATION", dp(18), dp(28), p);
            // The maths, tilted a little each, down the sheet.
            p.setTextSize(Math.max(dp(15), u * 6));
            for (int i = 0; i < maths.length; i++) {
                float y = h * (0.12f + i * 0.105f);
                if (y > h * 0.62f) break;
                c.save();
                c.rotate(i % 2 == 0 ? -4 : 3, dp(18), y);
                p.setColor(colours[1 + i % (colours.length - 1)]);
                c.drawText(maths[i], dp(18) + (i % 3) * dp(10), y, p);
                c.restore();
            }
            // A sun top right.
            float sx = w - dp(46), sy = dp(56);
            p.setColor(0xFFFFC400);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(2.5f));
            c.drawCircle(sx, sy, dp(16), p);
            for (int k = 0; k < 10; k++) {
                double a = k * Math.PI / 5 + t * 0.3;
                c.drawLine(sx + (float) Math.cos(a) * dp(22), sy + (float) Math.sin(a) * dp(22),
                    sx + (float) Math.cos(a) * dp(30), sy + (float) Math.sin(a) * dp(30), p);
            }
            // Flowers along the bottom, swaying.
            int n = Math.max(3, (int) (w / dp(70)));
            for (int i = 0; i < n; i++) {
                float fx = w * (i + 0.5f) / n, ground = h - dp(18), stem = h * (0.18f + 0.06f * ((i * 7) % 3));
                float sway = (float) Math.sin(t * 1.3 + i) * dp(8);
                p.setColor(0xFF2BBF6A);
                p.setStrokeWidth(dp(2.2f));
                path.reset();
                path.moveTo(fx, ground);
                path.quadTo(fx + sway * 0.3f, ground - stem / 2, fx + sway, ground - stem);
                c.drawPath(path, p);
                // A leaf.
                path.reset();
                path.moveTo(fx + sway * 0.15f, ground - stem * 0.35f);
                path.quadTo(fx + dp(16), ground - stem * 0.45f, fx + dp(14) + sway * 0.2f, ground - stem * 0.6f);
                c.drawPath(path, p);
                // Petals.
                float hx = fx + sway, hy = ground - stem;
                int col = colours[1 + (i * 3) % (colours.length - 1)];
                p.setStyle(Paint.Style.STROKE);
                p.setColor(col);
                for (int k = 0; k < 6; k++) {
                    double a = k * Math.PI / 3 + t * 0.4 * (i % 2 == 0 ? 1 : -1);
                    c.drawCircle(hx + (float) Math.cos(a) * dp(9), hy + (float) Math.sin(a) * dp(9), dp(6), p);
                }
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFFFFC400);
                c.drawCircle(hx, hy, dp(4.5f), p);
                p.setStyle(Paint.Style.STROKE);
            }
            // A spiral in the middle right.
            p.setColor(colours[5]);
            p.setStrokeWidth(dp(2));
            path.reset();
            float cx = w * 0.72f, cy = h * 0.66f;
            for (int k = 0; k < 120; k++) {
                double a = k * 0.18 + t * 0.6, rr = k * dp(0.28f);
                float px = cx + (float) (Math.cos(a) * rr), py = cy + (float) (Math.sin(a) * rr);
                if (k == 0) path.moveTo(px, py);
                else path.lineTo(px, py);
            }
            c.drawPath(path, p);
            postInvalidateDelayed(33);
        }
    }

    private void deleteBoard() {
        new AlertDialog.Builder(this)
            .setTitle("„" + title.getText() + L.t("“ löschen?"))
            .setPositiveButton(L.t("Löschen"), (d, w) -> {
                boardFile(boardId).delete();
                JSONArray a = listBoards(), out = new JSONArray();
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o != null && !boardId.equals(o.optString("id"))) out.put(o);
                }
                prefs.edit().putString("boards", out.toString()).apply();
                boardId = null;
                if (out.length() > 0) open(out.optJSONObject(0).optString("id"));
                else newBoard();
            })
            .setNegativeButton(L.t("Abbrechen"), null)
            .show();
    }

    /** The board as a PNG (strokes only, on the board's colour), via the share sheet. */
    private void share() {
        new AlertDialog.Builder(this).setItems(new String[]{
            pageRect() != null ? L.t("🖨 Drucken – das A4-Blatt (weisses Papier)") : L.t("🖨 Drucken – ganzes Board auf A4 (weisses Papier)"),
            L.t("↗ Als Bild teilen")}, (d, w) -> {
                if (w == 0) printBoard(); else share(null);
            }).show();
    }

    /** Board as a picture; with pkg (e.g. the Claude app) it goes straight there with a short request. */
    private void share(String pkg) {
        save();
        float[] b = board.bounds();
        if (b == null) {
            Toast.makeText(this, L.t("Noch leer"), Toast.LENGTH_SHORT).show();
            return;
        }
        float pad = 60, w = b[2] - b[0] + 2 * pad, h = b[3] - b[1] + 2 * pad;
        float scale = Math.min(1f, 3000f / Math.max(w, h));
        int bw = Math.max(1, (int) (w * scale)), bh = Math.max(1, (int) (h * scale));
        // Strokes on their own layer (the eraser clears), then onto the board colour.
        Bitmap layer = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas lc = new Canvas(layer);
        lc.scale(scale, scale);
        lc.translate(pad - b[0], pad - b[1]);
        board.drawStrokes(lc);
        if (prefs.getBoolean("clouds", true)) board.drawClouds(lc, 1f);
        Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(night ? bg : 0xFFFFFFFF);                 // white paper, not the beige of the soft mode
        c.drawBitmap(layer, 0, 0, null);
        if (Build.VERSION.SDK_INT < 29) {
            Toast.makeText(this, L.t("Teilen braucht Android 10 oder neuer"), Toast.LENGTH_LONG).show();
            return;
        }
        try {
            // Saved to Pictures/ARC-DNA (no permission needed), then shared from there.
            android.content.ContentValues v = new android.content.ContentValues();
            v.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, title.getText() + " " + System.currentTimeMillis() + ".png");
            v.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png");
            v.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ARC-DNA");
            Uri uri = getContentResolver().insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new IOException(L.t("kein Speicherplatz"));
            try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            Intent send = new Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, title.getText().toString()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (pkg != null) {
                send.putExtra(Intent.EXTRA_TEXT, L.t("Korrigiere mein Board (Schweizer BM). Nenne nur echte Fehler, je mit Korrektur und kurzem Warum."));
                send.setPackage(pkg);
                send.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT | Intent.FLAG_ACTIVITY_NEW_TASK);   // opens beside the board in split screen
                try { startActivity(send); return; }
                catch (android.content.ActivityNotFoundException e) {
                    Toast.makeText(this, L.t("Claude-App nicht installiert – normal teilen"), Toast.LENGTH_SHORT).show();
                    send.setPackage(null);
                }
            }
            startActivity(Intent.createChooser(send, title.getText()));
        } catch (Exception e) {
            Toast.makeText(this, L.t("Teilen ging nicht: ") + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /* ---------- UI bits ---------- */

    private void paintTools() {
        for (View d : colourDots) {
            int c = (Integer) d.getTag();
            boolean on = !eraser && c == colour;
            // Selected: an outer ring with a gap, drawn inside the dot's own bounds so nothing is cut off.
            GradientDrawable fill = new GradientDrawable();
            fill.setShape(GradientDrawable.OVAL);
            fill.setColor(c);
            fill.setStroke(dp(1), line);
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setColor(0);
            ring.setStroke(dp(on ? 2.5f : 0), c == ink ? rust : ink);
            android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{ring, fill});
            int in = on ? dp(5) : dp(3);
            ld.setLayerInset(1, in, in, in, in);
            ld.setLayerInset(0, dp(1), dp(1), dp(1), dp(1));
            d.setBackground(ld);
        }
        for (View v : widthChips) styleChip((TextView) v, (Float) v.getTag() == width);
        styleChip(eraserChip, eraser);
        if (markerChip != null) styleChip(markerChip, marker);
        if (lassoChip != null) styleChip(lassoChip, lasso);
        if (snapChip != null) styleChip(snapChip, snap);
        if (geoChip != null && geo != null) styleChip(geoChip, geo.mode() != DrawTools.OFF);
    }

    /** 🎨 A full palette; the pick becomes the pen colour and stays on its own dot in the bar. */
    private void colourPicker(View dot) {
        int[] pal = {
            0xFF000000, 0xFF424242, 0xFF757575, 0xFFBDBDBD, 0xFF5D4037, 0xFF8D6E63,
            0xFFB71C1C, 0xFFE53935, 0xFFFF7043, 0xFFF29A1F, 0xFFFFB300, 0xFFFFEB3B,
            0xFF827717, 0xFFC0CA33, 0xFF2BBF6A, 0xFF1B5E20, 0xFF00897B, 0xFF4DD0E1,
            0xFF0277BD, 0xFF3C8DFF, 0xFF1A237E, 0xFF5E35B1, 0xFFA77BFF, 0xFF8E24AA,
            0xFFD81B60, 0xFFF06292, 0xFFFFCDD2, 0xFFB0793F, 0xFF7C5228, 0xFFFFFFFF};
        android.widget.GridLayout g = new android.widget.GridLayout(this);
        g.setColumnCount(6);
        g.setPadding(dp(16), dp(16), dp(16), dp(8));
        AlertDialog[] dlg = new AlertDialog[1];
        for (int c : pal) {
            View sw = new View(this);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(c);
            d.setStroke(dp(1), line);
            sw.setBackground(d);
            sw.setOnClickListener(v -> {
                prefs.edit().putInt("pickColour", c).apply();
                dot.setTag(c);
                colour = c;
                eraser = false;
                paintTools();
                if (dlg[0] != null) dlg[0].dismiss();
            });
            android.widget.GridLayout.LayoutParams lp = new android.widget.GridLayout.LayoutParams();
            lp.width = dp(40);
            lp.height = dp(40);
            lp.setMargins(dp(5), dp(5), dp(5), dp(5));
            g.addView(sw, lp);
        }
        dlg[0] = new AlertDialog.Builder(this).setTitle(L.t("🎨 Farbe")).setView(g).show();
    }

    private void styleChip(TextView t, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(18));
        g.setColor(on ? rust : card);
        g.setStroke(dp(1), on ? rust : line);
        t.setBackground(g);
        t.setTextColor(on ? 0xFFFFFFFF : ink);
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(line);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(1), dp(26));
        lp.setMargins(dp(8), 0, dp(8), 0);
        v.setLayoutParams(lp);
        return v;
    }

    private TextView chipView(String s) {
        TextView t = mono(12, ink);
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        boolean narrow = getResources().getConfiguration().screenWidthDp < 600;
        t.setMinWidth(dp(narrow ? 34 : 40));
        t.setPadding(dp(narrow ? 8 : 12), dp(8), dp(narrow ? 8 : 12), dp(8));
        styleChip(t, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(dp(3), 0, dp(3), 0);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView chip(String s, View.OnClickListener l) {
        TextView t = chipView(s);
        t.setTextColor(rust);
        t.setOnClickListener(l);
        return t;
    }

    private TextView mono(int sp, int col) {
        TextView t = new TextView(this);
        t.setTypeface(android.graphics.Typeface.MONOSPACE);
        t.setTextSize(sp);
        t.setTextColor(col);
        return t;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /* ---------- the board ---------- */

    private final class Board extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final Matrix view = new Matrix(), inverse = new Matrix();
        private float tx, ty, zoom = 1;
        private Bitmap cache, pics;          // pics: photos only, under the ink – the eraser never touches them
        private Canvas cacheCanvas, picsCanvas;
        private Stroke current;
        private int drawId = -1;
        private boolean panning;
        private float lastMx, lastMy, lastDist;
        private final float[] tmp = new float[2];

        Board() {
            super(BoardActivity.this);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            setLayerType(LAYER_TYPE_HARDWARE, null);
        }

        void reset() {
            tx = ty = 0;
            zoom = 1;
            update();
        }

        private void update() {
            view.reset();
            view.postScale(zoom, zoom);
            view.postTranslate(tx, ty);
            view.invert(inverse);
            rebuild();
            if (tourMarks != null) tourMarks.invalidate();
            if (pageMarks != null) pageMarks.invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            if (w > 0 && h > 0) {
                cache = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                cacheCanvas = new Canvas(cache);
                pics = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                picsCanvas = new Canvas(pics);
                rebuild();
            }
        }

        /** Redraw all finished strokes into the cache (after undo, pan, zoom, load). */
        void rebuild() {
            cloudsFor = -1;                    // something moved or changed: clouds are worked out again
            if (cacheCanvas == null) return;
            cache.eraseColor(0);
            pics.eraseColor(0);
            picsCanvas.save();
            picsCanvas.concat(view);
            for (Stroke s : strokes) if (s.image != null && !(selDrag && sel.contains(s))) drawStroke(picsCanvas, s);
            picsCanvas.restore();
            cacheCanvas.save();
            cacheCanvas.concat(view);
            for (Stroke s : strokes) if (s.image == null && !(selDrag && sel.contains(s))) drawStroke(cacheCanvas, s);
            cacheCanvas.restore();
            invalidate();
        }

        void drawStrokes(Canvas c) {
            drawLayered(c, strokes);
        }

        /** Pictures first, then the ink in its own layer, so erasing ink never cuts holes into a photo. */
        void drawLayered(Canvas c, List<Stroke> list) {
            for (Stroke s : list) if (s.image != null) drawStroke(c, s);
            int l = c.saveLayer(null, null);
            for (Stroke s : list) if (s.image == null) drawStroke(c, s);
            c.restoreToCount(l);
        }

        /** Short segments so pressure can change the width along the line. */
        void drawStroke(Canvas c, Stroke s) {
            if (s.image != null) {
                Bitmap b = picture(s.image);
                if (b != null && s.n >= 4) {
                    p.setXfermode(null);
                    p.setFilterBitmap(true);
                    android.graphics.Rect src = null;
                    if (s.n >= 8) src = new android.graphics.Rect(Math.round(s.pts[4] * b.getWidth()), Math.round(s.pts[5] * b.getHeight()),
                        Math.round(s.pts[6] * b.getWidth()), Math.round(s.pts[7] * b.getHeight()));
                    boolean rot = s.n >= 9 && s.pts[8] != 0;
                    if (rot) { c.save(); c.rotate(s.pts[8], s.pts[0] + s.pts[2] / 2, s.pts[1] + s.pts[3] / 2); }
                    c.drawBitmap(b, src, new android.graphics.RectF(s.pts[0], s.pts[1], s.pts[0] + s.pts[2], s.pts[1] + s.pts[3]), p);
                    if (rot) c.restore();
                    if (s.image.contains("#stash_")) {                        // something is hidden inside: a small rust "?"
                        float r = Math.max(s.pts[2], s.pts[3]) * 0.17f, cx = s.pts[0] + s.pts[2] - r * 0.4f, cy = s.pts[1] + r * 0.4f;
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(rust);
                        c.drawCircle(cx, cy, r, p);
                        p.setColor(0xFFFFFFFF);
                        p.setTextSize(r * 1.4f);
                        p.setTextAlign(Paint.Align.CENTER);
                        p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                        c.drawText("?", cx, cy + r * 0.5f, p);
                        p.setTextAlign(Paint.Align.LEFT);
                        p.setTypeface(null);
                    }
                }
                return;
            }
            p.setStyle(Paint.Style.STROKE);
            if (s.eraser) {
                p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
                p.setColor(0xFF000000);
            } else {
                p.setXfermode(null);
                p.setColor(s.colour);
            }
            if (s.n == 3) {
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(s.pts[0], s.pts[1], s.width * (0.5f + s.pts[2]) / 2, p);
                p.setStyle(Paint.Style.STROKE);
            }
            if (!s.eraser && (s.colour >>> 24) < 0xFF && s.n >= 6) {
                // see-through ink (🖍 marker, Buddy's faint sketch): one path, even width, so overlaps don't get darker
                Path hp = new Path();
                hp.moveTo(s.pts[0], s.pts[1]);
                for (int k = 3; k + 1 < s.n; k += 3) hp.lineTo(s.pts[k], s.pts[k + 1]);
                p.setStrokeWidth(s.width);
                p.setStrokeJoin(Paint.Join.ROUND);
                c.drawPath(hp, p);
                p.setXfermode(null);
                return;
            }
            for (int k = 3; k + 2 < s.n; k += 3) {
                p.setStrokeWidth(s.width * (s.eraser ? 3 : 0.5f + s.pts[k + 2]));
                c.drawLine(s.pts[k - 3], s.pts[k - 2], s.pts[k], s.pts[k + 1], p);
            }
            p.setXfermode(null);
        }

        /*
         * Clouds: what you wrote close together is one exercise; each gets a hand-drawn cloud round
         * it and a little handwritten "Aufgabe n" (Android's casual font). All on the phone,
         * recomputed only when the strokes change.
         */
        private int cloudsFor = -1;
        private final List<float[]> clusters = new ArrayList<>();

        private void cluster() {
            int sig = strokes.size() * 31 + (strokes.isEmpty() ? 0 : System.identityHashCode(strokes.get(strokes.size() - 1)));
            if (sig == cloudsFor) return;
            cloudsFor = sig;
            clusters.clear();
            float gap = dp(56);
            List<float[]> boxes = new ArrayList<>();          // l, t, r, b, count
            List<float[]> walls = new ArrayList<>();          // wavy dividing lines: l, t, r, b, vertical?1:0
            for (Stroke st : strokes) {
                if (st.eraser || st.n < 3) continue;
                if (st.image == null) { float[] w = waveWall(st); if (w != null) { walls.add(w); continue; } }
                float l, t, r, b;
                if (st.image != null) {
                    l = st.pts[0];
                    t = st.pts[1];
                    r = l + st.pts[2];
                    b = t + st.pts[3];
                } else {
                    l = t = Float.MAX_VALUE;
                    r = b = -Float.MAX_VALUE;
                    for (int k = 0; k + 1 < st.n; k += 3) {
                        l = Math.min(l, st.pts[k]);
                        r = Math.max(r, st.pts[k]);
                        t = Math.min(t, st.pts[k + 1]);
                        b = Math.max(b, st.pts[k + 1]);
                    }
                }
                boxes.add(new float[]{l, t, r, b, 1});
            }
            // Merge boxes that come within the gap of each other until nothing changes.
            boolean merged = true;
            while (merged && boxes.size() > 1) {
                merged = false;
                for (int i = 0; i < boxes.size() && !merged; i++) {
                    for (int j = i + 1; j < boxes.size(); j++) {
                        float[] a = boxes.get(i), b = boxes.get(j);
                        if (a[0] - gap < b[2] && b[0] - gap < a[2] && a[1] - gap < b[3] && b[1] - gap < a[3] && !walled(walls, a, b)) {
                            a[0] = Math.min(a[0], b[0]);
                            a[1] = Math.min(a[1], b[1]);
                            a[2] = Math.max(a[2], b[2]);
                            a[3] = Math.max(a[3], b[3]);
                            a[4] += b[4];
                            boxes.remove(j);
                            merged = true;
                            break;
                        }
                    }
                }
            }
            for (float[] b : boxes) if (b[4] >= 3) clusters.add(b);       // a lone dot isn't an exercise
            // Reading order: top to bottom, then left to right.
            clusters.sort((a, b) -> Math.abs(a[1] - b[1]) > dp(80) ? Float.compare(a[1], b[1]) : Float.compare(a[0], b[0]));
        }

        /** A long, thin, wavy line = "keep these apart". Straight lines (T-accounts, underlines) don't count. */
        private float[] waveWall(Stroke st) {
            float l = Float.MAX_VALUE, t = Float.MAX_VALUE, r = -Float.MAX_VALUE, b = -Float.MAX_VALUE, len = 0;
            for (int k = 0; k + 1 < st.n; k += 3) {
                l = Math.min(l, st.pts[k]); r = Math.max(r, st.pts[k]);
                t = Math.min(t, st.pts[k + 1]); b = Math.max(b, st.pts[k + 1]);
                if (k >= 3) len += Math.hypot(st.pts[k] - st.pts[k - 3], st.pts[k + 1] - st.pts[k - 2]);
            }
            float w = r - l, h = b - t, lng = Math.max(w, h), shrt = Math.min(w, h);
            if (lng < dp(160) || shrt > 0.35f * lng) return null;
            boolean vert = h > w;
            // count back-and-forth swings across the line's direction (with a little dead band)
            int swings = 0, dir = 0;
            float ref = vert ? st.pts[0] : st.pts[1], dead = dp(5);
            for (int k = 3; k + 1 < st.n; k += 3) {
                float v = vert ? st.pts[k] : st.pts[k + 1];
                if (v > ref + dead) { if (dir < 0) swings++; dir = 1; ref = v; }
                else if (v < ref - dead) { if (dir > 0) swings++; dir = -1; ref = v; }
                else if ((dir > 0 && v > ref) || (dir < 0 && v < ref)) ref = v;
            }
            if (swings < 2 && len < 1.25f * lng) return null;
            return new float[]{l, t, r, b, vert ? 1 : 0};
        }

        /** True when a wavy wall runs between the two boxes. */
        private boolean walled(List<float[]> walls, float[] a, float[] b) {
            for (float[] w : walls) {
                float slack = dp(30);
                if (w[4] == 1) {
                    float x = (w[0] + w[2]) / 2;
                    boolean across = ((a[0] + a[2]) / 2 < x) != ((b[0] + b[2]) / 2 < x);
                    if (across && w[1] - slack < Math.max(a[3], b[3]) && w[3] + slack > Math.min(a[1], b[1])) return true;
                } else {
                    float y = (w[1] + w[3]) / 2;
                    boolean across = ((a[1] + a[3]) / 2 < y) != ((b[1] + b[3]) / 2 < y);
                    if (across && w[0] - slack < Math.max(a[2], b[2]) && w[2] + slack > Math.min(a[0], b[0])) return true;
                }
            }
            return false;
        }

        void drawClouds(Canvas c, float z) {
            cluster();
            Path cloud = new Path();
            android.graphics.Typeface hand = android.graphics.Typeface.create("casual", android.graphics.Typeface.NORMAL);
            int[] tints = {0xFF3C8DFF, 0xFFA77BFF, 0xFF2BBF6A, 0xFFF29A1F, rust};
            for (int i = 0; i < clusters.size(); i++) {
                float[] b = clusters.get(i);
                float pad = dp(22), l = b[0] - pad, t = b[1] - pad, r = b[2] + pad, bt = b[3] + pad;
                Random rnd = new Random((long) (b[0] * 7 + b[1] * 13));      // the same wobble every frame
                // Puffs along the rectangle's outline, each bulging outwards.
                float bump = dp(26);
                List<float[]> pts = new ArrayList<>();
                int nx = Math.max(2, (int) ((r - l) / bump)), ny = Math.max(2, (int) ((bt - t) / bump));
                for (int k = 0; k < nx; k++) pts.add(new float[]{l + (r - l) * k / nx, t});
                for (int k = 0; k < ny; k++) pts.add(new float[]{r, t + (bt - t) * k / ny});
                for (int k = 0; k < nx; k++) pts.add(new float[]{r - (r - l) * k / nx, bt});
                for (int k = 0; k < ny; k++) pts.add(new float[]{l, bt - (bt - t) * k / ny});
                float cx = (l + r) / 2, cy = (t + bt) / 2;
                cloud.reset();
                cloud.moveTo(pts.get(0)[0], pts.get(0)[1]);
                for (int k = 0; k < pts.size(); k++) {
                    float[] p0 = pts.get(k), p1 = pts.get((k + 1) % pts.size());
                    float mx = (p0[0] + p1[0]) / 2, my = (p0[1] + p1[1]) / 2;
                    float dx = mx - cx, dy = my - cy, len = (float) Math.hypot(dx, dy);
                    float out = bump * (0.55f + 0.35f * rnd.nextFloat());
                    cloud.quadTo(mx + dx / len * out, my + dy / len * out, p1[0], p1[1]);
                }
                cloud.close();
                int col = tints[i % tints.length];
                p.setXfermode(null);
                p.setStyle(Paint.Style.FILL);
                p.setColor((col & 0x00FFFFFF) | 0x10000000);
                c.drawPath(cloud, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(2.2f) / Math.max(0.5f, z));
                p.setColor((col & 0x00FFFFFF) | 0xB0000000);
                c.drawPath(cloud, p);
                // The handwritten tag, a little tilted, on the cloud's top left.
                p.setStyle(Paint.Style.FILL);
                p.setTypeface(hand);
                p.setTextSize(dp(17));
                p.setColor((col & 0x00FFFFFF) | 0xE6000000);
                c.save();
                c.rotate(-5, l, t - bump * 0.9f);
                c.drawText(L.t("Aufgabe ") + (i + 1), l + dp(4), t - bump * 0.9f, p);
                c.restore();
                p.setTypeface(null);
            }
        }

        float[] bounds() {
            float l = Float.MAX_VALUE, t = Float.MAX_VALUE, r = -Float.MAX_VALUE, b = -Float.MAX_VALUE;
            for (Stroke s : strokes) {
                if (s.eraser) continue;
                if (s.image != null && s.n >= 4) {
                    l = Math.min(l, s.pts[0]);
                    t = Math.min(t, s.pts[1]);
                    r = Math.max(r, s.pts[0] + s.pts[2]);
                    b = Math.max(b, s.pts[1] + s.pts[3]);
                    continue;
                }
                for (int k = 0; k + 1 < s.n; k += 3) {
                    l = Math.min(l, s.pts[k]);
                    r = Math.max(r, s.pts[k]);
                    t = Math.min(t, s.pts[k + 1]);
                    b = Math.max(b, s.pts[k + 1]);
                }
            }
            return l > r ? null : new float[]{l, t, r, b};
        }

        @Override
        protected void onDraw(Canvas c) {
            p.setXfermode(null);
            if (paperOn()) {
                // ▦ squared paper, 5 mm boxes at real size, moving with the board
                float[] pc = paperCell();
                float cw = pc[0] * zoom, ch = pc[1] * zoom;
                float ox = ((tx % cw) + cw) % cw, oy = ((ty % ch) + ch) % ch;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, dp(0.6f)));
                p.setColor(0x667FA6CC);
                for (float x = ox; x < getWidth(); x += cw) c.drawLine(x, 0, x, getHeight(), p);
                for (float y = oy; y < getHeight(); y += ch) c.drawLine(0, y, getWidth(), y, p);
            } else {
                // Dot grid that moves and scales with the board.
                float cell = dp(32) * zoom;
                while (cell < dp(16)) cell *= 2;
                float ox = ((tx % cell) + cell) % cell, oy = ((ty % cell) + cell) % cell;
                p.setStyle(Paint.Style.FILL);
                p.setColor(line);
                for (float x = ox; x < getWidth(); x += cell) {
                    for (float y = oy; y < getHeight(); y += cell) c.drawCircle(x, y, dp(1.2f), p);
                }
            }
            if (pics != null) c.drawBitmap(pics, 0, 0, null);
            if (cache != null) c.drawBitmap(cache, 0, 0, null);
            if (!sel.isEmpty() || lassoPath != null) drawLasso(c);
            if (current == null && prefs.getBoolean("clouds", true)) {
                c.save();
                c.concat(view);
                drawClouds(c, zoom);
                c.restore();
            }
            if (placing != null && placing.n >= 4) {
                // The picture being placed: dashed frame round it.
                c.save();
                c.concat(view);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(2) / zoom);
                p.setColor(rust);
                p.setPathEffect(new android.graphics.DashPathEffect(new float[]{dp(8) / zoom, dp(6) / zoom}, 0));
                c.drawRect(placing.pts[0], placing.pts[1], placing.pts[0] + placing.pts[2], placing.pts[1] + placing.pts[3], p);
                p.setPathEffect(null);
                if (cropMode) {
                    float[] cr = crop(placing);
                    float sx = placing.pts[2] / (cr[2] - cr[0]), sy = placing.pts[3] / (cr[3] - cr[1]);
                    float fx = placing.pts[0] - cr[0] * sx, fy = placing.pts[1] - cr[1] * sy;
                    Bitmap b = picture(placing.image);
                    if (b != null) {                         // what was cut away, faint, so you can pull it back
                        p.setAlpha(70);
                        c.drawBitmap(b, null, new android.graphics.RectF(fx, fy, fx + sx, fy + sy), p);
                        p.setAlpha(255);
                    }
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(rust);
                    float hs = dp(7) / zoom, x0 = placing.pts[0], y0 = placing.pts[1], x1 = x0 + placing.pts[2], y1 = y0 + placing.pts[3];
                    float[][] hp = {{x0, y0}, {x1, y0}, {x0, y1}, {x1, y1}, {(x0 + x1) / 2, y0}, {(x0 + x1) / 2, y1}, {x0, (y0 + y1) / 2}, {x1, (y0 + y1) / 2}};
                    for (float[] q : hp) c.drawRect(q[0] - hs, q[1] - hs, q[0] + hs, q[1] + hs, p);
                }
                c.restore();
            }
            if (current != null) {
                c.save();
                c.concat(view);
                if (current.eraser) {
                    // Show where the eraser is going.
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(dp(1) / zoom);
                    p.setColor(ink3);
                    if (current.n >= 3) c.drawCircle(current.pts[current.n - 3], current.pts[current.n - 2], current.width * 1.5f, p);
                } else {
                    drawStroke(c, current);
                }
                c.restore();
            }
        }

        private float placeX, placeY, placeDist, pressX, pressY;
        private boolean placeMoved;
        private int edges;                 // crop: 1 left, 2 top, 4 right, 8 bottom

        /** Hold still on a picture ~½ s: it lifts off again (move, size, crop, delete). */
        private final Runnable pickUp = () -> {
            if (placing != null || current == null || current.eraser || panning) return;
            tmp[0] = pressX;
            tmp[1] = pressY;
            inverse.mapPoints(tmp);
            Stroke hit = null;
            for (int i = strokes.size() - 1; i >= 0; i--) {
                Stroke st = strokes.get(i);
                if (st.image != null && st.n >= 4 && tmp[0] >= st.pts[0] && tmp[0] <= st.pts[0] + st.pts[2]
                    && tmp[1] >= st.pts[1] && tmp[1] <= st.pts[1] + st.pts[3]) { hit = st; break; }
            }
            if (hit == null) return;
            current = null;
            placing = hit;
            placeX = pressX;
            placeY = pressY;
            placeDist = 0;
            placeMoved = false;
            edges = 0;
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            showPlaceHint();
            rebuild();
        };

        /** While a picture is being placed: drag = move, two fingers = size, a tap beside it = done. */
        private boolean placeTouch(MotionEvent e) {
            int a = e.getActionMasked();
            Stroke s = placing;
            if (e.getPointerCount() >= 2) {
                float dist = (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
                float ang = (float) Math.toDegrees(Math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0)));
                if (a == MotionEvent.ACTION_POINTER_DOWN || placeDist <= 0) { placeDist = dist; placeAng = ang; }
                else if (a == MotionEvent.ACTION_MOVE) {
                    float da = ang - placeAng;
                    if (da > 180) da -= 360;
                    if (da < -180) da += 360;
                    placeAng = ang;
                    if (Math.abs(da) > 0.05f) {                    // twist with two fingers = tilt it like a sticker
                        if (s.n < 9) {
                            float[] np = java.util.Arrays.copyOf(s.pts, Math.max(9, s.pts.length));
                            if (s.n < 8) { np[4] = 0; np[5] = 0; np[6] = 1; np[7] = 1; }
                            np[8] = 0;
                            s.pts = np;
                            s.n = 9;
                        }
                        s.pts[8] = (s.pts[8] + da) % 360;
                    }
                    float f = Math.max(0.2f, Math.min(5f, dist / placeDist));
                    float cx = s.pts[0] + s.pts[2] / 2, cy = s.pts[1] + s.pts[3] / 2;
                    float nw = Math.max(dp(40) / zoom, s.pts[2] * f), nh = nw * s.pts[3] / s.pts[2];
                    s.pts[0] = cx - nw / 2;
                    s.pts[1] = cy - nh / 2;
                    s.pts[2] = nw;
                    s.pts[3] = nh;
                    placeDist = dist;
                    placeMoved = true;
                    rebuild();
                }
                return true;
            }
            if (a == MotionEvent.ACTION_DOWN) {
                placeX = e.getX();
                placeY = e.getY();
                placeDist = 0;
                placeMoved = false;
                edges = 0;
                if (cropMode) {
                    tmp[0] = e.getX();
                    tmp[1] = e.getY();
                    inverse.mapPoints(tmp);
                    float g = dp(30) / zoom, x0 = s.pts[0], y0 = s.pts[1], x1 = x0 + s.pts[2], y1 = y0 + s.pts[3];
                    boolean inY = tmp[1] > y0 - g && tmp[1] < y1 + g, inX = tmp[0] > x0 - g && tmp[0] < x1 + g;
                    if (inY && Math.abs(tmp[0] - x0) < g) edges |= 1;
                    if (inY && Math.abs(tmp[0] - x1) < g) edges |= 4;
                    if (inX && Math.abs(tmp[1] - y0) < g) edges |= 2;
                    if (inX && Math.abs(tmp[1] - y1) < g) edges |= 8;
                    if ((edges & 5) == 5) edges &= ~(Math.abs(tmp[0] - x0) < Math.abs(tmp[0] - x1) ? 4 : 1);
                    if ((edges & 10) == 10) edges &= ~(Math.abs(tmp[1] - y0) < Math.abs(tmp[1] - y1) ? 8 : 2);
                }
            } else if (a == MotionEvent.ACTION_MOVE && edges != 0) {
                float dx = (e.getX() - placeX) / zoom, dy = (e.getY() - placeY) / zoom;
                placeX = e.getX();
                placeY = e.getY();
                placeMoved = true;
                cropBy(s, edges, dx, dy);
                rebuild();
            } else if (a == MotionEvent.ACTION_MOVE) {
                float dx = (e.getX() - placeX) / zoom, dy = (e.getY() - placeY) / zoom;
                if (Math.abs(dx) + Math.abs(dy) > 0) {
                    if (Math.hypot(e.getX() - placeX, e.getY() - placeY) > dp(4)) placeMoved = true;
                    if (placeMoved) {
                        s.pts[0] += dx;
                        s.pts[1] += dy;
                        placeX = e.getX();
                        placeY = e.getY();
                        rebuild();
                    }
                }
            } else if (a == MotionEvent.ACTION_UP && !placeMoved) {
                tmp[0] = e.getX();
                tmp[1] = e.getY();
                inverse.mapPoints(tmp);
                boolean inside = tmp[0] >= s.pts[0] && tmp[0] <= s.pts[0] + s.pts[2] && tmp[1] >= s.pts[1] && tmp[1] <= s.pts[1] + s.pts[3];
                if (!inside) finishPlacing();
            }
            return true;
        }

        // ✌ tap with two fingers = undo, three fingers = redo (quick, without moving)
        private long tapStart;
        private int tapFingers;
        private float tapTx, tapTy, tapZoom;
        private final float[] tapX = new float[3], tapY = new float[3];
        private boolean tapMoved;

        private void watchTap(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                tapStart = e.getEventTime();
                tapFingers = 1;
                tapMoved = false;
                tapTx = tx; tapTy = ty; tapZoom = zoom;
                tapX[0] = e.getX(); tapY[0] = e.getY();
            } else if (a == MotionEvent.ACTION_POINTER_DOWN) {
                int i = e.getActionIndex();
                if (tapFingers < 3 && i < 3) { tapX[i] = e.getX(i); tapY[i] = e.getY(i); }
                tapFingers = Math.max(tapFingers, e.getPointerCount());
            } else if (a == MotionEvent.ACTION_MOVE) {
                for (int i = 0; i < Math.min(3, e.getPointerCount()); i++)
                    if (Math.hypot(e.getX(i) - tapX[i], e.getY(i) - tapY[i]) > dp(14)) tapMoved = true;
            } else if (a == MotionEvent.ACTION_UP) {
                if (tapFingers >= 2 && !tapMoved && e.getEventTime() - tapStart < 320) {
                    tx = tapTx; ty = tapTy; zoom = tapZoom;          // the tiny pan from the tap is undone too
                    update();
                    if (tapFingers == 2) { doUndo(); toastTap("↶"); } else { doRedo(); toastTap("↷"); }
                }
                tapFingers = 0;
            }
        }

        private void toastTap(String s) {
            Toast t = Toast.makeText(BoardActivity.this, s, Toast.LENGTH_SHORT);
            t.show();
            postDelayed(t::cancel, 600);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            watchTap(e);
            if (placing != null) return placeTouch(e);
            if (e.getPointerCount() >= 2) {
                // Two fingers: move and zoom; a line just started is dropped.
                if (toolLine) { toolLine = false; geo.end(); }
                if (current != null && !panning) {
                    current = null;
                    rebuild();
                }
                lassoPath = null;
                panning = true;
                float mx = (e.getX(0) + e.getX(1)) / 2, my = (e.getY(0) + e.getY(1)) / 2;
                float dist = (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
                if (a == MotionEvent.ACTION_POINTER_DOWN) {
                    lastMx = mx;
                    lastMy = my;
                    lastDist = dist;
                } else if (a == MotionEvent.ACTION_MOVE && lastDist > 0) {
                    float f = paperOn() ? 1f : Math.max(0.2f, Math.min(6f, zoom * dist / lastDist)) / zoom;   // ▦ 1:1: pan only
                    tx = mx - (lastMx - tx) * f;
                    ty = my - (lastMy - ty) * f;
                    if (paperOn()) {
                        // 1:1 is zoomed in, so a plain pan crawls: slow moves stay exact, quick swipes travel up to 4×
                        float dx = mx - lastMx, dy = my - lastMy;
                        float gain = Math.min(3f, (float) Math.hypot(dx, dy) / dp(5));
                        tx += dx * gain;
                        ty += dy * gain;
                    }
                    zoom *= f;
                    lastMx = mx;
                    lastMy = my;
                    lastDist = dist;
                    update();
                }
                return true;
            }
            if (lasso) return lassoTouch(e);
            if (a == MotionEvent.ACTION_DOWN) {
                removeCallbacks(mathCheck);
                removeCallbacks(sketchCheck);           // still marking: Buddy waits
                removeCallbacks(companion);
                panning = false;
                pressX = e.getX();
                pressY = e.getY();
                removeCallbacks(pickUp);
                int tool = e.getToolType(0);                  // the pen never lifts a picture: holding it still is just writing
                if (tool != MotionEvent.TOOL_TYPE_STYLUS && tool != MotionEvent.TOOL_TYPE_ERASER) postDelayed(pickUp, 450);
                current = new Stroke();
                toolLine = geo != null && !eraser && geo.begin(e.getX(), e.getY());   // along the ruler / on the compass circle
                born.put(current, SystemClock.uptimeMillis());
                current.colour = colour;
                current.eraser = eraser;
                current.width = dp(width) / zoom;
                if (marker && !eraser) {
                    int rgb = (colour & 0xFFFFFF) == (ink & 0xFFFFFF) || (colour & 0xFFFFFF) == 0 ? 0xFFD21F : colour & 0xFFFFFF;
                    current.colour = 0x60000000 | rgb;
                    current.width = dp(Math.max(width * 2.2f, 16)) / zoom;
                }
                drawId = e.getPointerId(0);
                addPoint(e.getX(), e.getY(), e);
                invalidate();
                return true;
            }
            if (panning) {
                if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) panning = false;
                return true;
            }
            if (a != MotionEvent.ACTION_MOVE || Math.hypot(e.getX() - pressX, e.getY() - pressY) > dp(10)) removeCallbacks(pickUp);
            if (a == MotionEvent.ACTION_MOVE && current != null) {
                for (int h = 0; h < e.getHistorySize(); h++) addPoint(e.getHistoricalX(h), e.getHistoricalY(h), e.getHistoricalPressure(h), e);
                addPoint(e.getX(), e.getY(), e);
                if (current.eraser) {
                    // The eraser works live on the cache.
                    cacheCanvas.save();
                    cacheCanvas.concat(view);
                    drawStroke(cacheCanvas, current);
                    cacheCanvas.restore();
                }
                invalidate();
            } else if ((a == MotionEvent.ACTION_UP) && current != null) {
                RectF tapBox = box(current);
                boolean tap = Math.max(tapBox.width(), tapBox.height()) * zoom < dp(18);   // a tap, finger or pen, however many points
                if (!current.eraser && current.n >= 3 && tap && (playVoiceAt(tapBox.centerX(), tapBox.centerY()) || openStashAt(tapBox.centerX(), tapBox.centerY()))) {
                    current = null;                         // a tap on a 🗣 voice sticker plays it, no dot
                    invalidate();
                    return true;
                }
                boolean wasTool = toolLine;
                if (toolLine) { toolLine = false; geo.end(); }
                if (snap && !current.eraser && !wasTool) beautify(current);
                boolean wasInk = !current.eraser && !wasTool;            // a ruler line is no gesture
                strokes.add(current);
                redo.clear();
                cacheCanvas.save();
                cacheCanvas.concat(view);
                drawStroke(cacheCanvas, current);
                cacheCanvas.restore();
                current = null;
                invalidate();
                save();
                if (wasInk && snake != null && snake.running()) snakeStroke(strokes.get(strokes.size() - 1));
                else if (wasInk && scribbleErase(strokes.get(strokes.size() - 1))) { /* scribbled out */ }
                else if (wasInk && moveGesture(strokes.get(strokes.size() - 1))) { /* loop + arrow moved the words */ }
                else if (wasInk && circleSolve(strokes.get(strokes.size() - 1))) { /* solving the circled equation */ }
                else if (wasInk && prefs.getBoolean("autoResult", false)) postDelayed(mathCheck, 1300);
                if (wasInk && !strokes.isEmpty()) sketchArm(strokes.get(strokes.size() - 1));
                if (wasInk && cleanPanel != null) { board.removeCallbacks(cleanRefresh); board.postDelayed(cleanRefresh, 1500); }
                if (wasInk && !strokes.isEmpty()) { companionLast = strokes.get(strokes.size() - 1); board.removeCallbacks(companion); board.postDelayed(companion, 2200); }
            } else if (a == MotionEvent.ACTION_CANCEL) {
                if (toolLine) { toolLine = false; geo.end(); }
                current = null;
                invalidate();
            }
            return true;
        }

        private final float[] lt = new float[2];
        private boolean resizing;
        private float anchorX, anchorY, lastSpan;
        private float dragX, dragY, dragDist;
        private Move dragMove;

        private boolean lassoTouch(MotionEvent e) {
            int a = e.getActionMasked();
            lt[0] = e.getX();
            lt[1] = e.getY();
            inverse.mapPoints(lt);
            float x = lt[0], y = lt[1];
            if (a == MotionEvent.ACTION_DOWN) {
                panning = false;
                RectF b = selBounds();
                if (b != null) b.inset(-dp(14) / zoom, -dp(14) / zoom);
                RectF sb = selBounds();
                if (sb != null && Math.hypot(x - (sb.right + dp(8) / zoom), y - (sb.bottom + dp(8) / zoom)) < dp(30) / zoom) {
                    // ⤡ the corner handle: drag = shrink / grow the selection around its top-left corner
                    dragMove = new Move();
                    for (Stroke o : sel) { dragMove.moved.add(o); dragMove.old.add(java.util.Arrays.copyOf(o.pts, o.pts.length)); dragMove.oldW.add(o.width); }
                    resizing = true;
                    selDrag = true;
                    anchorX = sb.left; anchorY = sb.top;
                    lastSpan = Math.max(1, (float) Math.hypot(x - anchorX, y - anchorY));
                    dragDist = 0;
                    hideSelBar();
                    rebuild();
                    return true;
                }
                if (b != null && b.contains(x, y)) {
                    dragMove = new Move();
                    for (Stroke o : sel) { dragMove.moved.add(o); dragMove.old.add(java.util.Arrays.copyOf(o.pts, o.pts.length)); }
                    selDrag = true;
                    dragX = x; dragY = y; dragDist = 0;
                    hideSelBar();
                    rebuild();
                    return true;
                }
                clearSel();
                lassoPath = new Stroke();
                lassoPath.add(x, y, .5f);
                invalidate();
                return true;
            }
            if (panning) {
                if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { panning = false; if (selDrag) endDrag(); }
                return true;
            }
            if (a == MotionEvent.ACTION_MOVE) {
                if (selDrag && resizing) {
                    float span = Math.max(1, (float) Math.hypot(x - anchorX, y - anchorY));
                    float f = span / lastSpan;
                    RectF sb = selBounds();
                    if (sb != null && (f < 1 ? Math.max(sb.width(), sb.height()) > dp(24) / zoom : true)) {
                        for (Stroke o : sel) scaleAbout(o, anchorX, anchorY, f);
                        dragDist += Math.abs(span - lastSpan);
                    }
                    lastSpan = span;
                    invalidate();
                } else if (selDrag) {
                    float dx = x - dragX, dy = y - dragY;
                    for (Stroke o : sel) offset(o, dx, dy);
                    dragDist += Math.abs(dx) + Math.abs(dy);
                    dragX = x; dragY = y;
                    invalidate();
                } else if (lassoPath != null) {
                    for (int h = 0; h < e.getHistorySize(); h++) {
                        lt[0] = e.getHistoricalX(h); lt[1] = e.getHistoricalY(h);
                        inverse.mapPoints(lt);
                        lassoPath.add(lt[0], lt[1], .5f);
                    }
                    lassoPath.add(x, y, .5f);
                    invalidate();
                }
                return true;
            }
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                if (selDrag) endDrag();
                else if (lassoPath != null) {
                    Stroke lp = lassoPath;
                    lassoPath = null;
                    RectF tb = box(lp);
                    if (a == MotionEvent.ACTION_UP && Math.max(tb.width(), tb.height()) * zoom < dp(18) && openStashAt(tb.centerX(), tb.centerY())) {
                        invalidate();
                        return true;
                    }
                    if (lp.n >= 12 && a == MotionEvent.ACTION_UP) {
                        for (Stroke o : strokes) if (insideLoop(lp, o)) sel.add(o);
                        if (sel.isEmpty()) Toast.makeText(BoardActivity.this, L.t("Nichts eingekreist"), Toast.LENGTH_SHORT).show();
                        else showSelBar();
                    }
                    invalidate();
                }
            }
            return true;
        }

        private void endDrag() {
            boolean wasResize = resizing;
            selDrag = false;
            resizing = false;
            Stroke host = !wasResize && dragDist > 0 ? stickerAt(dragX, dragY, sel) : null;
            if (host != null) {
                Move m = dragMove;
                dragMove = null;
                rebuild();
                askStash(host, m);
                return;
            }
            if (dragDist > 0 && dragMove != null) {
                dragMove.count = strokes.size();
                pushMove(dragMove);
                save();
            }
            dragMove = null;
            rebuild();
            showSelBar();
        }

        private void drawLasso(Canvas c) {
            c.save();
            c.concat(view);
            if (selDrag) drawLayered(c, sel);
            p.setXfermode(null);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(1.5f) / zoom);
            p.setColor(rust);
            p.setPathEffect(new android.graphics.DashPathEffect(new float[]{dp(6) / zoom, dp(5) / zoom}, 0));
            if (lassoPath != null && lassoPath.n >= 6) {
                path.reset();
                path.moveTo(lassoPath.pts[0], lassoPath.pts[1]);
                for (int k = 3; k + 1 < lassoPath.n; k += 3) path.lineTo(lassoPath.pts[k], lassoPath.pts[k + 1]);
                c.drawPath(path, p);
            }
            RectF b = selBounds();
            if (b != null) {
                b.inset(-dp(8) / zoom, -dp(8) / zoom);
                c.drawRoundRect(b, dp(8) / zoom, dp(8) / zoom, p);
                p.setPathEffect(null);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(b.right, b.bottom, dp(11) / zoom, p);          // ⤡ resize handle
                p.setColor(0xFFFFFFFF);
                p.setStrokeWidth(dp(2) / zoom);
                p.setStyle(Paint.Style.STROKE);
                float k = dp(4.5f) / zoom;
                c.drawLine(b.right - k, b.bottom - k, b.right + k, b.bottom + k, p);
            }
            p.setPathEffect(null);
            c.restore();
        }

        private void addPoint(float x, float y, MotionEvent e) {
            addPoint(x, y, e.getPressure(), e);
        }

        private void addPoint(float x, float y, float pressure, MotionEvent e) {
            if (toolLine) { float[] q = geo.snap(x, y); x = q[0]; y = q[1]; }
            tmp[0] = x;
            tmp[1] = y;
            inverse.mapPoints(tmp);
            boolean stylus = e.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS;
            float pr = stylus ? Math.max(0.05f, Math.min(1f, pressure)) : 0.5f;   // fingers: even line
            current.add(tmp[0], tmp[1], pr);
        }
    }

    /* ---------- ✨ KI: an AI reads the board and writes back in handwriting ---------- */

    private static final String AI_URL = "https://architect-dna.ch/api/board";
    private static final int AI_PURPLE = 0xFF8B5CF6, AI_RED = 0xFFD32F2F, AI_BLUE = 0xFF2F6FDB, AI_GREEN = 0xFF1E9E57;
    private android.graphics.Typeface hand;
    private boolean aiBusy;
    private int aiSeq;
    private String lastMathKey = "";

    private void aiMenu() {
        boolean auto = prefs.getBoolean("autoResult", false);
        boolean strictCoach = prefs.getBoolean("coachStrict", true);
        String[] items = {
            L.t("✅ Blatt korrigieren (mit Buddy)"),
            L.t("🧠 Abruf prüfen – Buch zu, aus dem Kopf"),
            L.t("🧮 x lösen – Schritt für Schritt"),
            L.t("✍️ Text-Coach – meinen Text prüfen"),
            L.t("📋 Schreib-Regeln (FR · EN · DE)"),
            L.t("📚 Struktur – Begriffe sortieren"),
            L.t("📝 Titel + Zusammenfassung"),
            L.t("➕ Ergänzen (lila +)"),
            L.t("✔ Korrigieren (rot +)"),
            "🧮 " + (auto ? L.t("Auto-Resultat: AN") : L.t("Auto-Resultat: AUS")),
            L.t("🧹 KI-Notizen entfernen"),
            "🧑‍🏫 " + (strictCoach ? L.t("Buddy: streng (mit Zeigestock)") : L.t("Buddy: freundlich")),
            "🖍 " + (prefs.getBoolean("sketch", false) ? L.t("Buddy zeichnet mit: AN") : L.t("Buddy zeichnet mit: AUS")),
            "😀 " + (prefs.getBoolean("autoSticker", true) ? L.t("Buddy setzt Sticker: AN") : L.t("Buddy setzt Sticker: AUS")),
            "• " + (prefs.getBoolean("autoBullets", true) ? L.t("Buddy setzt Aufzählungspunkte: AN") : L.t("Buddy setzt Aufzählungspunkte: AUS")),
        };
        new AlertDialog.Builder(this).setTitle(L.t("✨ KI auf dem Board")).setItems(items, (d, i) -> {
            switch (i) {
                case 0: aiRun("pruefen"); break;
                case 1: abrufScreen(); break;
                case 2: aiRun("loesen"); break;
                case 3: textCoach(); break;
                case 4: WritingRules.show(this, rules -> writeRules(rules)); break;
                case 5: aiRun("struktur"); break;
                case 6: aiRun("zusammenfassung"); break;
                case 7: aiRun("ergaenzen"); break;
                case 8: aiRun("korrigieren"); break;
                case 10: aiClear(); break;
                case 11:
                    prefs.edit().putBoolean("coachStrict", !strictCoach).apply();
                    Toast.makeText(this, !strictCoach ? L.t("Buddy ist jetzt streng 🧐") : L.t("Buddy ist jetzt freundlich 😊"), Toast.LENGTH_SHORT).show();
                    break;
                case 12: {
                    boolean on = !prefs.getBoolean("sketch", false);
                    prefs.edit().putBoolean("sketch", on).apply();
                    Toast.makeText(this, on ? L.t("🖍 Auf dem Buchfoto markieren, kurz warten – Buddy zeichnet mit") : L.t("Buddy zeichnet nicht mehr mit"), Toast.LENGTH_LONG).show();
                    break;
                }
                case 13: case 14: {
                    String k = i == 13 ? "autoSticker" : "autoBullets";
                    boolean on = !prefs.getBoolean(k, true);
                    prefs.edit().putBoolean(k, on).apply();
                    Toast.makeText(this, (i == 13 ? L.t("Sticker ") : L.t("Aufzählungspunkte ")) + (on ? L.t("an") : L.t("aus")), Toast.LENGTH_SHORT).show();
                    break;
                }
                case 9:
                    prefs.edit().putBoolean("autoResult", !auto).apply();
                    Toast.makeText(this, !auto ? L.t("Auto-Resultat an: Rechnung schreiben, mit = enden – das Resultat erscheint") : L.t("Auto-Resultat aus"), Toast.LENGTH_LONG).show();
                    break;
                default: break;
            }
        }).show();
    }

    private static boolean isAi(Stroke s) { return s.image != null && s.image.startsWith("ai_"); }

    private static RectF box(Stroke s) {
        if (s.image != null) return new RectF(s.pts[0], s.pts[1], s.pts[0] + s.pts[2], s.pts[1] + s.pts[3]);
        RectF r = new RectF(s.pts[0], s.pts[1], s.pts[0], s.pts[1]);
        for (int k = 0; k + 1 < s.n; k += 3) r.union(s.pts[k], s.pts[k + 1]);
        return r;
    }

    /** Typical height of your handwriting on this board (board units), so AI notes match it. */
    private float letterH() {
        List<Float> h = new ArrayList<>();
        for (Stroke s : strokes) if (s.image == null && !s.eraser && s.n >= 9) h.add(box(s).height());
        if (h.isEmpty()) return 36;
        java.util.Collections.sort(h);
        return Math.max(10, Math.min(250, h.get(h.size() / 2)));
    }

    /** Your notes without the AI's own: their bounding box, null if the board is empty. */
    private RectF contentBox(List<Stroke> list) {
        RectF r = null;
        for (Stroke s : list) {
            if (s.eraser || isAi(s) || s.n < 3) continue;
            RectF q = box(s);
            if (r == null) r = new RectF(q); else r.union(q);
        }
        return r;
    }

    /** The board region as a white JPEG, the way the AI should see it. */
    private String snapshot(RectF r, List<Stroke> list) { return snapshot(r, list, 1400f); }

    private String snapshot(RectF r, List<Stroke> list, float maxPx) {
        float k = Math.min(2f, maxPx / Math.max(1, Math.max(r.width(), r.height())));
        int w = Math.max(1, Math.round(r.width() * k)), h = Math.max(1, Math.round(r.height() * k));
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        c.drawColor(0xFFFFFFFF);
        c.scale(k, k);
        c.translate(-r.left, -r.top);
        board.drawLayered(c, list);
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.JPEG, 82, o);
        bm.recycle();
        return "data:image/jpeg;base64," + android.util.Base64.encodeToString(o.toByteArray(), android.util.Base64.NO_WRAP);
    }

    /** Groq's free tier allows a few boards per minute: on "try again in Xs" wait that long and retry (twice at most). */
    private static JSONObject aiPost(String mode, String image, String... kv) throws Exception {
        for (int attempt = 0; ; attempt++) {
            try {
                return aiPostOnce(mode, image, kv);
            } catch (IOException e) {
                String m = String.valueOf(e.getMessage());
                java.util.regex.Matcher w = java.util.regex.Pattern.compile("(?i)try again in ([\\d.]+)\\s*(ms|s)").matcher(m);
                if (attempt >= 2 || !m.toLowerCase(java.util.Locale.ROOT).contains("rate limit")) throw e;
                double secs = w.find() ? Double.parseDouble(w.group(1)) / ("ms".equalsIgnoreCase(w.group(2)) ? 1000 : 1) : 10;
                if (secs > 40) throw e;
                Thread.sleep((long) (secs * 1000) + 800);
            }
        }
    }

    private static JSONObject aiPostOnce(String mode, String image, String... kv) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(AI_URL).openConnection();
        c.setConnectTimeout(15_000);
        c.setReadTimeout(45_000);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("Content-Type", "application/json");
        JSONObject req = new JSONObject().put("mode", mode).put("image", image);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            if (kv[i].endsWith("[]")) req.put(kv[i].substring(0, kv[i].length() - 2), new JSONArray(kv[i + 1]));
            else req.put(kv[i], kv[i + 1]);
        }
        byte[] body = req.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try (java.io.OutputStream out = c.getOutputStream()) { out.write(body); }
        int code = c.getResponseCode();
        java.io.InputStream in = code / 100 == 2 ? c.getInputStream() : c.getErrorStream();
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        if (in != null) try (java.io.InputStream i = in) { byte[] b = new byte[8192]; for (int n; (n = i.read(b)) > 0; ) o.write(b, 0, n); }
        JSONObject j = new JSONObject(o.toString("UTF-8").isEmpty() ? "{}" : o.toString("UTF-8"));
        if (code / 100 != 2) throw new IOException(j.optString("error", "HTTP " + code) + (j.optString("detail").isEmpty() ? "" : ": " + j.optString("detail")));
        return j;
    }

    private void aiRun(String mode) {
        if (aiBusy) return;
        if (placing != null) finishPlacing();
        List<Stroke> list = new ArrayList<>();
        RectF seen = new RectF(-board.tx / board.zoom, -board.ty / board.zoom,
            (board.getWidth() - board.tx) / board.zoom, (board.getHeight() - board.ty) / board.zoom);
        for (Stroke s : strokes) if (!isAi(s) && RectF.intersects(box(s), seen)) list.add(s);   // only what's on screen
        if (contentBox(list) == null) { list.clear(); for (Stroke s : strokes) if (!isAi(s)) list.add(s); }
        aiRunOn(mode, list, null);
    }

    /** Runs one AI mode on these strokes; anchor (if set) is where answers go below (e.g. the drawn circle). */
    private void aiRunOn(String mode, List<Stroke> list, RectF anchor) {
        if (aiBusy) return;
        RectF box = contentBox(list);
        if (box == null) { Toast.makeText(this, L.t("Das Board ist noch leer"), Toast.LENGTH_SHORT).show(); return; }
        float lh = letterH();
        RectF view = new RectF(box);
        view.inset(-lh * 1.2f, -lh * 1.2f);
        boolean check = "pruefen".equals(mode);
        String img = snapshot(view, list, check || "schreiben".equals(mode) ? 2000f : 1400f);
        String[] kv0 = aiKv;               // read now: the caller resets it right after
        if (check) {                       // same Buddy, same yardstick: strict or friendly grading
            kv0 = java.util.Arrays.copyOf(kv0, kv0.length + 2);
            kv0[kv0.length - 2] = "strenge";
            kv0[kv0.length - 1] = prefs.getBoolean("coachStrict", true) ? "streng" : "locker";
        }
        final String[] kv = kv0;
        aiBusy = true;
        if (check) coach().think(L.t("Moment, ich schau mir dein Blatt an …"));
        else Toast.makeText(this, L.t("✨ KI liest dein Board …"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                JSONObject o = aiPost(mode, img, kv);
                runOnUiThread(() -> { aiBusy = false; aiPlace(mode, o, anchor != null ? anchor : box, view, lh); });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    aiBusy = false;
                    if (coach != null) coach.hide();
                    aiError(e);
                });
            }
        }, "arc-board-ai").start();
    }

    /** The whole reason, readable and copyable (a toast cut it off at "T…"). */
    private void aiError(Exception e) {
        String why = String.valueOf(e.getMessage());
        DiagLog.log("board ai failed: " + why);
        TextView t = new TextView(this);
        t.setText(why);
        t.setTextIsSelectable(true);
        t.setPadding(dp(22), dp(10), dp(22), 0);
        new AlertDialog.Builder(this).setTitle(L.t("KI gerade nicht erreichbar")).setView(t)
            .setPositiveButton("OK", null)
            .setNeutralButton(L.t("Kopieren"), (d, i) -> {
                android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("KI", why));
            }).show();
    }

    private void aiPlace(String mode, JSONObject o, RectF box, RectF view, float lh) {
        if ("pruefen".equals(mode)) { checkPlace(o, view, lh); return; }
        int before = strokes.size();
        if ("struktur".equals(mode)) {
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
            String t = o.optString("title");
            if (!t.isEmpty()) span(sb, t + "\n", rust, 1.35f);
            JSONArray groups = o.optJSONArray("groups");
            for (int g = 0; groups != null && g < groups.length(); g++) {
                JSONObject gr = groups.optJSONObject(g);
                if (gr == null) continue;
                span(sb, "▸ " + gr.optString("name") + "\n", AI_BLUE, 1.1f);
                JSONArray terms = gr.optJSONArray("terms");
                for (int k = 0; terms != null && k < terms.length(); k++) span(sb, "   · " + terms.optString(k) + "\n", ink, 1f);
            }
            if (sb.length() > 0) writeHand(trim(sb), box.right + lh * 2.5f, box.top, lh * 1.1f, Math.max(lh * 14, box.width() * 0.6f), ink);
        } else if ("zusammenfassung".equals(mode)) {
            String t = o.optString("title");
            if (!t.isEmpty()) {
                float size = lh * 2f;
                RectF r = writeHand(t, box.left, box.top, size, Math.max(box.width(), lh * 20), rust);
                float shift = box.top - lh * 0.8f - r.height();                 // lift it above the notes
                Stroke s = strokes.get(strokes.size() - 1);
                s.pts[1] = shift;
            }
            JSONArray pts = o.optJSONArray("points");
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
            span(sb, L.t("Zusammenfassung") + "\n", AI_BLUE, 1.15f);
            for (int k = 0; pts != null && k < pts.length(); k++) span(sb, "• " + pts.optString(k) + "\n", ink, 1f);
            if (pts != null && pts.length() > 0) writeHand(trim(sb), box.left, box.bottom + lh * 1.6f, lh * 1.05f, Math.max(box.width(), lh * 20), ink);
        } else if ("schreiben".equals(mode)) {
            coachPlace(o, box, lh);
        } else if ("loesen".equals(mode)) {
            JSONArray st = o.optJSONArray("steps");
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
            for (int k = 0; st != null && k < st.length(); k++) {
                String line = st.optString(k);
                int bar = line.indexOf('|');
                if (bar > 0) {
                    span(sb, line.substring(0, bar).trim(), ink, 1f);
                    span(sb, "   " + line.substring(bar + 1).trim() + "\n", AI_BLUE, 0.8f);
                } else span(sb, line + "\n", ink, 1f);
            }
            String res = o.optString("result");
            if (!res.isEmpty()) span(sb, res + "\n", AI_GREEN, 1.3f);
            if (sb.length() > 0) writeHand(trim(sb), box.left, box.bottom + lh * 1.6f, lh * 1.1f, Math.max(box.width(), lh * 18), ink);
        } else {
            boolean fix = "korrigieren".equals(mode);
            JSONArray items = o.optJSONArray("items");
            List<RectF> taken = new ArrayList<>();
            for (int k = 0; items != null && k < items.length(); k++) {
                JSONObject it = items.optJSONObject(k);
                if (it == null || it.optString("text").isEmpty()) continue;
                float y = view.top + (float) it.optDouble("y", 0.5) * view.height();
                float right = lineRight(y, lh);
                float x = (right > 0 ? right : box.right) + lh * 0.9f;
                float top = y - lh * 0.75f;
                RectF probe = new RectF(x, top, x + lh * 14, top + lh * 1.4f);
                for (int guard = 0; guard < 20 && overlaps(probe, taken); guard++) probe.offset(0, lh * 1.3f);
                boolean wrong = fix || "falsch".equals(it.optString("art"));
                RectF r = writeHand((wrong && !fix ? "✗ " : "+ ") + it.optString("text"), probe.left, probe.top, lh, lh * 14, wrong ? AI_RED : AI_PURPLE);
                taken.add(r);
            }
            String sum = o.optString("summary");
            if ("abruf".equals(mode) && !sum.isEmpty()) {
                float y = box.bottom + lh * 1.2f;
                for (RectF t : taken) y = Math.max(y, t.bottom + lh * 0.6f);
                writeHand(sum, box.left, y, lh * 0.9f, Math.max(box.width(), lh * 16), AI_BLUE);
            }
        }
        int added = strokes.size() - before;
        if (added == 0) {
            if ("schreiben".equals(mode)) return;
            Toast.makeText(this, "abruf".equals(mode) ? L.t("Alles drin und richtig – sitzt 👍") : "korrigieren".equals(mode) ? L.t("Keine Fehler gefunden 👍") : "loesen".equals(mode) ? L.t("Keine Gleichung erkannt") : L.t("Nichts zu ergänzen"), Toast.LENGTH_SHORT).show();
            return;
        }
        redo.clear();
        board.rebuild();
        save();
        Toast.makeText(this, L.t("Lange drücken auf eine KI-Notiz = verschieben oder löschen"), Toast.LENGTH_SHORT).show();
    }

    /* ---------- ✅ worksheet check with the buddy ---------- */

    private CoachView coach;
    private final List<JSONObject> mistakes = new ArrayList<>();
    private int mistakeAt, checkRight, checkTotal;
    private String checkSummary = "";

    private CoachView coach() {
        if (coach == null) {
            FrameLayout root = (FrameLayout) board.getParent();
            coach = new CoachView(this, new CoachView.Board() {
                @Override public float sx(float bx) { return bx * board.zoom + board.tx; }
                @Override public float sy(float by) { return by * board.zoom + board.ty; }
            });
            coach.setOnTap(this::nextMistake);
            root.addView(coach, new FrameLayout.LayoutParams(-1, -1));
        }
        return coach;
    }

    /** ✓ / ✗ + the right answer onto the sheet, then the buddy walks through the mistakes one by one. */
    private void checkPlace(JSONObject o, RectF view, float lh) {
        JSONArray items = o.optJSONArray("items");
        mistakes.clear();
        mistakeAt = 0;
        checkRight = 0;
        checkTotal = 0;
        checkSummary = o.optString("summary");
        float size = Math.max(lh * 1.1f, view.height() * 0.022f);
        for (int k = 0; items != null && k < items.length(); k++) {
            JSONObject it = items.optJSONObject(k);
            if (it == null) continue;
            checkTotal++;
            float bx = view.left + (float) it.optDouble("x", 0.5) * view.width();
            float by = view.top + (float) it.optDouble("y", 0.5) * view.height();
            try { it.put("bx", bx).put("by", by); } catch (Exception ignored) { }
            if (it.optBoolean("ok")) {
                checkRight++;                    // right answers stay clean – Buddy just counts them
            } else {
                mistakes.add(it);
                String fix = it.optString("fix");
                writeHand("✗ " + fix, bx + size * 0.4f, by - size * 0.8f, size * 1.1f, size * 12, AI_RED);
            }
        }
        if (checkTotal == 0) {
            coach().calm(Float.NaN, 0, L.t("Ich finde hier keine Antworten zum Prüfen. Ist das Blatt gut sichtbar?"));
            coach.postDelayed(() -> { if (coach != null) coach.hide(); }, 6000);
            return;
        }
        if (!mistakes.isEmpty()) {
            redo.clear();
            board.rebuild();
            save();
        }
        if (mistakes.isEmpty()) {
            coach().happy(L.t("Alles richtig!") + " " + checkRight + "/" + checkTotal + " 🎉" + (checkSummary.isEmpty() ? "" : "\n" + checkSummary) + "\n" + L.t("(tippen = fertig)"));
            mistakeAt = Integer.MAX_VALUE;
            return;
        }
        showMistake();
    }

    private void showMistake() {
        JSONObject m = mistakes.get(mistakeAt);
        String ans = m.optString("answer");
        String line = (m.optString("nr").isEmpty() ? "" : L.t("Nr. ") + m.optString("nr") + ": ")
            + (ans.isEmpty() ? L.t("leer gelassen") : "«" + ans + "»") + " → " + m.optString("fix")
            + (m.optString("why").isEmpty() ? "" : "\n" + m.optString("why"))
            + "\n" + (mistakeAt + 1) + "/" + mistakes.size() + L.t(" · tippen = weiter");
        float bx = (float) m.optDouble("bx"), by = (float) m.optDouble("by");
        if (prefs.getBoolean("coachStrict", true)) coach().strict(bx, by, line);
        else coach().calm(bx, by, line);
    }

    private void nextMistake() {
        if (coach == null) return;
        if (mistakeAt == Integer.MAX_VALUE) { coach.hide(); return; }
        mistakeAt++;
        if (mistakeAt < mistakes.size()) { showMistake(); return; }
        mistakeAt = Integer.MAX_VALUE;
        float ratio = checkTotal == 0 ? 0 : (float) checkRight / checkTotal;
        String score = checkRight + "/" + checkTotal + L.t(" richtig.");
        String tail = (checkSummary.isEmpty() ? "" : "\n" + checkSummary) + "\n" + L.t("(tippen = fertig)");
        if (ratio >= 0.7f) coach.happy(L.t("Gut gemacht! ") + score + tail);
        else coach.calm(Float.NaN, 0, score + " " + L.t("Die roten nochmal anschauen – dann sitzt es.") + tail);
    }

    private static CharSequence trim(android.text.SpannableStringBuilder sb) {
        while (sb.length() > 0 && sb.charAt(sb.length() - 1) == '\n') sb.delete(sb.length() - 1, sb.length());
        return sb;
    }

    private static void span(android.text.SpannableStringBuilder sb, String text, int colour, float size) {
        int a = sb.length();
        sb.append(text);
        sb.setSpan(new android.text.style.ForegroundColorSpan(colour), a, sb.length(), 0);
        if (size != 1f) sb.setSpan(new android.text.style.RelativeSizeSpan(size), a, sb.length(), 0);
    }

    private static boolean overlaps(RectF r, List<RectF> list) {
        for (RectF q : list) if (RectF.intersects(r, q)) return true;
        return false;
    }

    /** Right end of your writing on the line at height y (board units), -1 if nothing is there. */
    private float lineRight(float y, float lh) {
        float right = -1;
        for (Stroke s : strokes) {
            if (s.image != null || s.eraser) continue;
            for (int k = 0; k + 1 < s.n; k += 3) if (Math.abs(s.pts[k + 1] - y) < lh * 0.9f) right = Math.max(right, s.pts[k]);
        }
        return right;
    }

    /** Text in a handwriting font, placed on the board as a picture (movable, croppable, not erased by the eraser). */
    private RectF writeHand(CharSequence text, float x, float y, float size, float maxW, int colour) {
        return writeHand(text, x, y, size, maxW, colour, true);
    }

    private RectF writeHand(CharSequence text, float x, float y, float size, float maxW, int colour, boolean ai) {
        if (hand == null) {
            try { hand = android.graphics.Typeface.createFromAsset(getAssets(), "fonts/caveat.ttf"); }
            catch (RuntimeException e) { hand = android.graphics.Typeface.create("casual", android.graphics.Typeface.NORMAL); }
        }
        float q = Math.min(Math.max(2f, 64f / size), 2400f / Math.max(1f, maxW));
        android.text.TextPaint tp = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTypeface(hand);
        tp.setColor(colour);
        tp.setTextSize(size * q);
        int wpx = Math.max(1, (int) Math.ceil(maxW * q));
        android.text.StaticLayout lay = android.text.StaticLayout.Builder.obtain(text, 0, text.length(), tp, wpx).build();
        float used = 0;
        for (int i = 0; i < lay.getLineCount(); i++) used = Math.max(used, lay.getLineWidth(i));
        int bw = Math.max(1, (int) Math.ceil(used + size * q * 0.15f)), bh = Math.max(1, lay.getHeight());
        Bitmap bm = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        // The AI's own ink: a rainbow, so it never looks like anything you wrote yourself.
        float period = size * q * 7;
        if (ai) tp.setShader(new android.graphics.LinearGradient(0, 0, period, period * 0.35f,
            new int[]{0xFFE53935, 0xFFF57C00, 0xFFD4A300, 0xFF2E9E4F, 0xFF1E88E5, 0xFF7E57C2, 0xFFD81B60},
            null, android.graphics.Shader.TileMode.MIRROR));
        lay.draw(new Canvas(bm));
        String name = (ai ? "ai_" : "txt_") + Long.toString(System.currentTimeMillis(), 36) + "_" + (aiSeq++) + ".png";
        try (FileOutputStream out = new FileOutputStream(new File(pictureDir(), name))) {
            bm.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (IOException ignored) { }
        pictures.put(name, bm);
        Stroke s = new Stroke();
        s.image = name;
        s.width = -1;
        s.pts = new float[]{x, y, bw / q, bh / q};
        s.n = 4;
        strokes.add(s);
        return new RectF(x, y, x + bw / q, y + bh / q);
    }

    private void aiClear() {
        int n = 0;
        for (java.util.Iterator<Stroke> it = strokes.iterator(); it.hasNext(); ) {
            Stroke s = it.next();
            if (!isAi(s)) continue;
            it.remove();
            pictures.remove(s.image);
            //noinspection ResultOfMethodCallIgnored
            new File(pictureDir(), s.image).delete();
            n++;
        }
        if (placing != null && isAi(placing)) placing = null;
        board.rebuild();
        save();
        Toast.makeText(this, n + " " + L.t("KI-Notizen entfernt"), Toast.LENGTH_SHORT).show();
    }

    /** Auto-Resultat: the last two strokes look like "=" → read that line and write the result after it. */
    private final Runnable mathCheck = new Runnable() {
        @Override public void run() {
            if (aiBusy || strokes.size() < 3) return;
            Stroke a = strokes.get(strokes.size() - 1), b = strokes.get(strokes.size() - 2);
            if (a.image != null || b.image != null || a.eraser || b.eraser) return;
            RectF ra = box(a), rb = box(b);
            float lh = letterH();
            if (!dash(ra, lh) || !dash(rb, lh)) return;
            if (Math.abs(ra.centerY() - rb.centerY()) > lh * 0.9f || Math.abs(ra.centerX() - rb.centerX()) > lh) return;
            String key = strokes.size() + ":" + ra.toShortString();
            if (key.equals(lastMathKey)) return;
            lastMathKey = key;
            float cy = (ra.centerY() + rb.centerY()) / 2, eq = Math.max(ra.right, rb.right);
            RectF ln = null;
            List<Stroke> list = new ArrayList<>();
            for (Stroke s : strokes) {
                if (isAi(s)) continue;
                list.add(s);
                if (s.image != null || s.eraser) continue;
                RectF q = box(s);
                if (Math.abs(q.centerY() - cy) < lh * 1.3f && q.right <= eq + lh * 0.5f && q.right > eq - lh * 40) {
                    if (ln == null) ln = new RectF(q); else ln.union(q);
                }
            }
            if (ln == null) return;
            RectF view = new RectF(ln);
            view.inset(-lh * 0.8f, -lh * 0.8f);
            String img = snapshot(view, list);
            final float size = Math.max(lh, ln.height() * 0.8f);
            aiBusy = true;
            new Thread(() -> {
                try {
                    String res = aiPost("mathe", img).optString("result", "").trim();
                    runOnUiThread(() -> {
                        aiBusy = false;
                        if (res.isEmpty()) return;
                        writeHand(res, eq + lh * 0.5f, cy - size * 0.72f, size, lh * 12, AI_GREEN);
                        redo.clear();
                        board.rebuild();
                        save();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> aiBusy = false);
                }
            }, "arc-board-math").start();
        }
    };

    /* ---------- 🐍 Schlangenjagd ---------- */

    private SnakeHunt snake;
    private int snakeFrom;

    private void snakeToggle() {
        if (snake.running()) { snake.stop(); snakeOver(-1, 0); return; }
        if (placing != null) finishPlacing();
        snakeFrom = strokes.size();
        snake.start();
    }

    private void snakeStroke(Stroke st) {
        int n = st.n / 3;
        float[] p = new float[n * 2];
        for (int i = 0; i < n; i++) {
            p[i * 2] = st.pts[i * 3] * board.zoom + board.tx;
            p[i * 2 + 1] = st.pts[i * 3 + 1] * board.zoom + board.ty;
        }
        snake.onStroke(p, n);
    }

    /** Every line on the board, in screen pixels – the snake's walls. */
    private List<float[]> inkOnScreen() {
        List<float[]> out = new ArrayList<>();
        for (Stroke st : strokes) {
            if (st.image != null || st.eraser || st.n < 3) continue;
            int n = st.n / 3;
            float[] p = new float[n * 2];
            for (int i = 0; i < n; i++) {
                p[i * 2] = st.pts[i * 3] * board.zoom + board.tx;
                p[i * 2 + 1] = st.pts[i * 3 + 1] * board.zoom + board.ty;
            }
            out.add(p);
        }
        return out;
    }

    /** Round over (caught < 0: stopped early). Keep the game lines or wipe them. */
    private void snakeOver(int caught, int best) {
        int added = strokes.size() - snakeFrom;
        String msg = caught < 0 ? L.t("Jagd beendet.") : "🐍 " + caught + L.t(" gefangen") + (caught >= best && caught > 0 ? L.t(" – neuer Rekord! 🏆") : L.t(" · Rekord ") + best);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(L.t("Schlangenjagd")).setMessage(msg)
            .setPositiveButton(L.t("Nochmal"), (dd, i) -> snakeToggle())
            .setNeutralButton(L.t("Fertig"), null);
        if (added > 0) b.setNegativeButton(L.t("Spiel-Striche löschen"), (dd, i) -> {
            int from = Math.min(snakeFrom, strokes.size());
            strokes.subList(from, strokes.size()).clear();
            redo.clear();
            board.rebuild();
            save();
        });
        b.show();
    }

    /* ---------- ✍️ Text-Coach ---------- */

    private String[] aiKv = new String[0];

    private void textCoach() {
        String[] kinds = {
            L.t("🇫🇷 Production écrite · 200 Wörter"),
            L.t("🇬🇧 English email / essay · 180 Wörter"),
            L.t("🇩🇪 Deutsch Stellungnahme / Brief · 250 Wörter"),
            L.t("Automatisch erkennen"),
        };
        new AlertDialog.Builder(this).setTitle(L.t("✍️ Welcher Text liegt auf dem Board?")).setItems(kinds, (d, i) -> {
            String[][] kv = {
                {"lang", "fr", "genre", "Production écrite (B1/B2)", "words", "200"},
                {"lang", "en", "genre", "English email / essay (B1/B2)", "words", "180"},
                {"lang", "de", "genre", "Stellungnahme / Brief", "words", "250"},
                {},
            };
            aiKv = kv[i];
            Toast.makeText(this, L.t("✍️ Ich lese deinen Text … (zeig ihn ganz auf dem Bildschirm)"), Toast.LENGTH_LONG).show();
            aiRun("schreiben");
            aiKv = new String[0];
        }).show();
    }

    /** The feedback as a rainbow card next to the text: score per rule, the real mistakes, the one next step. */
    private void coachPlace(JSONObject o, RectF box, float lh) {
        if (o.optBoolean("empty")) { Toast.makeText(this, L.t("Ich finde hier keinen Text – schreib oder scanne ihn aufs Board."), Toast.LENGTH_LONG).show(); return; }
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        int words = o.optInt("words"), target = o.optInt("target");
        span(sb, L.t("✍️ Text-Coach") + "\n", ink, 1.3f);
        span(sb, words + L.t(" Wörter") + (target > 0 ? " / " + L.t("Ziel ") + target + (words < target * 0.9 ? L.t("  ↑ mehr schreiben") : words > target * 1.15 ? L.t("  ↓ kürzen") : "  ✓") : "") + "\n\n", ink, 0.95f);
        String[][] names = {{"aufgabe", L.t("Aufgabe")}, {"struktur", L.t("Struktur")}, {"konnektoren", L.t("Konnektoren")}, {"zeiten", L.t("Zeitformen")},
            {"wortschatz", L.t("Wortschatz")}, {"grammatik", L.t("Grammatik")}, {"register", L.t("Register")}};
        JSONArray ks = o.optJSONArray("kriterien");
        int sum = 0, max = 0;
        for (int i = 0; ks != null && i < ks.length(); i++) {
            JSONObject k = ks.optJSONObject(i);
            if (k == null) continue;
            String name = k.optString("k");
            for (String[] n : names) if (n[0].equals(name)) name = n[1];
            int p = k.optInt("p");
            sum += p;
            max += 3;
            span(sb, (p >= 3 ? "✓ " : p == 2 ? "~ " : "✗ ") + name + " " + p + "/3", ink, 1f);
            span(sb, (k.optString("t").isEmpty() ? "" : "  – " + k.optString("t")) + "\n", ink, 0.8f);
        }
        if (max > 0) span(sb, L.t("Total ") + sum + "/" + max + "\n", ink, 1.1f);
        JSONArray fx = o.optJSONArray("fehler");
        if (fx != null && fx.length() > 0) {
            span(sb, "\n" + L.t("Besser so:") + "\n", ink, 1.1f);
            for (int i = 0; i < fx.length(); i++) {
                JSONObject f = fx.optJSONObject(i);
                if (f == null) continue;
                span(sb, "„" + f.optString("zitat") + "“ → „" + f.optString("besser") + "“\n", ink, 0.95f);
                if (!f.optString("regel").isEmpty()) span(sb, "    " + f.optString("regel") + "\n", ink, 0.8f);
            }
        }
        if (!o.optString("staerke").isEmpty()) span(sb, "\n👍 " + o.optString("staerke") + "\n", ink, 0.95f);
        if (!o.optString("naechster").isEmpty()) span(sb, "➜ " + o.optString("naechster") + "\n", ink, 1.05f);
        writeHand(trim(sb), box.right + lh * 2.5f, box.top, lh * 1.05f, lh * 24, ink);
    }

    /** 📋 the chosen rule card, written next to what's on screen. */
    private void writeRules(CharSequence rules) {
        float lh = letterH();
        float x = (board.getWidth() * 0.55f - board.tx) / board.zoom, y = (board.getHeight() * 0.18f - board.ty) / board.zoom;
        writeHand(rules, x, y, lh, lh * 26, ink);
        redo.clear();
        board.rebuild();
        save();
        Toast.makeText(this, L.t("Lange drücken = verschieben oder löschen"), Toast.LENGTH_SHORT).show();
    }

    /* ---------- ⭕ + ⏎ : loop words, then an arrow – cut and place ---------- */

    private Stroke lastLoop;
    private long lastLoopAt;

    /** A closed loop (start meets end, goes all the way round) big enough to hold a word. */
    private boolean isLoop(Stroke c, float lh) {
        if (c.image != null || c.eraser || c.n < 60) return false;
        RectF r = box(c);
        if (r.width() < lh * 0.8f || r.height() < lh * 0.6f) return false;
        int last = c.n - 3;
        float gap = (float) Math.hypot(c.pts[0] - c.pts[last], c.pts[1] - c.pts[last + 1]);
        if (gap > Math.max(r.width(), r.height()) * 0.3f) return false;
        float len = 0;
        for (int k = 3; k + 1 < c.n; k += 3) len += (float) Math.hypot(c.pts[k] - c.pts[k - 3], c.pts[k + 1] - c.pts[k - 2]);
        return len > (r.width() + r.height()) * 1.5f;
    }

    /**
     * Called for every new line. A loop is remembered; an arrow that starts at that loop within 10 s moves
     * the looped words: ⏎ (down, then left) = onto a new line under the current one, any other arrow = to its tip.
     * The loop and the arrow are gestures, so they disappear.
     */
    private boolean moveGesture(Stroke st) {
        float lh = letterH();
        if (isLoop(st, lh)) {
            lastLoop = st;
            lastLoopAt = SystemClock.uptimeMillis();
            return false;                                   // (a looped equation is still solved)
        }
        if (lastLoop == null || SystemClock.uptimeMillis() - lastLoopAt > 10_000 || !strokes.contains(lastLoop)) return false;
        if (st.image != null || st.eraser || st.n < 15) return false;
        RectF loop = box(lastLoop);
        RectF near = new RectF(loop);
        near.inset(-lh * 1.2f, -lh * 1.2f);
        float sx = st.pts[0], sy = st.pts[1];
        if (!near.contains(sx, sy)) return false;
        // the tip: the point farthest from where the arrow starts (arrow heads hook back, so not the last point)
        float tx = sx, ty = sy, far = 0;
        for (int k = 0; k + 1 < st.n; k += 3) {
            float dd = (float) Math.hypot(st.pts[k] - sx, st.pts[k + 1] - sy);
            if (dd > far) { far = dd; tx = st.pts[k]; ty = st.pts[k + 1]; }
        }
        if (far < lh * 1.5f || loop.contains(tx, ty)) return false;
        // the words inside the loop
        List<Stroke> sel = new ArrayList<>();
        RectF selBox = null;
        for (Stroke o : strokes) {
            if (o == lastLoop || o == st || o.eraser || isAi(o)) continue;
            RectF q = box(o);
            if (!insideLoop(lastLoop, o) || q.width() > loop.width() * 1.1f) continue;
            sel.add(o);
            if (selBox == null) selBox = new RectF(q); else selBox.union(q);
        }
        if (sel.isEmpty()) return false;
        // ⏎: first mostly down, then clearly to the left
        int third = Math.max(0, (st.n / 3 / 3) * 3);
        boolean downFirst = Math.abs(st.pts[third + 1] - sy) > Math.abs(st.pts[third] - sx);
        boolean enter = downFirst && tx < sx - lh * 0.8f && ty > sy + lh * 0.4f;
        float dx, dy, pushShift = 0;
        List<Stroke> pushed = new ArrayList<>();
        if (enter) {
            // the text line the loop sits on, and the block of lines it belongs to
            RectF row = null;
            for (Stroke o : strokes) {
                if (o == lastLoop || o == st || sel.contains(o) || o.eraser || isAi(o) || o.image != null) continue;
                RectF q = box(o);
                if (q.centerY() > loop.top && q.centerY() < loop.bottom && q.height() < lh * 3) {
                    if (row == null) row = new RectF(q); else row.union(q);
                }
            }
            if (row == null) row = new RectF(selBox);
            float left = row.left;
            // where the line's text starts: the left edge of the lines above/below in this block (skip bullets)
            for (Stroke o : strokes) {
                if (o == lastLoop || o == st || sel.contains(o) || o.eraser || isAi(o) || o.image != null) continue;
                RectF q = box(o);
                if (Math.abs(q.centerY() - row.centerY()) < lh * 1.2f && q.width() > lh * 0.6f) left = Math.min(left, q.left);
            }
            float rowBottom = Math.max(row.bottom, selBox.bottom);
            float gap = lh * 0.45f;
            dx = left - selBox.left;
            dy = rowBottom + gap - selBox.top;
            // make room: the lines right below this one move down by the new line's height
            float shift = selBox.height() + gap;
            List<Stroke> below = new ArrayList<>();
            for (Stroke o : strokes) {
                if (o == lastLoop || o == st || sel.contains(o) || o.eraser) continue;
                RectF q = box(o);
                if (q.top >= rowBottom - lh * 0.2f && q.right > row.left - lh * 3 && q.left < Math.max(row.right, selBox.right) + lh * 3) below.add(o);
            }
            java.util.Collections.sort(below, (a, b) -> Float.compare(box(a).top, box(b).top));
            float reach = rowBottom;
            for (Stroke o : below) {
                RectF q = box(o);
                if (q.top - reach > lh * 2.2f) break;       // a gap: the next block isn't part of this text
                pushed.add(o);
                reach = Math.max(reach, q.bottom);
            }
            pushShift = shift;
        } else {
            dx = tx - selBox.left;
            dy = ty - selBox.centerY();
        }
        Move m = new Move();
        for (Stroke o : sel) { m.moved.add(o); m.old.add(java.util.Arrays.copyOf(o.pts, o.pts.length)); }
        for (Stroke o : pushed) { m.moved.add(o); m.old.add(java.util.Arrays.copyOf(o.pts, o.pts.length)); }
        m.loop = lastLoop; m.arrow = st;
        for (Stroke o : pushed) offset(o, 0, pushShift);
        for (Stroke o : sel) offset(o, dx, dy);
        strokes.remove(lastLoop);
        strokes.remove(st);
        lastLoop = null;
        m.count = strokes.size();
        pushMove(m);
        board.rebuild();
        save();
        Toast.makeText(this, enter ? L.t("⏎ Neue Zeile") : L.t("✂ Verschoben"), Toast.LENGTH_SHORT).show();
        return true;
    }

    private void doUndo() {
        if (undoMove()) return;
        if (strokes.isEmpty()) return;
        if (placing == strokes.get(strokes.size() - 1)) finishPlacing();
        redo.add(strokes.remove(strokes.size() - 1));
        board.rebuild();
        save();
    }

    private void doRedo() {
        if (redo.isEmpty()) return;
        strokes.add(redo.remove(redo.size() - 1));
        board.rebuild();
        save();
    }

    /** A loop+arrow move, so ↶ can put the words back (and shows the loop and arrow again). */
    private static final class Move {
        final List<Stroke> moved = new ArrayList<>();
        final List<float[]> old = new ArrayList<>();
        final List<Float> oldW = new ArrayList<>();          // widths, when the move was a resize
        final List<Stroke> deleted = new ArrayList<>(), added = new ArrayList<>();
        final List<Integer> at = new ArrayList<>();
        Stroke loop, arrow;
        int count;
    }

    private void pushMove(Move m) {
        moves.add(m);
        if (moves.size() > 20) moves.remove(0);
        redo.clear();
    }

    /* ---------- ⬚ Lasso: circle strokes, then drag them, copy, delete or let the KI check them ---------- */

    private boolean lasso, selDrag;
    private Stroke lassoPath;
    private final List<Stroke> sel = new ArrayList<>();
    private LinearLayout selBar;
    private DrawTools geo;
    private boolean toolLine;
    private TextView geoChip;
    private View bottomBar;

    private RectF selBounds() {
        RectF b = null;
        for (Stroke o : sel) { RectF q = box(o); if (b == null) b = new RectF(q); else b.union(q); }
        return b;
    }

    private void clearSel() {
        sel.clear();
        lassoPath = null;
        selDrag = false;
        hideSelBar();
        if (board != null) board.invalidate();
    }

    private void hideSelBar() {
        if (selBar != null) selBar.setVisibility(View.GONE);
    }

    private void showSelBar() {
        if (sel.isEmpty()) { hideSelBar(); return; }
        if (selBar == null) {
            selBar = new LinearLayout(this);
            selBar.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout selChips = new LinearLayout(this);          // the actions scroll sideways; ✕ always stays visible
            selChips.setGravity(Gravity.CENTER_VERTICAL);
            HorizontalScrollView selScroll = new HorizontalScrollView(this);
            selScroll.setHorizontalScrollBarEnabled(false);
            selScroll.addView(selChips);
            selBar.setPadding(dp(8), dp(6), dp(8), dp(6));
            GradientDrawable g = new GradientDrawable();
            g.setColor(card);
            g.setStroke(dp(1.5f), rust);
            g.setCornerRadius(dp(24));
            selBar.setBackground(g);
            selBar.setElevation(dp(6));
            selChips.addView(chip(L.t("📍 KAPITEL"), v -> chapterFromSel()));
            selChips.addView(chip(L.t("⧉ KOPIE"), v -> selCopy()));
            selChips.addView(chip(L.t("🗑 LÖSCHEN"), v -> selDelete()));
            selChips.addView(chip(L.t("🎨 FARBE"), v -> selColour()));
            selChips.addView(chip(L.t("▦ ORDNEN"), v -> selArrange()));
            selChips.addView(chip(L.t("⬜ PAPIER"), v -> selPaper()));
            selChips.addView(chip(L.t("✒ SCHÖN"), v -> selBeautify()));
            selChips.addView(chip(L.t("🧠 ABRUF"), v -> { List<Stroke> l = new ArrayList<>(); for (Stroke o : strokes) if (sel.contains(o) && o.image == null) l.add(o); abruf(l); }));
            selChips.addView(chip(L.t("✨ PRÜFEN"), v -> {
                List<Stroke> l = new ArrayList<>();
                for (Stroke o : sel) if (!o.eraser) l.add(o);
                clearSel();
                aiRunOn("pruefen", l, null);
            }));
            boolean narrowSel = getResources().getConfiguration().screenWidthDp < 760;
            selBar.addView(selScroll, narrowSel ? new LinearLayout.LayoutParams(0, -2, 1f) : new LinearLayout.LayoutParams(-2, -2));
            selBar.addView(chip("✕", v -> clearSel()));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(narrowSel ? -1 : -2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            ((FrameLayout) board.getParent()).addView(selBar, lp);
        }
        // just above the pen toolbar, so it never covers what you circled near the top
        FrameLayout.LayoutParams slp = (FrameLayout.LayoutParams) selBar.getLayoutParams();
        int bh = bottomBar != null && bottomBar.getHeight() > 0 ? bottomBar.getHeight() : dp(90);
        slp.setMargins(dp(10), 0, dp(10), bh + dp(8));
        selBar.setLayoutParams(slp);
        selBar.setVisibility(View.VISIBLE);
        selBar.bringToFront();
    }

    private void selDelete() {
        Move m = new Move();
        for (int i = 0; i < strokes.size(); i++) if (sel.contains(strokes.get(i))) { m.deleted.add(strokes.get(i)); m.at.add(i); }
        strokes.removeAll(sel);
        m.count = strokes.size();
        pushMove(m);
        clearSel();
        board.rebuild();
        save();
    }

    private void selCopy() {
        float d = letterH() * 0.8f;
        Move m = new Move();
        List<Stroke> copies = new ArrayList<>();
        for (Stroke o : strokes) {
            if (!sel.contains(o)) continue;
            Stroke c = new Stroke();
            c.colour = o.colour; c.width = o.width; c.eraser = o.eraser; c.image = o.image;
            c.pts = java.util.Arrays.copyOf(o.pts, o.pts.length); c.n = o.n;
            offset(c, d, d);
            copies.add(c);
        }
        strokes.addAll(copies);
        m.added.addAll(copies);
        m.count = strokes.size();
        pushMove(m);
        sel.clear();
        sel.addAll(copies);
        board.rebuild();
        save();
        showSelBar();
        Toast.makeText(this, L.t("Kopie – jetzt verschieben"), Toast.LENGTH_SHORT).show();
    }

    /* ---------- 🖍 Buddy zeichnet mit: mark on a scanned page, pause, and a sketch to trace grows next to it ---------- */

    private final List<Stroke> marks = new ArrayList<>();
    private final Runnable sketchCheck = this::sketch;

    private Stroke photoUnder(RectF r) {
        for (int i = strokes.size() - 1; i >= 0; i--) {
            Stroke s = strokes.get(i);
            if (isPhoto(s) && RectF.intersects(box(s), r)) return s;
        }
        return null;
    }

    private void sketchArm(Stroke s) {
        if (!prefs.getBoolean("sketch", false) || s.image != null || s.eraser || s.n < 6) return;
        if (snake != null && snake.running()) return;
        if (photoUnder(box(s)) == null) { marks.clear(); return; }
        marks.add(s);
        board.removeCallbacks(sketchCheck);
        board.postDelayed(sketchCheck, 4000);
    }

    private void sketch() {
        List<Stroke> mk = new ArrayList<>();
        for (Stroke m : marks) if (strokes.contains(m)) mk.add(m);
        marks.clear();
        if (aiBusy || mk.isEmpty() || lasso || placing != null) return;
        RectF mb = null;
        for (Stroke m : mk) { RectF q = box(m); if (mb == null) mb = new RectF(q); else mb.union(q); }
        final Stroke photo = photoUnder(mb);
        if (photo == null) return;
        RectF pb = box(photo), region = new RectF(mb);
        float grow = pb.height() * 0.12f;
        region.inset(-grow * 1.5f, -grow);
        if (!region.intersect(pb)) return;
        List<Stroke> seen = new ArrayList<>();
        seen.add(photo);
        seen.addAll(mk);
        String img = snapshot(region, seen, 1400f);
        aiBusy = true;
        coach().think(L.t("🖍 Moment … ich zeichne mal mit"));
        final RectF reg = region;
        new Thread(() -> {
            try {
                JSONObject o = aiPost("skizze", img);
                runOnUiThread(() -> { aiBusy = false; if (coach != null) coach.hide(); drawSketch(o, pb, reg); });
            } catch (Exception e) {
                runOnUiThread(() -> { aiBusy = false; if (coach != null) coach.hide(); DiagLog.log("sketch: " + e.getMessage()); });
            }
        }, "arc-board-sketch").start();
    }

    /** Draws the sketch shape by shape, faint so you trace it in your own colour. One ↶ takes it all back. */
    private void drawSketch(JSONObject o, RectF page, RectF reg) {
        JSONArray sh = o.optJSONArray("shapes");
        if (sh == null || sh.length() == 0) return;
        float lh = letterH();
        float w = Math.max(lh * 22, page.width() * 0.45f), h = w * 0.7f + lh * 2;
        float x0 = page.right + lh * 2.5f, y0 = reg.top;
        RectF area = new RectF(x0, y0, x0 + w, y0 + h);
        for (int guard = 0; guard < 25; guard++) {               // under earlier sketches, never on top
            boolean hit = false;
            for (Stroke s : strokes) if (s != null && !s.eraser && RectF.intersects(box(s), area)) { hit = true; break; }
            if (!hit) break;
            area.offset(0, h * 0.5f);
        }
        final float ax = area.left, ay = area.top + lh * 1.6f, W = w;
        final int faint = 0x888B5CF6;
        final int start = strokes.size();
        final List<Runnable> steps = new ArrayList<>();
        String title = o.optString("title");
        if (!title.isEmpty()) steps.add(() -> writeHand("🖍 " + title, ax, area.top, lh * 1.1f, W, AI_PURPLE));
        for (int i = 0; i < sh.length(); i++) {
            JSONObject e = sh.optJSONObject(i);
            if (e == null) continue;
            String t = e.optString("t");
            float x = ax + (float) e.optDouble("x") * W, y = ay + (float) e.optDouble("y") * W;
            switch (t) {
                case "text": {
                    String txt = e.optString("s");
                    if (!txt.isEmpty()) steps.add(() -> writeHand(txt, x, y - lh * 0.9f, lh * 0.85f, W * 0.45f, AI_PURPLE));
                    break;
                }
                case "emoji": {
                    String em = e.optString("e");
                    if (!em.isEmpty()) steps.add(() -> writeHand(em, x, y - lh * 1.2f, lh * 1.3f, lh * 4, AI_PURPLE));
                    break;
                }
                case "box": {
                    float bw = (float) e.optDouble("w") * W, bh = (float) e.optDouble("h") * W;
                    steps.add(() -> strokes.add(line(faint, lh, x, y, x + bw, y, x + bw, y + bh, x, y + bh, x, y)));
                    break;
                }
                case "circle": {
                    float r = (float) e.optDouble("r") * W;
                    float[] c = new float[50];
                    for (int k = 0; k < 25; k++) { double a = k * Math.PI * 2 / 24; c[2 * k] = x + (float) Math.cos(a) * r; c[2 * k + 1] = y + (float) Math.sin(a) * r; }
                    steps.add(() -> strokes.add(line(faint, lh, c)));
                    break;
                }
                case "line":
                case "arrow": {
                    float x1 = ax + (float) e.optDouble("x1") * W, y1 = ay + (float) e.optDouble("y1") * W;
                    float x2 = ax + (float) e.optDouble("x2") * W, y2 = ay + (float) e.optDouble("y2") * W;
                    steps.add(() -> {
                        strokes.add(line(faint, lh, x1, y1, x2, y2));
                        if ("arrow".equals(t)) {
                            double a = Math.atan2(y2 - y1, x2 - x1), k = lh * 0.6;
                            strokes.add(line(faint, lh, (float) (x2 - Math.cos(a - 0.5) * k), (float) (y2 - Math.sin(a - 0.5) * k), x2, y2,
                                (float) (x2 - Math.cos(a + 0.5) * k), (float) (y2 - Math.sin(a + 0.5) * k)));
                        }
                    });
                    break;
                }
                default: break;
            }
        }
        if (steps.isEmpty()) return;
        flyTo(Math.min(board.tx, board.getWidth() - (area.right + lh) * board.zoom), board.ty);   // make sure you see it grow
        final int[] at = {0};
        board.post(new Runnable() {
            @Override public void run() {
                if (at[0] < steps.size()) {
                    steps.get(at[0]++).run();
                    board.rebuild();
                    board.postDelayed(this, 220);
                    return;
                }
                Move m = new Move();
                for (int i = start; i < strokes.size(); i++) m.added.add(strokes.get(i));
                m.count = strokes.size();
                pushMove(m);
                save();
                Toast.makeText(BoardActivity.this, L.t("Nachzeichnen in deiner Farbe ✍ · ↶ = Skizze weg"), Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** A plain polyline stroke from x, y pairs. */
    private Stroke line(int colour, float lh, float... xy) {
        Stroke s = new Stroke();
        s.colour = colour;
        s.width = Math.max(2f, lh * 0.09f);
        for (int i = 0; i + 1 < xy.length; i += 2) {
            if (i > 0) {                                         // fill in points so the pen look stays smooth
                float px = xy[i - 2], py = xy[i - 1], dx = xy[i] - px, dy = xy[i + 1] - py;
                int k = (int) Math.max(1, Math.hypot(dx, dy) / (lh * 0.4f));
                for (int j = 1; j < k; j++) s.add(px + dx * j / k, py + dy * j / k, 1f);
            }
            s.add(xy[i], xy[i + 1], 1f);
        }
        return s;
    }

    /* ---------- 🧠 recall check: book closed, write from memory, Buddy compares with the photographed pages ---------- */

    private static boolean isPhoto(Stroke s) {
        return s.image != null && !s.image.startsWith("ai_") && !s.image.startsWith("emo_") && !s.image.startsWith("voice_") && !"paper.png".equals(s.image);
    }

    private TextView abrufChip;
    private java.util.Set<Stroke> abrufBefore;
    private float backTx, backTy;

    /** 🧠 1st tap: bounce away from the page to empty paper. 2nd tap: Buddy checks what you wrote there. Hold: back to the page. */
    private void abrufBounce() {
        if (placing != null) finishPlacing();
        if (abrufBefore == null) {
            List<Stroke> all = new ArrayList<>();
            for (Stroke s : strokes) if (!isAi(s)) all.add(s);
            RectF b = contentBox(all);
            if (b == null) { Toast.makeText(this, L.t("Erst eine Seite scannen oder Notizen machen"), Toast.LENGTH_SHORT).show(); return; }
            abrufBefore = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            abrufBefore.addAll(strokes);
            backTx = board.tx; backTy = board.ty;
            float x = b.right + board.getWidth() / board.zoom * 0.6f;   // well clear of the page
            flyTo(-x * board.zoom + dp(60), -b.top * board.zoom + dp(210));
            abrufChip.setText(L.t("🧠 PRÜFEN"));
            Toast.makeText(this, L.t("Buch zu 📕 Schreib aus dem Kopf, was du noch weisst. Dann 🧠 PRÜFEN."), Toast.LENGTH_LONG).show();
            return;
        }
        List<Stroke> l = new ArrayList<>();
        for (Stroke s : strokes) if (!abrufBefore.contains(s) && s.image == null && !s.eraser) l.add(s);
        if (l.isEmpty()) { Toast.makeText(this, L.t("Noch nichts aus dem Kopf geschrieben · lange drücken = zurück zur Seite"), Toast.LENGTH_LONG).show(); return; }
        abrufBefore = null;
        abrufChip.setText(L.t("🧠 ABRUF"));
        abruf(l);
    }

    private void flyTo(float tx, float ty) {
        final float x0 = board.tx, y0 = board.ty;
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0, 1);
        a.setDuration(650);
        a.setInterpolator(new android.view.animation.OvershootInterpolator(1.4f));
        a.addUpdateListener(v -> {
            float f = (float) v.getAnimatedValue();
            board.tx = x0 + (tx - x0) * f;
            board.ty = y0 + (ty - y0) * f;
            board.update();
        });
        a.start();
    }

    /** From the KI menu: your handwriting on screen is the recall (scroll away from the page first). */
    private void abrufScreen() {
        if (placing != null) finishPlacing();
        RectF seen = new RectF(-board.tx / board.zoom, -board.ty / board.zoom,
            (board.getWidth() - board.tx) / board.zoom, (board.getHeight() - board.ty) / board.zoom);
        List<Stroke> l = new ArrayList<>();
        for (Stroke s : strokes) if (s.image == null && !s.eraser && RectF.intersects(box(s), seen)) l.add(s);
        abruf(l);
    }

    private void abruf(List<Stroke> recall) {
        if (aiBusy) return;
        RectF rb = contentBox(recall);
        if (rb == null) { Toast.makeText(this, L.t("Erst aus dem Kopf aufschreiben, dann prüfen"), Toast.LENGTH_LONG).show(); return; }
        List<Stroke> photos = new ArrayList<>();
        for (int i = strokes.size() - 1; i >= 0 && photos.size() < 3; i--) {
            Stroke s = strokes.get(i);
            if (isPhoto(s) && !RectF.intersects(box(s), rb)) photos.add(0, s);
        }
        if (photos.isEmpty()) {
            Toast.makeText(this, L.t("Kein Buchfoto auf diesem Board – Seite scannen, dann daneben aus dem Kopf schreiben"), Toast.LENGTH_LONG).show();
            return;
        }
        JSONArray src = new JSONArray();
        for (Stroke p : photos) src.put(snapshot(box(p), java.util.Collections.singletonList(p), 1600f));
        aiKv = new String[]{"quellen[]", src.toString()};
        aiRunOn("abruf", recall, null);
        aiKv = new String[0];
        Toast.makeText(this, L.t("🧠 Buddy vergleicht mit dem Buch …"), Toast.LENGTH_SHORT).show();
    }

    /* ---------- ▦ ORDNEN: circle some clouds, they fly together into a tidy grid – with a bit of dust ---------- */

    private void selArrange() {
        if (placing != null) finishPlacing();
        board.cluster();
        RectF sb = selBounds();
        if (sb == null) return;
        List<float[]> picked = new ArrayList<>();
        for (float[] c : board.clusters) {
            RectF cr = new RectF(c[0], c[1], c[2], c[3]);
            boolean hit = false;
            for (Stroke o : sel) if (RectF.intersects(box(o), cr)) { hit = true; break; }
            if (hit) picked.add(c);
        }
        if (picked.size() < 2) { Toast.makeText(this, L.t("Mindestens zwei Wolken einkreisen"), Toast.LENGTH_SHORT).show(); return; }
        arrangeClusters(picked);
    }

    private void arrangeClusters(List<float[]> picked) {
        if (placing != null) finishPlacing();
        // Rows stay rows: clouds side by side stay side by side (a phrase stays a phrase), the gaps get even.
        int n = picked.size();
        picked.sort((p1, p2) -> Float.compare(p1[1], p2[1]));
        List<List<float[]>> rowsL = new ArrayList<>();
        for (float[] c : picked) {
            List<float[]> row = null;
            for (List<float[]> r : rowsL) {
                float rt = Float.MAX_VALUE, rb = -Float.MAX_VALUE;
                for (float[] q : r) { rt = Math.min(rt, q[1]); rb = Math.max(rb, q[3]); }
                float ov = Math.min(rb, c[3]) - Math.max(rt, c[1]);
                if (ov > Math.min(rb - rt, c[3] - c[1]) * 0.35f) { row = r; break; }
            }
            if (row == null) { row = new ArrayList<>(); rowsL.add(row); }
            row.add(c);
        }
        float gap = dp(84);                                          // more than the cloud gap, so they stay separate clouds
        float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE;
        for (float[] c : picked) { x0 = Math.min(x0, c[0]); y0 = Math.min(y0, c[1]); }
        java.util.Map<float[], float[]> dest = new java.util.IdentityHashMap<>();
        float y = y0;
        for (List<float[]> row : rowsL) {
            row.sort((p1, p2) -> Float.compare(p1[0], p2[0]));
            float x = x0, rh = 0;
            for (float[] c : row) { dest.put(c, new float[]{x, y}); x += c[2] - c[0] + gap; rh = Math.max(rh, c[3] - c[1]); }
            y += rh + gap;
        }
        Move m = new Move();
        List<float[]> shift = new ArrayList<>();                     // per moved stroke: dx, dy
        List<float[]> landing = new ArrayList<>();
        java.util.Set<Stroke> done = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (int i = 0; i < n; i++) {
            float[] c = picked.get(i);
            float tx = dest.get(c)[0], ty = dest.get(c)[1];
            float dx = tx - c[0], dy = ty - c[1];
            landing.add(new float[]{tx, ty, tx + c[2] - c[0], ty + c[3] - c[1], Math.abs(dx) + Math.abs(dy)});
            RectF cr = new RectF(c[0] - 1, c[1] - 1, c[2] + 1, c[3] + 1);
            for (Stroke o : strokes) {
                if (o.eraser || done.contains(o)) continue;
                RectF q = box(o);
                if (!cr.contains(q.centerX(), q.centerY())) continue;
                done.add(o);
                m.moved.add(o);
                m.old.add(java.util.Arrays.copyOf(o.pts, o.pts.length));
                shift.add(new float[]{dx, dy});
            }
        }
        if (m.moved.isEmpty()) return;
        m.count = strokes.size();
        pushMove(m);
        clearSel();
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0, 1);
        a.setDuration(750);
        a.setInterpolator(new android.view.animation.OvershootInterpolator(1.6f));
        a.addUpdateListener(v -> {
            float f = (float) v.getAnimatedValue();
            for (int i = 0; i < m.moved.size(); i++) {
                Stroke o = m.moved.get(i);
                float[] src = m.old.get(i), d = shift.get(i);
                if (o.image != null) { o.pts[0] = src[0] + d[0] * f; o.pts[1] = src[1] + d[1] * f; }
                else for (int k = 0; k + 1 < o.n; k += 3) { o.pts[k] = src[k] + d[0] * f; o.pts[k + 1] = src[k + 1] + d[1] * f; }
            }
            board.rebuild();
        });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator an) {
                save();
                dust(landing);
            }
        });
        a.start();
    }

    /** 💨 💥 ✨ puffs where the clouds landed – the ones that travelled furthest bang the loudest. */
    private void dust(List<float[]> landing) {
        FrameLayout root = (FrameLayout) board.getParent();
        final List<float[]> puffs = new ArrayList<>();               // screen x, y, emoji index, delay, size
        java.util.Random r = new java.util.Random();
        for (float[] l : landing) {
            float far = l[4];
            if (far < dp(10)) continue;
            int k = far > dp(400) ? 6 : 4;
            for (int i = 0; i < k; i++) {
                float bx = l[0] + r.nextFloat() * (l[2] - l[0]), by = r.nextBoolean() ? l[1] : l[3];
                if (r.nextInt(3) == 0) { bx = r.nextBoolean() ? l[0] : l[2]; by = l[1] + r.nextFloat() * (l[3] - l[1]); }
                puffs.add(new float[]{bx * board.zoom + board.tx, by * board.zoom + board.ty, i == 0 && far > dp(300) ? 1 : r.nextInt(3) == 0 ? 2 : 0, r.nextInt(160), dp(22 + r.nextInt(16))});
            }
        }
        if (puffs.isEmpty()) return;
        final String[] em = {"💨", "💥", "✨"};
        final long t0 = SystemClock.uptimeMillis();
        View v = new View(this) {
            final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                long t = SystemClock.uptimeMillis() - t0;
                boolean alive = false;
                for (float[] p : puffs) {
                    float f = (t - p[3]) / 650f;
                    if (f < 0) { alive = true; continue; }
                    if (f > 1) continue;
                    alive = true;
                    tp.setTextSize(p[4] * (0.6f + f * 0.9f));
                    tp.setAlpha((int) (255 * (1 - f)));
                    float dx = (p[0] % 7 - 3) * f * dp(6), dy = -f * dp(18);
                    c.drawText(em[(int) p[2]], p[0] + dx - tp.getTextSize() / 2, p[1] + dy, tp);
                }
                if (alive) postInvalidateOnAnimation();
                else post(() -> root.removeView(this));
            }
        };
        root.addView(v, new FrameLayout.LayoutParams(-1, -1));
    }

    /** ⬜ A white sheet behind the selected ink, so notes stay readable on a busy photo. No live filters, no battery. */
    private void selPaper() {
        RectF r = null;
        for (Stroke o : sel) { if (o.eraser) continue; RectF q = box(o); if (r == null) r = new RectF(q); else r.union(q); }
        if (r == null) return;
        float pad = letterH() * 0.35f;
        r.inset(-pad, -pad);
        String name = "paper.png";
        if (!new File(pictureDir(), name).exists()) {
            Bitmap bm = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
            bm.eraseColor(0xF2FFFFFF);
            try (FileOutputStream out = new FileOutputStream(new File(pictureDir(), name))) { bm.compress(Bitmap.CompressFormat.PNG, 100, out); }
            catch (IOException e) { Toast.makeText(this, L.t("Papier ließ sich nicht speichern"), Toast.LENGTH_SHORT).show(); return; }
            pictures.put(name, bm);
        }
        Stroke p = new Stroke();
        p.image = name;
        p.width = -1;
        p.pts = new float[]{r.left, r.top, r.width(), r.height()};
        p.n = 4;
        int at = strokes.size();                         // above the photo, under all ink (images sit in their own layer)
        strokes.add(at, p);
        Move m = new Move();
        m.added.add(p);
        m.count = strokes.size();
        pushMove(m);
        sel.add(p);                                      // moves together with the words
        board.rebuild();
        save();
        showSelBar();
    }

    private void selColour() {
        for (Stroke o : sel) if (!o.eraser && o.image == null) o.colour = colour;
        board.rebuild();
        save();
    }

    /** ✍ Scribble over words (fast zig-zag) → they're gone. A scribble on empty paper stays as ink. */
    private final java.util.WeakHashMap<Stroke, Long> born = new java.util.WeakHashMap<>();

    private boolean scribbleErase(Stroke st) {
        if (!prefs.getBoolean("scribble", true)) return false;
        if (st.image != null || st.eraser || st.n < 30) return false;
        RectF r = box(st);
        float lh = letterH();
        if (r.width() < lh * 0.8f && r.height() < lh * 0.8f) return false;
        if (r.height() < lh * 0.6f) return false;                         // flat cursive (m, n, u, w) is not a scribble
        float len = 0;
        int turns = 0, dir = 0;
        float lastX = st.pts[0], run = 0;
        for (int k = 3; k + 1 < st.n; k += 3) {
            float dx = st.pts[k] - st.pts[k - 3], dy = st.pts[k + 1] - st.pts[k - 2];
            len += (float) Math.hypot(dx, dy);
            float mx = st.pts[k] - lastX;
            int d = mx > 0 ? 1 : mx < 0 ? -1 : 0;
            if (d != 0 && d != dir) {
                if (dir != 0 && run > lh * 0.5f) turns++;
                if (dir == 0 || run > lh * 0.5f) { dir = d; run = 0; }
            }
            run += Math.abs(mx);
            lastX = st.pts[k];
        }
        if (turns < 8 || len < (r.width() + r.height()) * 3.5f) return false;
        Long t0 = born.get(st);
        RectF zone = new RectF(r);
        zone.inset(-lh * 0.15f, -lh * 0.15f);
        Move m = new Move();
        for (int i = 0; i < strokes.size(); i++) {
            Stroke o = strokes.get(i);
            if (o == st || isAi(o) && o.image == null) continue;
            if (o.image != null) {
                if (!isAi(o) || !zone.contains(box(o).centerX(), box(o).centerY())) continue;
            } else {
                Long tb = born.get(o);                               // written in the same flow (dots, accents) → part of the word
                if (t0 != null && tb != null && t0 - tb < 2500) continue;
                int in = 0, all = 0;
                for (int k = 0; k + 1 < o.n; k += 3) { all++; if (zone.contains(o.pts[k], o.pts[k + 1])) in++; }
                if (all == 0 || in * 10 < all * 6) continue;
            }
            m.deleted.add(o);
            m.at.add(i);
        }
        if (m.deleted.isEmpty()) return false;
        RectF under = null;
        for (Stroke o : m.deleted) { RectF q = box(o); if (under == null) under = new RectF(q); else under.union(q); }
        if (under.width() < r.width() * 0.5f) return false;             // a real scribble covers the words it crosses out
        strokes.removeAll(m.deleted);
        strokes.remove(st);                                  // the scribble itself is never brought back
        m.count = strokes.size();
        pushMove(m);
        board.rebuild();
        save();
        Toast.makeText(this, L.t("✍ Weggekritzelt · ↶ holt es zurück"), Toast.LENGTH_SHORT).show();
        return true;
    }
    private final List<Move> moves = new ArrayList<>();

    private boolean undoMove() {
        if (moves.isEmpty()) return false;
        Move m = moves.get(moves.size() - 1);
        if (m.count != strokes.size()) { if (m.count > strokes.size()) moves.clear(); return false; }   // drew since: normal undo
        moves.remove(moves.size() - 1);
        for (int i = 0; i < m.moved.size(); i++) {
            float[] o = m.old.get(i);
            Stroke s = m.moved.get(i);
            s.pts = java.util.Arrays.copyOf(o, Math.max(o.length, s.pts.length));
            if (i < m.oldW.size()) s.width = m.oldW.get(i);
        }
        strokes.removeAll(m.added);
        for (int i = 0; i < m.deleted.size(); i++) {
            Stroke d = m.deleted.get(i);
            strokes.add(Math.min(m.at.get(i), strokes.size()), d);
        }
        if (m.loop != null) strokes.add(m.loop);
        if (m.arrow != null) strokes.add(m.arrow);
        if (!sel.isEmpty()) clearSel();
        board.rebuild();
        save();
        Toast.makeText(this, L.t("↶ Zurückgesetzt"), Toast.LENGTH_SHORT).show();
        return true;
    }

    /** Is most of this stroke inside the drawn loop (its real shape, not its box)? */
    private static boolean insideLoop(Stroke loop, Stroke o) {
        if (o.image != null) return pip(loop, o.pts[0] + o.pts[2] / 2, o.pts[1] + o.pts[3] / 2);
        int in = 0, all = 0;
        for (int k = 0; k + 1 < o.n; k += 3) { all++; if (pip(loop, o.pts[k], o.pts[k + 1])) in++; }
        return all > 0 && in * 10 >= all * 7;
    }

    private static boolean pip(Stroke c, float x, float y) {
        boolean in = false;
        int m = c.n / 3;
        for (int i = 0, j = m - 1; i < m; j = i++) {
            float xi = c.pts[i * 3], yi = c.pts[i * 3 + 1], xj = c.pts[j * 3], yj = c.pts[j * 3 + 1];
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) in = !in;
        }
        return in;
    }

    /** Shrink / grow a stroke around (ax, ay): points, line width, picture size. */
    private static void scaleAbout(Stroke o, float ax, float ay, float f) {
        if (o.image != null) {
            o.pts[0] = ax + (o.pts[0] - ax) * f;
            o.pts[1] = ay + (o.pts[1] - ay) * f;
            o.pts[2] *= f;
            o.pts[3] *= f;
            return;
        }
        for (int k = 0; k + 1 < o.n; k += 3) { o.pts[k] = ax + (o.pts[k] - ax) * f; o.pts[k + 1] = ay + (o.pts[k + 1] - ay) * f; }
        o.width *= f;
    }

    private static void offset(Stroke o, float dx, float dy) {
        if (o.image != null) { o.pts[0] += dx; o.pts[1] += dy; return; }
        for (int k = 0; k + 1 < o.n; k += 3) { o.pts[k] += dx; o.pts[k + 1] += dy; }
    }

    /** ⭕ Circle an equation (it has an "=") → x is solved step by step under the circle. */
    private boolean circleSolve(Stroke c) {
        if (aiBusy || c.image != null || c.n < 60 || !prefs.getBoolean("circleSolve", true)) return false;
        RectF r = box(c);
        float lh = letterH();
        if (r.width() < lh * 3 || r.height() < lh * 1.2f) return false;
        int last = c.n - 3;
        float gap = (float) Math.hypot(c.pts[0] - c.pts[last], c.pts[1] - c.pts[last + 1]);
        if (gap > Math.max(r.width(), r.height()) * 0.3f) return false;          // not closed: just a line
        float len = 0;
        for (int k = 3; k + 1 < c.n; k += 3) len += (float) Math.hypot(c.pts[k] - c.pts[k - 3], c.pts[k + 1] - c.pts[k - 2]);
        if (len < (r.width() + r.height()) * 1.5f) return false;                 // a loop goes all the way round
        RectF inner = new RectF(r);
        inner.inset(-lh * 0.3f, -lh * 0.3f);
        List<Stroke> in = new ArrayList<>();
        List<RectF> dashes = new ArrayList<>();
        for (Stroke s : strokes) {
            if (s == c || s.eraser || s.image != null) continue;
            RectF q = box(s);
            if (!inner.contains(q)) continue;
            in.add(s);
            if (dash(q, lh)) dashes.add(q);
        }
        if (in.size() < 3) return false;
        boolean eq = false;                                                       // two stacked bars = "="
        for (int i = 0; i < dashes.size() && !eq; i++)
            for (int j = i + 1; j < dashes.size() && !eq; j++) {
                RectF a = dashes.get(i), b = dashes.get(j);
                eq = Math.abs(a.centerX() - b.centerX()) < lh && Math.abs(a.centerY() - b.centerY()) < lh * 0.9f && Math.abs(a.centerY() - b.centerY()) > lh * 0.1f;
            }
        if (!eq) return false;
        Toast.makeText(this, L.t("🧮 Ich löse das …"), Toast.LENGTH_SHORT).show();
        aiRunOn("loesen", in, r);
        return true;
    }

    /** One bar of an "=": short, flat, about letter-sized. */
    private static boolean dash(RectF r, float lh) {
        return r.width() > r.height() * 2.5f && r.width() > lh * 0.25f && r.width() < lh * 4 && r.height() < lh * 0.6f;
    }

    /* ---------- GLATT: tidy a rough shape into a clean one ---------- */

    /** If the just-drawn stroke clearly is a circle/ellipse, a straight line or a box, replace its
     *  points with the clean geometry. Anything that doesn't clearly match (handwriting!) is left as is. */
    private void beautify(Stroke s) {
        int m = s.n / 3;
        if (m < 8) return;
        float minX = 1e9f, minY = 1e9f, maxX = -1e9f, maxY = -1e9f;
        for (int i = 0; i < m; i++) {
            float x = s.pts[i * 3], y = s.pts[i * 3 + 1];
            minX = Math.min(minX, x); maxX = Math.max(maxX, x);
            minY = Math.min(minY, y); maxY = Math.max(maxY, y);
        }
        float w = maxX - minX, h = maxY - minY, diag = (float) Math.hypot(w, h);
        if (diag < dp(24) / board.zoom) return;                 // tiny: a dot or a letter part — leave it
        float x0 = s.pts[0], y0 = s.pts[1], x1 = s.pts[(m - 1) * 3], y1 = s.pts[(m - 1) * 3 + 1];
        boolean closed = (float) Math.hypot(x1 - x0, y1 - y0) < 0.30f * diag;

        if (!closed) {                                           // open: only snap a near-straight line
            float len = (float) Math.hypot(x1 - x0, y1 - y0);
            if (len > 0.60f * diag) {
                float dev = 0;
                for (int i = 0; i < m; i++) dev = Math.max(dev, pointToLine(s.pts[i * 3], s.pts[i * 3 + 1], x0, y0, x1, y1));
                if (dev < 0.06f * len) setPts(s, new float[]{x0, y0, x1, y1});
            }
            return;                                             // open and not straight → handwriting, leave alone
        }
        float cx = (minX + maxX) / 2, cy = (minY + maxY) / 2, rx = w / 2, ry = h / 2;
        if (rx < 1 || ry < 1) return;
        double em = 0, ev = 0; float[] q = new float[m];
        for (int i = 0; i < m; i++) {
            float nx = (s.pts[i * 3] - cx) / rx, ny = (s.pts[i * 3 + 1] - cy) / ry;
            q[i] = (float) Math.sqrt(nx * nx + ny * ny); em += q[i];
        }
        em /= m;
        for (int i = 0; i < m; i++) ev += (q[i] - em) * (q[i] - em);
        if (em > 0.80 && em < 1.20 && Math.sqrt(ev / m) < 0.18) { setPts(s, ellipse(cx, cy, rx, ry)); return; }

        int off = 0;                                            // rectangle: every point hugs a bbox edge
        for (int i = 0; i < m; i++) {
            float x = s.pts[i * 3], y = s.pts[i * 3 + 1];
            float de = Math.min(Math.min(Math.abs(x - minX), Math.abs(x - maxX)), Math.min(Math.abs(y - minY), Math.abs(y - maxY)));
            if (de > 0.12f * diag) off++;
        }
        if (off < m * 0.06f) setPts(s, new float[]{minX, minY, maxX, minY, maxX, maxY, minX, maxY, minX, minY});
    }

    private static void setPts(Stroke s, float[] xy) {
        int pairs = xy.length / 2;
        s.pts = new float[pairs * 3]; s.n = pairs * 3;
        for (int i = 0; i < pairs; i++) { s.pts[i * 3] = xy[i * 2]; s.pts[i * 3 + 1] = xy[i * 2 + 1]; s.pts[i * 3 + 2] = 0.6f; }
    }

    private static float[] ellipse(float cx, float cy, float rx, float ry) {
        int K = 56; float[] o = new float[(K + 1) * 2];
        for (int i = 0; i <= K; i++) { double a = 2 * Math.PI * i / K; o[i * 2] = cx + (float) Math.cos(a) * rx; o[i * 2 + 1] = cy + (float) Math.sin(a) * ry; }
        return o;
    }

    private static float pointToLine(float px, float py, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay, L = dx * dx + dy * dy;
        if (L < 1e-3f) return (float) Math.hypot(px - ax, py - ay);
        float t = Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / L));
        return (float) Math.hypot(px - (ax + t * dx), py - (ay + t * dy));
    }

    /* ---------- pictures ---------- */

    private static final int PICK = 41;
    /** The picture just inserted: it can be moved and sized until a tap beside it. */
    private Stroke placing;
    private final java.util.Map<String, Bitmap> pictures = new java.util.HashMap<>();

    private void pickImage() {
        Intent i = Build.VERSION.SDK_INT >= 33 ? new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES)
            : new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(i, PICK);
        } catch (RuntimeException e) {
            Toast.makeText(this, L.t("Keine Bilder-Auswahl gefunden"), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == SCAN_FULL) {
            if (res != RESULT_OK || data == null) return;
            java.util.ArrayList<String> u = data.getStringArrayListExtra(ScanActivity.EXTRA_URIS);
            if (u == null) return;
            int slot = 0;
            for (String s : u) insertImage(Uri.parse(s), slot++);
            return;
        }
        if (req == SCAN) {
            if (res != RESULT_OK || data == null) return;
            com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult r =
                com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.fromActivityResultIntent(data);
            if (r == null || r.getPages() == null) return;
            int slot = 0;
            for (com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.Page pg : r.getPages()) insertImage(pg.getImageUri(), slot++);
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        if (req == PICK) insertImage(data.getData());
        else if (req == PICK_PDF) insertPdf(data.getData());
        else if (req == PICK_DOC) openDoc(data.getData());
    }

    /* ---------- 📄 Word file side by side with the board ---------- */

    private static final int PICK_DOC = 45;
    private LinearLayout docPane;
    private View docGrip;
    private android.webkit.WebView docWeb;
    private TextView docName;

    private void pickDoc() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.template",
                "application/octet-stream"});
        try {
            startActivityForResult(i, PICK_DOC);
        } catch (RuntimeException e) {
            Toast.makeText(this, L.t("Keine Datei-Auswahl gefunden"), Toast.LENGTH_SHORT).show();
        }
    }

    /** Copies the file into the app (so it's still there next time) and shows it on the left. */
    private void openDoc(Uri uri) {
        String name = "Word";
        try (android.database.Cursor c = getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) name = c.getString(0);
        } catch (Exception ignored) { }
        final String shown = name;
        Toast.makeText(this, L.t("Word-Datei wird geöffnet …"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            File keep = new File(getFilesDir(), "board_doc.docx");
            try (java.io.InputStream in = getContentResolver().openInputStream(uri); FileOutputStream out = new FileOutputStream(keep)) {
                if (in == null) throw new IOException("leer");
                byte[] b = new byte[16384];
                int r;
                while ((r = in.read(b)) > 0) out.write(b, 0, r);
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, L.t("Datei ließ sich nicht öffnen"), Toast.LENGTH_SHORT).show());
                return;
            }
            prefs.edit().putString("docName", shown).putBoolean("docOpen", true).apply();
            showDoc();
        }, "arc-board-doc").start();
    }

    /** Off the UI thread: reads the kept copy and shows it. */
    private void showDoc() {
        File keep = new File(getFilesDir(), "board_doc.docx");
        String html;
        try (java.io.InputStream in = new FileInputStream(keep)) {
            html = DocxHtml.convert(in, night);
        } catch (Exception | OutOfMemoryError e) {
            DiagLog.log("board doc failed: " + e);
            runOnUiThread(() -> Toast.makeText(this, L.t("Nur .docx / .dotx lassen sich lesen (keine alten .doc)"), Toast.LENGTH_LONG).show());
            return;
        }
        final String page = html;
        runOnUiThread(() -> {
            docName.setText(prefs.getString("docName", "Word"));
            docWeb.loadDataWithBaseURL(null, page, "text/html", "utf-8", null);
            docPane.setVisibility(View.VISIBLE);
            docGrip.setVisibility(View.VISIBLE);
            docPane.getRootView().requestApplyInsets();
        });
    }

    private void closeDoc() {
        docPane.setVisibility(View.GONE);
        docGrip.setVisibility(View.GONE);
        docWeb.loadUrl("about:blank");
        prefs.edit().putBoolean("docOpen", false).apply();
        docPane.getRootView().requestApplyInsets();
    }

    /** → BOARD: what you see of the Word page lands on the board as a picture to write on. */
    private void docToBoard() {
        int w = docWeb.getWidth(), h = docWeb.getHeight();
        if (w <= 0 || h <= 0) return;
        Bitmap shot;
        try {
            shot = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError e) {
            return;
        }
        // The WebView paints on the GPU, so draw() gives a blank page: copy the real pixels off the screen.
        int[] at = new int[2];
        docWeb.getLocationInWindow(at);
        android.graphics.Rect src = new android.graphics.Rect(at[0], at[1], at[0] + w, at[1] + h);
        float scale = Math.min(1f, board.getWidth() * 0.8f / w);
        float sw = w * scale, sh = h * scale;
        android.view.PixelCopy.request(getWindow(), src, shot, result -> {
            if (result != android.view.PixelCopy.SUCCESS) {
                Toast.makeText(this, L.t("Seite ließ sich nicht kopieren"), Toast.LENGTH_SHORT).show();
                return;
            }
            placeShot(shot, (board.getWidth() - sw) / 2f, Math.max(dp(90), (board.getHeight() - sh) / 2f), sw, sh);
            Toast.makeText(this, L.t("Seite liegt auf dem Board – schreib drauf"), Toast.LENGTH_SHORT).show();
        }, new android.os.Handler(android.os.Looper.getMainLooper()));
    }

    private static final int PICK_PDF = 42;
    private static final int SCAN = 44;
    private static final int SCAN_FULL = 49;

    /** 📷 SCAN: Google's document scanner – finds the sheet's edges, flattens, straightens, lets you rotate.
     *  Only the clean pages land on the board, side by side. Without Play services: the live camera bubble. */
    private void scanDoc() {
        com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions o =
            new com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(true)
                .setPageLimit(6)
                .setResultFormats(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                .setScannerMode(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build();
        com.google.mlkit.vision.documentscanner.GmsDocumentScanning.getClient(o).getStartScanIntent(this)
            .addOnSuccessListener(sender -> {
                try { startIntentSenderForResult(sender, SCAN, null, 0, 0, 0); }
                catch (Exception e) { toggleCam(); }
            })
            .addOnFailureListener(e -> {
                Toast.makeText(this, L.t("Scanner nicht verfügbar – Live-Kamera stattdessen"), Toast.LENGTH_SHORT).show();
                toggleCam();
            });
    }

    private void pickPdf() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(i, PICK_PDF);
        } catch (RuntimeException e) {
            Toast.makeText(this, L.t("Keine Datei-Auswahl gefunden"), Toast.LENGTH_SHORT).show();
        }
    }

    /** Renders each PDF page to an image and stacks them down the board (so you can write over the sheet). */
    private void insertPdf(Uri uri) {
        if (boardId == null) return;
        if (placing != null) finishPlacing();
        Toast.makeText(this, L.t("PDF wird geladen …"), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            File tmp = new File(getCacheDir(), "in.pdf");
            try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, L.t("PDF ließ sich nicht öffnen"), Toast.LENGTH_SHORT).show());
                return;
            }
            final java.util.List<String> names = new ArrayList<>();
            final java.util.List<float[]> aspect = new ArrayList<>();
            try (android.os.ParcelFileDescriptor pfd = android.os.ParcelFileDescriptor.open(tmp, android.os.ParcelFileDescriptor.MODE_READ_ONLY);
                 android.graphics.pdf.PdfRenderer r = new android.graphics.pdf.PdfRenderer(pfd)) {
                int pages = Math.min(40, r.getPageCount());
                for (int i = 0; i < pages; i++) {
                    try (android.graphics.pdf.PdfRenderer.Page pg = r.openPage(i)) {
                        int pw = pg.getWidth(), ph = pg.getHeight();
                        float k = Math.min(2000f / Math.max(pw, ph), 2f);
                        int bw = Math.max(1, Math.round(pw * k)), bh = Math.max(1, Math.round(ph * k));
                        Bitmap bm = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                        bm.eraseColor(0xFFFFFFFF);          // white sheet behind the page
                        pg.render(bm, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                        String name = Long.toString(System.currentTimeMillis(), 36) + "_" + i + ".png";
                        try (FileOutputStream out = new FileOutputStream(new File(pictureDir(), name))) {
                            bm.compress(Bitmap.CompressFormat.PNG, 85, out);
                        }
                        pictures.put(name, bm);
                        names.add(name);
                        aspect.add(new float[]{bw, bh});
                    }
                }
            } catch (Exception | OutOfMemoryError e) {
                runOnUiThread(() -> Toast.makeText(this, L.t("PDF ließ sich nicht lesen"), Toast.LENGTH_SHORT).show());
                return;
            }
            if (names.isEmpty()) return;
            runOnUiThread(() -> {
                float vw = board.getWidth() / board.zoom, vh = board.getHeight() / board.zoom;
                float w = vw * 0.7f;
                float cx = (board.getWidth() / 2f - board.tx) / board.zoom;
                float y = (board.getHeight() * 0.2f - board.ty) / board.zoom;
                Stroke first = null;
                for (int i = 0; i < names.size(); i++) {
                    float[] a = aspect.get(i);
                    float h = w * a[1] / a[0];
                    Stroke s = new Stroke();
                    s.image = names.get(i);
                    s.width = -1;
                    s.pts = new float[]{cx - w / 2, y, w, h};
                    s.n = 4;
                    strokes.add(s);
                    if (first == null) first = s;
                    y += h + dp(20) / board.zoom;           // next page just below
                }
                redo.clear();
                placing = first;                            // first page is grabbable to move/size the stack start
                board.rebuild();
                showPlaceHint();
                save();
                Toast.makeText(this, names.size() + L.t(" Seite(n) eingefügt"), Toast.LENGTH_SHORT).show();
            });
        }, "arc-board-pdf").start();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        takeShared(intent);
    }

    /* ---------- 📋 TEXT: paste or drag text (e.g. from the Claude chat beside the board) ---------- */

    private void pasteDialog() {
        EditText et = new EditText(this);
        android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
        try {
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                if (t != null) et.setText(t);
            }
        } catch (RuntimeException ignored) { }
        et.setHint(L.t("Text hier einfügen (lange drücken → Einfügen)"));
        et.setMinLines(3);
        et.setPadding(dp(18), dp(12), dp(18), dp(12));
        new AlertDialog.Builder(this).setTitle(L.t("📋 Text aufs Board"))
            .setView(et)
            .setPositiveButton(L.t("Aufs Board"), (d, w) -> placeText(et.getText().toString(), board.getWidth() * 0.3f, board.getHeight() * 0.35f))
            .setNegativeButton(L.t("Abbrechen"), null).show();
    }

    /** Text at a screen point, in your pen colour, in a handwriting font; a picture you can move with the lasso. */
    private void placeText(String text, float sx, float sy) {
        text = text == null ? "" : text.trim().replaceAll("[ \\t]+\n", "\n");
        if (text.isEmpty()) return;
        float[] pt = {sx, sy};
        board.inverse.mapPoints(pt);
        float z = board.zoom;
        float size = dp(24) / z, maxW = Math.max(dp(200), board.getWidth() * 0.55f) / z;
        int col = (colour & 0xFFFFFF) == (ink & 0xFFFFFF) ? ink : colour;
        writeHand(text, pt[0], pt[1], size, maxW, col, false);
        redo.clear();
        board.rebuild();
        save();
        Toast.makeText(this, L.t("📋 Text liegt auf dem Board · LASSO zum Verschieben"), Toast.LENGTH_SHORT).show();
    }

    private boolean softNow() {
        int m = prefs.getInt("soft", 0);
        if (m == 1) return true;
        if (m != 2) return false;
        int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        return h >= 20 || h < 7;
    }

    private String softLabel() {
        int m = prefs.getInt("soft", 0);
        return m == 0 ? L.t("🌙 SANFT") : m == 1 ? L.t("🌙 SANFT: AN") : L.t("🌙 SANFT: AUTO");
    }

    /* ---------- ✚ VORLAGE: ready-made lines in your pen colour (cross, T-accounts, axes) ---------- */

    private void templateMenu() {
        new AlertDialog.Builder(this).setItems(new String[]{
            L.t("✚ Vier Felder (Kreuz)"), L.t("✚ Vier Felder mit je einem T-Konto"), L.t("T  Ein T-Konto"),
            L.t("T T  Zwei T-Konten nebeneinander"), L.t("↗ Koordinatensystem (1 cm)"),
            L.t("▯ A4-Blatt hoch (zum Drucken)"), L.t("▭ A4-Blatt quer (zum Drucken)")}, (d, w) -> {
                if (w >= 5) pagePlace(w == 6); else insertTemplate(w);
            }).show();
    }

    private void insertTemplate(int kind) {
        float W = board.getWidth(), H = board.getHeight();
        if (W == 0) return;
        float x0 = W * 0.1f, x1 = W * 0.9f, y0 = H * 0.2f, y1 = H * 0.8f, cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;
        int col = colour;
        float wd = dp(Math.max(3, width));
        List<float[]> ls = new ArrayList<>();                         // screen lines x1, y1, x2, y2
        switch (kind) {
            case 0: ls.add(new float[]{x0, cy, x1, cy}); ls.add(new float[]{cx, y0, cx, y1}); break;
            case 1: {
                ls.add(new float[]{x0, cy, x1, cy}); ls.add(new float[]{cx, y0, cx, y1});
                float qw = (x1 - x0) / 2, qh = (y1 - y0) / 2;
                for (int q = 0; q < 4; q++) {
                    float qx = x0 + (q % 2) * qw, qy = y0 + (q / 2) * qh;
                    tAccount(ls, qx + qw * 0.18f, qy + qh * 0.28f, qx + qw * 0.82f, qy + qh * 0.92f);
                }
                break;
            }
            case 2: tAccount(ls, W * 0.25f, y0 + (y1 - y0) * 0.15f, W * 0.75f, y1); break;
            case 3: {
                float mid = cx, gap = (x1 - x0) * 0.06f;
                tAccount(ls, x0, y0 + (y1 - y0) * 0.15f, mid - gap, y1);
                tAccount(ls, mid + gap, y0 + (y1 - y0) * 0.15f, x1, y1);
                break;
            }
            default: {
                float cm = paperCell()[0] * 2 * board.zoom, tick = dp(6), ar = dp(12);
                float ox = x0 + (x1 - x0) * 0.12f, oy = y1 - (y1 - y0) * 0.12f;
                ls.add(new float[]{x0, oy, x1, oy}); ls.add(new float[]{ox, y1, ox, y0});
                ls.add(new float[]{x1 - ar, oy - ar * 0.6f, x1, oy}); ls.add(new float[]{x1 - ar, oy + ar * 0.6f, x1, oy});
                ls.add(new float[]{ox - ar * 0.6f, y0 + ar, ox, y0}); ls.add(new float[]{ox + ar * 0.6f, y0 + ar, ox, y0});
                for (float x = ox + cm; x < x1 - ar * 1.5f; x += cm) ls.add(new float[]{x, oy - tick, x, oy + tick});
                for (float x = ox - cm; x > x0 + tick; x -= cm) ls.add(new float[]{x, oy - tick, x, oy + tick});
                for (float y = oy - cm; y > y0 + ar * 1.5f; y -= cm) ls.add(new float[]{ox - tick, y, ox + tick, y});
                for (float y = oy + cm; y < y1 - tick; y += cm) ls.add(new float[]{ox - tick, y, ox + tick, y});
            }
        }
        float[] pt = new float[2];
        for (float[] l : ls) {
            Stroke st = new Stroke();
            st.colour = col;
            st.width = wd / board.zoom;
            for (int k = 0; k <= 8; k++) {
                float f = k / 8f;
                pt[0] = l[0] + (l[2] - l[0]) * f;
                pt[1] = l[1] + (l[3] - l[1]) * f;
                board.inverse.mapPoints(pt);
                st.add(pt[0], pt[1], 0.5f);
            }
            strokes.add(st);
        }
        redo.clear();
        board.rebuild();
        save();
        Toast.makeText(this, L.t("✚ Vorlage gelegt · ↶ nimmt sie Strich für Strich weg"), Toast.LENGTH_SHORT).show();
    }

    /** T-account: top bar over the whole width, the middle line down. */
    private static void tAccount(List<float[]> ls, float l, float t, float r, float b) {
        ls.add(new float[]{l, t, r, t});
        ls.add(new float[]{(l + r) / 2, t, (l + r) / 2, b});
    }

    /** ✎ A note from the edge tab: its lines land in the middle of what you see, at the board's zoom. */
    private void takeQuickNote() {
        org.json.JSONObject doc = NoteDock.read(this, NoteDock.SEND);
        new java.io.File(getFilesDir(), NoteDock.SEND).delete();
        if (doc == null || board.getWidth() == 0) return;
        org.json.JSONArray a = doc.optJSONArray("lines");
        if (a == null || a.length() == 0) return;
        float pw = (float) doc.optDouble("w", 400), ph = (float) doc.optDouble("h", 400);
        float[] c = {board.getWidth() / 2f, board.getHeight() / 2f};
        board.inverse.mapPoints(c);
        float z = board.zoom;
        int added = 0;
        for (int i = 0; i < a.length(); i++) {
            org.json.JSONObject o = a.optJSONObject(i);
            org.json.JSONArray pts = o == null ? null : o.optJSONArray("p");
            if (pts == null || pts.length() < 3) continue;
            Stroke st = new Stroke();
            st.colour = o.optInt("c", ink);
            if ((st.colour & 0xFFFFFF) == 0x1A1A1A) st.colour = ink;       // black ink follows the board's light/dark
            st.width = (float) o.optDouble("w", dp(2.6f)) / z;
            for (int k = 0; k + 2 < pts.length(); k += 3)
                st.add(c[0] + ((float) pts.optDouble(k) - pw / 2) / z, c[1] + ((float) pts.optDouble(k + 1) - ph / 2) / z, (float) pts.optDouble(k + 2));
            strokes.add(st);
            added++;
        }
        if (added == 0) return;
        redo.clear();
        board.rebuild();
        save();
        Toast.makeText(this, L.t("✎ Notiz aufs Board gelegt"), Toast.LENGTH_SHORT).show();
    }

    /** A picture shared to the whiteboard (Teilen → Dr. Overloaded). */
    private void takeShared(Intent i) {
        if (i == null) return;
        if (NoteDock.ACTION_QUICK.equals(i.getAction())) {
            i.setAction(Intent.ACTION_MAIN);
            board.post(this::takeQuickNote);
            return;
        }
        String type = String.valueOf(i.getType());
        boolean word = type.contains("wordprocessingml") || type.contains("msword");
        if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) {
            Uri d = i.getData();
            i.setAction(Intent.ACTION_MAIN);
            board.post(() -> openDoc(d));
            return;
        }
        if (!Intent.ACTION_SEND.equals(i.getAction())) return;
        Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
        if (word && u != null) {
            i.setAction(Intent.ACTION_MAIN);
            board.post(() -> openDoc(u));
            return;
        }
        i.setAction(Intent.ACTION_MAIN);          // only once (not again after a rotation)
        if (u != null) board.post(() -> insertImage(u));
    }

    private File pictureDir() {
        File d = new File(getFilesDir(), "board_img");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** A sticker can carry hidden ink: "emo_x.png#stash_123" – the picture is the part before '#'. */
    private static String file(String image) { int h = image.indexOf('#'); return h < 0 ? image : image.substring(0, h); }

    private Bitmap picture(String name) {
        Bitmap b = pictures.get(name);
        if (b == null) {
            b = android.graphics.BitmapFactory.decodeFile(new File(pictureDir(), file(name)).getPath());
            if (b != null) pictures.put(name, b);
        }
        return b;
    }

    /** Copies the picture into the app (at most 2048 px), puts it in the middle of the view, ready to place. */
    private void insertImage(Uri uri) { insertImage(uri, 0); }

    private void insertImage(Uri uri, int slot) {
        if (boardId == null) return;
        if (placing != null) finishPlacing();
        new Thread(() -> {
            Bitmap b = null;
            try {
                if (Build.VERSION.SDK_INT >= 28) {
                    b = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(getContentResolver(), uri),
                        (dec, info, src) -> {
                            int w = info.getSize().getWidth(), h = info.getSize().getHeight(), sample = 1;
                            while (Math.max(w, h) / sample > 2048) sample *= 2;
                            dec.setTargetSampleSize(sample);
                            dec.setAllocator(android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE);
                        });
                } else {
                    //noinspection deprecation
                    b = android.provider.MediaStore.Images.Media.getBitmap(getContentResolver(), uri);
                }
            } catch (Exception | OutOfMemoryError ignored) {
            }
            if (b == null) {
                runOnUiThread(() -> Toast.makeText(this, L.t("Bild ließ sich nicht öffnen"), Toast.LENGTH_SHORT).show());
                return;
            }
            String name = Long.toString(System.currentTimeMillis(), 36) + ".png";
            try (FileOutputStream out = new FileOutputStream(new File(pictureDir(), name))) {
                b.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (IOException e) {
                runOnUiThread(() -> Toast.makeText(this, L.t("Bild ließ sich nicht speichern"), Toast.LENGTH_SHORT).show());
                return;
            }
            Bitmap pic = b;
            runOnUiThread(() -> {
                pictures.put(name, pic);
                Stroke s = new Stroke();
                s.image = name;
                s.width = -1;
                // 60 % of the visible width, in the middle of what you see.
                float vw = board.getWidth() / board.zoom, vh = board.getHeight() / board.zoom;
                float w = vw * 0.6f, h = w * pic.getHeight() / pic.getWidth();
                if (h > vh * 0.6f) {
                    h = vh * 0.6f;
                    w = h * pic.getWidth() / pic.getHeight();
                }
                // centre, but a little below the sticky header band so a new photo doesn't land under the chips
                float cx = (board.getWidth() / 2f - board.tx) / board.zoom + slot * w * 1.06f, cy = (board.getHeight() * 0.56f + dp(30) - board.ty) / board.zoom;
                s.pts = new float[]{cx - w / 2, cy - h / 2, w, h};
                s.n = 4;
                strokes.add(s);
                redo.clear();
                placing = s;
                board.rebuild();
                showPlaceHint();
                save();
            });
        }, "arc-board-img").start();
    }

    private boolean cropMode;
    private TextView cropChip, placeText;

    /** Crop of a picture as fractions of the original: l, t, r, b (whole picture if never cropped). */
    private static float[] crop(Stroke s) {
        return s.n >= 8 ? new float[]{s.pts[4], s.pts[5], s.pts[6], s.pts[7]} : new float[]{0, 0, 1, 1};
    }

    /** Moves the picked edges by dx/dy on the board; the picture underneath stays put, only the window changes. */
    private void cropBy(Stroke s, int edges, float dx, float dy) {
        float[] c = crop(s);
        if (s.pts.length < 8) s.pts = java.util.Arrays.copyOf(s.pts, 8);
        float sx = s.pts[2] / (c[2] - c[0]), sy = s.pts[3] / (c[3] - c[1]), min = 0.05f;
        if ((edges & 1) != 0) { float nl = Math.max(0, Math.min(c[2] - min, c[0] + dx / sx)); s.pts[0] += (nl - c[0]) * sx; c[0] = nl; }
        if ((edges & 4) != 0) c[2] = Math.min(1, Math.max(c[0] + min, c[2] + dx / sx));
        if ((edges & 2) != 0) { float nt = Math.max(0, Math.min(c[3] - min, c[1] + dy / sy)); s.pts[1] += (nt - c[1]) * sy; c[1] = nt; }
        if ((edges & 8) != 0) c[3] = Math.min(1, Math.max(c[1] + min, c[3] + dy / sy));
        s.pts[2] = (c[2] - c[0]) * sx;
        s.pts[3] = (c[3] - c[1]) * sy;
        System.arraycopy(c, 0, s.pts, 4, 4);
        s.n = 8;
    }

    private void uncrop(Stroke s) {
        if (s.n < 8) return;
        float[] c = crop(s);
        float sx = s.pts[2] / (c[2] - c[0]), sy = s.pts[3] / (c[3] - c[1]);
        s.pts[0] -= c[0] * sx;
        s.pts[1] -= c[1] * sy;
        s.pts[2] = sx;
        s.pts[3] = sy;
        s.n = 4;
    }

    private void setCropMode(boolean on) {
        cropMode = on;
        if (cropChip != null) cropChip.setText(L.t(on ? "✂ FERTIG ZUSCHNEIDEN" : "✂ ZUSCHNEIDEN"));
        if (placeText != null) placeText.setText(L.t(on ? "KANTEN ZIEHEN = ZUSCHNEIDEN" : "ZIEHEN · 2 FINGER = GRÖSSE · LANG DRÜCKEN = BILD WÄHLEN"));
        board.invalidate();
    }

    private void showPlaceHint() {
        if (placeBar == null) {
            android.widget.LinearLayout bar = new android.widget.LinearLayout(this);
            bar.setOrientation(android.widget.LinearLayout.VERTICAL);
            bar.setGravity(Gravity.CENTER_HORIZONTAL);
            bar.setPadding(dp(12), dp(8), dp(12), dp(8));
            GradientDrawable g = new GradientDrawable();
            g.setColor(0xE6121211);
            g.setStroke(dp(1.5f), rust);
            g.setCornerRadius(dp(18));
            bar.setBackground(g);
            placeText = mono(11, 0xFFFFFFFF);
            bar.addView(placeText);
            android.widget.LinearLayout row = new android.widget.LinearLayout(this);
            row.setPadding(0, dp(6), 0, 0);
            cropChip = chip("", v -> setCropMode(!cropMode));
            row.addView(cropChip);
            row.addView(chip(L.t("↺ ORIGINAL"), v -> { if (placing != null) { uncrop(placing); board.rebuild(); save(); } }));
            row.addView(chip(L.t("🗑 LÖSCHEN"), v -> {
                if (placing == null) return;
                strokes.remove(placing);
                redo.clear();
                finishPlacing();
            }));
            row.addView(chip(L.t("✓ FERTIG"), v -> finishPlacing()));
            for (int i = 0; i < row.getChildCount(); i++) {
                android.widget.LinearLayout.LayoutParams lp = (android.widget.LinearLayout.LayoutParams) row.getChildAt(i).getLayoutParams();
                if (lp == null) lp = new android.widget.LinearLayout.LayoutParams(-2, -2);
                lp.setMargins(dp(4), 0, dp(4), 0);
                row.getChildAt(i).setLayoutParams(lp);
            }
            bar.addView(row);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
            lp.topMargin = dp(84);
            ((FrameLayout) board.getParent()).addView(bar, lp);
            placeBar = bar;
        }
        setCropMode(false);
        placeBar.setVisibility(View.VISIBLE);
    }

    private View placeBar;

    private void finishPlacing() {
        cropMode = false;
        if (placeBar != null) placeBar.setVisibility(View.GONE);
        placing = null;
        board.rebuild();
        save();
    }


    private TextView cloudChip;

    /* ---------- ▦ 1:1: squared paper, 5 mm boxes at real size, zoom locked ---------- */

    private TextView paperChip;

    private boolean paperOn() { return prefs.getBoolean("paper11", false); }

    private String paperLabel() { return "1:1"; }

    private static final int BRONZE = 0xFFB0793F, BRONZE_DARK = 0xFF7C5228;

    /** ▦ 1:1 as a round bronze button floating over the board: filled = real size + zoom locked. */
    private TextView paperFab() {
        TextView b = new TextView(this);
        b.setText(paperLabel());
        b.setGravity(Gravity.CENTER);
        b.setTextSize(17);
        b.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
        b.setElevation(dp(10));
        b.setOnClickListener(v -> paperToggle());
        b.setOnLongClickListener(v -> { paperCalibrate(); return true; });
        paintPaperFab(b);
        return b;
    }

    private void paintPaperFab(TextView b) {
        boolean on = paperOn();
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            on ? new int[]{0xFFD39A5C, BRONZE, BRONZE_DARK} : new int[]{0xFFFFFFFF, 0xFFF6EEE4});
        g.setShape(GradientDrawable.OVAL);
        g.setStroke(dp(on ? 2 : 3), on ? 0xFFF3D2A6 : BRONZE);
        b.setBackground(g);
        b.setTextColor(on ? 0xFFFFFFFF : BRONZE_DARK);
    }

    /** Small grey category name before a group of chips. */
    private void group(LinearLayout chips, String name, boolean first) {
        TextView t = mono(9, ink3);
        t.setText((first ? "" : "│  ") + name);
        t.setLetterSpacing(0.18f);
        t.setPadding(dp(first ? 2 : 10), 0, dp(4), 0);
        chips.addView(t);
    }

    /** One 5 mm box in screen pixels at zoom 1 (from the display's real density, times your calibration). */
    float[] paperCell() {
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        float k = prefs.getFloat("paperScale", 1f);
        return new float[]{m.xdpi / 25.4f * 5f * k, m.ydpi / 25.4f * 5f * k};
    }

    private void paperToggle() {
        boolean on = !paperOn();
        prefs.edit().putBoolean("paper11", on).apply();
        if (on && board.zoom != 1f) {                                  // back to real size, around the screen centre
            float f = 1f / board.zoom, cx = board.getWidth() / 2f, cy = board.getHeight() / 2f;
            board.tx = cx - (cx - board.tx) * f;
            board.ty = cy - (cy - board.ty) * f;
            board.zoom = 1f;
            board.update();
        }
        headZoom = 0;
        paintPaperFab(paperChip);
        board.invalidate();
        Toast.makeText(this, on ? L.t("Kariert 5 mm in echter Grösse · Zoom gesperrt · lange drücken = mit Lineal abgleichen")
            : L.t("Zoom wieder frei"), Toast.LENGTH_SHORT).show();
    }

    /** Hold a ruler to the screen: 10 boxes must be 5 cm. Nudge until they are. */
    private void paperCalibrate() {
        float k = prefs.getFloat("paperScale", 1f);
        new AlertDialog.Builder(this).setTitle(L.t("Lineal anlegen: 10 Kästchen = 5 cm"))
            .setMessage(L.t("Jetzt: ") + Math.round(k * 1000) / 10f + " %")
            .setNegativeButton(L.t("− kleiner"), (d, w) -> { prefs.edit().putFloat("paperScale", k * 0.99f).apply(); board.invalidate(); paperCalibrate(); })
            .setPositiveButton(L.t("+ grösser"), (d, w) -> { prefs.edit().putFloat("paperScale", k * 1.01f).apply(); board.invalidate(); paperCalibrate(); })
            .setNeutralButton(L.t("Fertig"), null).show();
    }

    private String cloudLabel() {
        return prefs.getBoolean("clouds", true) ? L.t("☁ WOLKEN") : L.t("☁ AUS");
    }


    /* ---------- the fox (only when you allow mess) ---------- */

    /* ⚔ Anime battle between the buddies (fox vs Robo-Police), drawn over the board; tap to skip. */
    private FrameLayout battleRoot;
    private BattleView battleView;

    private void battle() {
        if (battleRoot == null) return;
        if (battleView != null) { battleView.stop(); return; }         // tap again = stop
        if (mischief != null && mischief.foxHere()) mischief.callPolice();
        float[] mid = {board.getWidth() / 2f, board.getHeight() * 0.52f};
        board.inverse.mapPoints(mid);
        battleView = new BattleView(this, new BattleView.Host() {
            @Override public void toScreen(float[] pt) { board.view.mapPoints(pt); }
            @Override public float zoom() { return board.zoom; }
            @Override public void shake(float dx, float dy) { board.setTranslationX(dx); board.setTranslationY(dy); }
            @Override public void done() {
                board.setTranslationX(0);
                board.setTranslationY(0);
                if (battleView != null) battleRoot.removeView(battleView);
                battleView = null;
            }
        }, mid[0], mid[1], Math.min(board.getWidth(), board.getHeight()));
        // Just above the board and the buddies, under the chips: it is part of the board.
        battleRoot.addView(battleView, battleRoot.indexOfChild(mischief) + 1, new FrameLayout.LayoutParams(-1, -1));
    }

    private Mischief mischief;
    private TextView buddyChip;

    private String buddyLabel() {
        if (mischief != null && mischief.foxHere()) return L.t("🚓 ROBO-POLIZEI");
        return prefs.getBoolean("buddy", false) ? L.t("🦊 CHAOS AN") : L.t("🦊 AUS");
    }

    /*
     * Every half minute or so the fox trots in, goes to something you wrote, rubs it out with its
     * tail and laughs. ↶ won't help – but ↷ (redo) brings it back, and so does the police: tap
     * 🚓 ROBO-POLIZEI and the robot rolls in with blue lights, rubs the fox out with its eraser
     * beam and hands back what was stolen. Touches go through to the board.
     */
    private final class Mischief extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random rnd = new Random();
        private android.graphics.drawable.Drawable foxArt;
        private static final int GONE_ = 0, IN = 1, ERASE = 2, LAUGH = 3, OUT = 4, POLICE = 5;
        private int state = GONE_;
        private long stateAt, nextAt;
        private float fx, fy, tx, ty, sx, sy;
        private Stroke victim;
        private final List<Stroke> stolen = new ArrayList<>();
        private float robotX;

        Mischief() {
            super(BoardActivity.this);
            setClickable(false);
            foxArt = getDrawable(R.drawable.fox);
            planNext();
        }

        boolean foxHere() {
            return state != GONE_ && state != POLICE;
        }

        void planNext() {
            nextAt = SystemClock.uptimeMillis() + 20_000 + rnd.nextInt(25_000);
            invalidate();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            return false;
        }

        private void set(int s) {
            state = s;
            stateAt = SystemClock.uptimeMillis();
            if (buddyChip != null) buddyChip.setText(buddyLabel());
        }

        void callPolice() {
            if (!foxHere()) return;
            set(POLICE);
            robotX = getWidth() + dp(80);
        }

        /** Picks a recent line on screen and heads for it. */
        private boolean start() {
            List<Stroke> onScreen = new ArrayList<>();
            for (int i = strokes.size() - 1; i >= 0 && onScreen.size() < 12; i--) {
                Stroke st = strokes.get(i);
                if (st.eraser || st.image != null || st.n < 3 || st == placing) continue;
                float[] pt = {st.pts[0], st.pts[1]};
                board.view.mapPoints(pt);
                if (pt[0] > dp(40) && pt[0] < getWidth() - dp(40) && pt[1] > dp(120) && pt[1] < getHeight() - dp(120)) onScreen.add(st);
            }
            if (onScreen.isEmpty()) return false;
            victim = onScreen.get(rnd.nextInt(onScreen.size()));
            float[] pt = {victim.pts[0], victim.pts[1]};
            board.view.mapPoints(pt);
            tx = pt[0];
            ty = pt[1];
            boolean fromLeft = rnd.nextBoolean();
            sx = fx = fromLeft ? -dp(90) : getWidth() + dp(90);
            sy = fy = ty + (rnd.nextFloat() - 0.5f) * dp(120);
            set(IN);
            return true;
        }

        @Override
        protected void onDraw(Canvas c) {
            long now = SystemClock.uptimeMillis();
            boolean allowed = prefs.getBoolean("buddy", false);
            if (state == GONE_) {
                if (allowed && now > nextAt && overview == null && placing == null && battleView == null && !start()) planNext();
                if (state == GONE_) {
                    postInvalidateDelayed(1000);
                    return;
                }
            }
            if (!allowed && state != POLICE && state != OUT) set(OUT);
            float t = (now - stateAt) / 1000f;
            switch (state) {
                case IN: {
                    float k = Math.min(1, t / 1.6f);
                    k = k * k * (3 - 2 * k);
                    fx = sx + (tx - dp(30) - sx) * k;
                    fy = sy + (ty - dp(20) - sy) * k;
                    if (k >= 1) set(ERASE);
                    break;
                }
                case ERASE:
                    // Tail wags over the line, then it's gone (kept for the police / redo).
                    fx = tx - dp(30) + (float) Math.sin(t * 18) * dp(10);
                    if (t > 1.2f) {
                        if (strokes.remove(victim)) {
                            stolen.add(victim);
                            redo.add(victim);
                            board.rebuild();
                            save();
                        }
                        set(LAUGH);
                    }
                    break;
                case LAUGH:
                    fy = ty - dp(20) - Math.abs((float) Math.sin(t * 9)) * dp(10);
                    if (t > 2.4f) {
                        sx = fx;
                        sy = fy;
                        set(OUT);
                    }
                    break;
                case OUT: {
                    float k = Math.min(1, t / 1.4f);
                    fx = sx + ((sx < getWidth() / 2f ? -dp(120) : getWidth() + dp(120)) - sx) * k * k;
                    if (k >= 1) {
                        state = GONE_;
                        if (buddyChip != null) buddyChip.setText(buddyLabel());
                        planNext();
                    }
                    break;
                }
                case POLICE: {
                    // The robot rolls in, flashing; then its eraser beam rubs the fox out.
                    float target = fx + dp(110);
                    robotX += (target - robotX) * Math.min(1, 0.08f);
                    boolean beam = t > 1.4f && t < 3.0f;
                    drawRobot(c, robotX, fy, now, beam);
                    if (t > 3.0f) {
                        // Evidence returned.
                        for (Stroke st : stolen) {
                            redo.remove(st);
                            strokes.add(st);
                        }
                        if (!stolen.isEmpty()) {
                            board.rebuild();
                            save();
                        }
                        stolen.clear();
                    }
                    if (t > 4.2f) {
                        state = GONE_;
                        if (buddyChip != null) buddyChip.setText(buddyLabel());
                        nextAt = now + 120_000;          // two minutes of peace
                    }
                    break;
                }
                default:
                    break;
            }
            // The fox (rubbed out from the top by the beam).
            float fw = dp(96), fh = dp(64);
            float erased = state == POLICE ? Math.max(0, Math.min(1, (t - 1.4f) / 1.5f)) : 0;
            if (erased < 1) {
                c.save();
                c.clipRect(fx - fw / 2, fy - fh / 2 + fh * erased, fx + fw / 2, fy + fh / 2);
                boolean left = state == OUT ? sx < getWidth() / 2f : tx < fx;
                if (left) c.scale(-1, 1, fx, fy);
                foxArt.setBounds((int) (fx - fw / 2), (int) (fy - fh / 2), (int) (fx + fw / 2), (int) (fy + fh / 2));
                foxArt.draw(c);
                c.restore();
            }
            if (state == LAUGH) bubble(c, "HAHAHA! 😂", fx, fy - fh / 2 - dp(8));
            if (state == ERASE) bubble(c, L.t("Was ist das denn?"), fx, fy - fh / 2 - dp(8));
            if (state == POLICE && t > 3.0f) bubble(c, L.t("Festgenommen. Beweis zurück. 🤖"), robotX, fy - dp(54));
            postInvalidateOnAnimation();
        }

        private void drawRobot(Canvas c, float x, float y, long now, boolean beam) {
            boolean blue = (now / 180) % 2 == 0;
            p.setStyle(Paint.Style.FILL);
            p.setColor(blue ? 0xFF3C8DFF : 0xFFE8231A);
            c.drawCircle(x, y - dp(40), dp(6), p);
            p.setColor(blue ? 0x553C8DFF : 0x55E8231A);
            c.drawCircle(x, y - dp(40), dp(16), p);
            p.setColor(0xFF1A1A1A);
            c.drawRoundRect(x - dp(22), y - dp(32), x + dp(22), y + dp(6), dp(8), dp(8), p);
            p.setColor(0xFF2BD9FF);
            c.drawCircle(x - dp(9), y - dp(14), dp(4), p);
            c.drawCircle(x + dp(9), y - dp(14), dp(4), p);
            p.setColor(0xFF1A1A1A);
            c.drawRect(x - dp(14), y + dp(6), x + dp(14), y + dp(16), p);
            c.drawCircle(x - dp(12), y + dp(20), dp(6), p);
            c.drawCircle(x + dp(12), y + dp(20), dp(6), p);
            if (beam) {
                p.setColor(0xAAF4F2EC);
                p.setStrokeWidth(dp(10));
                p.setStyle(Paint.Style.STROKE);
                c.drawLine(x - dp(24), y - dp(10), fx + dp(20), fy, p);
                p.setStyle(Paint.Style.FILL);
            }
        }

        private void bubble(Canvas c, String text, float x, float y) {
            p.setTypeface(android.graphics.Typeface.create("casual", android.graphics.Typeface.BOLD));
            p.setTextSize(dp(15));
            float w = p.measureText(text) + dp(20);
            x = Math.max(w / 2 + dp(6), Math.min(getWidth() - w / 2 - dp(6), x));
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xF2FFFFFF);
            c.drawRoundRect(x - w / 2, y - dp(30), x + w / 2, y, dp(12), dp(12), p);
            p.setColor(0xFF1A1A1A);
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText(text, x, y - dp(10), p);
            p.setTextAlign(Paint.Align.LEFT);
        }
    }


    /* ---------- drawing guide for kids ---------- */

    /*
     * Step by step: the next stroke to draw shows as a dashed, pulsing rust shape in the middle of
     * the screen; you trace it with your finger or pen on the board, then "Weiter". Earlier steps
     * stay faint as a guide. Shapes in −1 … 1 around the screen's middle.
     * c x y r = circle · o l t r b = oval · l x1 y1 x2 y2 = line · p x y x y … = polyline ·
     * a l t r b start sweep = arc
     */
    private static final String[] MOTIFS = {L.t("🐱 Katze"), L.t("🏠 Haus"), L.t("☀ Sonne"), L.t("🐟 Fisch"), L.t("🌷 Blume"), L.t("🚗 Auto")};
    private static final String[][][] STEPS = {
        {{L.t("Ein grosser Kreis für den Kopf"), "c 0 0.05 0.55"},
            {L.t("Zwei spitze Ohren oben"), "p -0.5 -0.2 -0.42 -0.75 -0.15 -0.45", "p 0.15 -0.45 0.42 -0.75 0.5 -0.2"},
            {L.t("Zwei Augen"), "o -0.3 -0.12 -0.12 0.08", "o 0.12 -0.12 0.3 0.08"},
            {L.t("Eine kleine Nase und ein Mund wie ein W"), "p -0.06 0.15 0.06 0.15 0 0.23 -0.06 0.15", "p -0.18 0.3 -0.09 0.36 0 0.25 0.09 0.36 0.18 0.3"},
            {L.t("Schnurrhaare – drei auf jeder Seite"), "l -0.25 0.22 -0.75 0.12", "l -0.25 0.27 -0.75 0.28", "l -0.25 0.32 -0.72 0.45",
                "l 0.25 0.22 0.75 0.12", "l 0.25 0.27 0.75 0.28", "l 0.25 0.32 0.72 0.45"}},
        {{L.t("Ein Viereck als Haus"), "p -0.55 -0.05 0.55 -0.05 0.55 0.7 -0.55 0.7 -0.55 -0.05"},
            {L.t("Ein Dreieck als Dach"), "p -0.7 -0.05 0 -0.7 0.7 -0.05"},
            {L.t("Eine Tür in der Mitte"), "p -0.13 0.7 -0.13 0.3 0.13 0.3 0.13 0.7"},
            {L.t("Zwei Fenster"), "p -0.42 0.1 -0.2 0.1 -0.2 0.3 -0.42 0.3 -0.42 0.1", "p 0.2 0.1 0.42 0.1 0.42 0.3 0.2 0.3 0.2 0.1"},
            {L.t("Ein Kamin mit Rauch"), "p 0.3 -0.35 0.3 -0.6 0.45 -0.6 0.45 -0.2", "a 0.32 -0.85 0.5 -0.68 180 270"}},
        {{L.t("Ein Kreis in der Mitte"), "c 0 0 0.35"},
            {L.t("Strahlen rundherum"), "l 0 -0.45 0 -0.75", "l 0 0.45 0 0.75", "l -0.45 0 -0.75 0", "l 0.45 0 0.75 0",
                "l 0.32 -0.32 0.53 -0.53", "l -0.32 -0.32 -0.53 -0.53", "l 0.32 0.32 0.53 0.53", "l -0.32 0.32 -0.53 0.53"},
            {L.t("Augen und ein Lächeln"), "c -0.12 -0.08 0.04", "c 0.12 -0.08 0.04", "a -0.18 -0.1 0.18 0.2 20 140"}},
        {{L.t("Ein langes Oval als Körper"), "o -0.6 -0.32 0.4 0.32"},
            {L.t("Ein Dreieck als Schwanz"), "p 0.38 0 0.75 -0.32 0.75 0.32 0.38 0"},
            {L.t("Ein Auge"), "c -0.35 -0.08 0.06"},
            {L.t("Ein Mund und Schuppen"), "a -0.62 -0.02 -0.48 0.12 270 120", "a -0.2 -0.2 0 0.2 300 120", "a 0 -0.2 0.2 0.2 300 120"},
            {L.t("Blasen nach oben"), "c -0.75 -0.45 0.05", "c -0.85 -0.62 0.07", "c -0.72 -0.8 0.09"}},
        {{L.t("Ein Stiel von unten nach oben"), "l 0 0.8 0 -0.1"},
            {L.t("Zwei Blätter am Stiel"), "o -0.32 0.32 0 0.48", "o 0 0.12 0.32 0.28"},
            {L.t("Ein Kreis als Blütenmitte"), "c 0 -0.3 0.13"},
            {L.t("Fünf Blütenblätter rundherum"), "c 0 -0.55 0.13", "c 0.24 -0.38 0.13", "c 0.15 -0.08 0.13", "c -0.15 -0.08 0.13", "c -0.24 -0.38 0.13"}},
        {{L.t("Der Körper: ein langes Rechteck"), "p -0.75 0 0.75 0 0.75 0.35 -0.75 0.35 -0.75 0"},
            {L.t("Das Dach oben drauf"), "p -0.45 0 -0.3 -0.35 0.3 -0.35 0.5 0"},
            {L.t("Zwei Fenster"), "p -0.35 -0.03 -0.25 -0.28 -0.03 -0.28 -0.03 -0.03", "p 0.05 -0.03 0.05 -0.28 0.27 -0.28 0.4 -0.03"},
            {L.t("Zwei Räder"), "c -0.42 0.38 0.17", "c 0.42 0.38 0.17"},
            {L.t("Licht vorne und hinten"), "o 0.62 0.05 0.75 0.15", "o -0.75 0.05 -0.65 0.15"}}};

    private Guide guide;
    private LinearLayout guideBar;
    private TextView guideText;
    private int guideMotif = -1, guideStep;

    private void pickGuide() {
        new AlertDialog.Builder(this)
            .setTitle(L.t("Was möchtest du zeichnen?"))
            .setItems(MOTIFS, (d, w) -> startGuide(w))
            .show();
    }

    private void startGuide(int motif) {
        guideMotif = motif;
        guideStep = 0;
        FrameLayout root = (FrameLayout) board.getParent();
        if (guideBar == null) {
            guideBar = new LinearLayout(this);
            guideBar.setOrientation(LinearLayout.VERTICAL);
            guideBar.setPadding(dp(18), dp(14), dp(18), dp(14));
            GradientDrawable g = new GradientDrawable();
            g.setColor(card);
            g.setStroke(dp(1.5f), rust);
            g.setCornerRadius(dp(22));
            guideBar.setBackground(g);
            guideBar.setElevation(dp(6));
            guideText = new TextView(this);
            guideText.setTextColor(ink);
            guideText.setTextSize(18);
            guideText.setTypeface(android.graphics.Typeface.create("casual", android.graphics.Typeface.BOLD));
            guideBar.addView(guideText);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.END);
            row.setPadding(0, dp(10), 0, 0);
            row.addView(chip(L.t("✕ ENDE"), v -> stopGuide()));
            row.addView(chip(L.t("← ZURÜCK"), v -> {
                guideStep = Math.max(0, guideStep - 1);
                paintGuide();
            }));
            row.addView(chip(L.t("WEITER →"), v -> {
                guideStep++;
                if (guideStep >= STEPS[guideMotif].length) {
                    guideText.setText(L.t("Super gemacht! 🎉 Jetzt ausmalen – mit den Farben unten."));
                    guide.postDelayed(this::stopGuide, 2600);
                    guideStep = STEPS[guideMotif].length;
                    guide.invalidate();
                    return;
                }
                paintGuide();
            }));
            guideBar.addView(row);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
            lp.setMargins(dp(14), 0, dp(14), dp(110));
            root.addView(guideBar, lp);
        }
        guideBar.setVisibility(View.VISIBLE);
        paintGuide();
    }

    private void paintGuide() {
        if (guideMotif < 0) return;
        String[] step = STEPS[guideMotif][guideStep];
        guideText.setText(L.t("Schritt ") + (guideStep + 1) + "/" + STEPS[guideMotif].length + ": " + step[0] + L.t(". Fahr der gestrichelten Linie nach!"));
        guide.invalidate();
    }

    private void stopGuide() {
        guideMotif = -1;
        if (guideBar != null) guideBar.setVisibility(View.GONE);
        guide.invalidate();
    }

    private final class Guide extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final android.graphics.RectF r = new android.graphics.RectF();

        Guide() {
            super(BoardActivity.this);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            return false;
        }

        @Override
        protected void onDraw(Canvas c) {
            if (guideMotif < 0) return;
            float cx = getWidth() / 2f, cy = getHeight() * 0.45f, k = Math.min(getWidth(), getHeight()) * 0.36f;
            long now = SystemClock.uptimeMillis();
            String[][] steps = STEPS[guideMotif];
            for (int i = 0; i < steps.length && i <= guideStep; i++) {
                boolean cur = i == guideStep;
                p.setPathEffect(cur ? new android.graphics.DashPathEffect(new float[]{dp(12), dp(9)}, -(now / 30f) % dp(21)) : null);
                p.setStrokeWidth(cur ? dp(4) : dp(2));
                p.setColor(cur ? ((int) (160 + 95 * Math.abs(Math.sin(now / 300.0))) << 24) | (rust & 0x00FFFFFF) : (ink3 & 0x00FFFFFF) | 0x55000000);
                for (int j = 1; j < steps[i].length; j++) shape(c, steps[i][j], cx, cy, k);
            }
            p.setPathEffect(null);
            if (guideStep < steps.length) postInvalidateOnAnimation();
        }

        private void shape(Canvas c, String spec, float cx, float cy, float k) {
            String[] t = spec.split(" ");
            float[] v = new float[t.length - 1];
            for (int i = 1; i < t.length; i++) v[i - 1] = Float.parseFloat(t[i]);
            switch (t[0]) {
                case "c":
                    c.drawCircle(cx + v[0] * k, cy + v[1] * k, v[2] * k, p);
                    break;
                case "o":
                    c.drawOval(cx + v[0] * k, cy + v[1] * k, cx + v[2] * k, cy + v[3] * k, p);
                    break;
                case "l":
                    c.drawLine(cx + v[0] * k, cy + v[1] * k, cx + v[2] * k, cy + v[3] * k, p);
                    break;
                case "a":
                    r.set(cx + v[0] * k, cy + v[1] * k, cx + v[2] * k, cy + v[3] * k);
                    c.drawArc(r, v[4], v[5], false, p);
                    break;
                default:
                    path.reset();
                    path.moveTo(cx + v[0] * k, cy + v[1] * k);
                    for (int i = 2; i + 1 < v.length; i += 2) path.lineTo(cx + v[i] * k, cy + v[i + 1] * k);
                    c.drawPath(path, p);
                    break;
            }
        }
    }


    /* ---------- 🗺 ÜBERSICHT: chapters like a zooming presentation – the whole board, then into one topic, back out, next ---------- */

    private LinearLayout tourBar;
    private TourMarks tourMarks;
    private int tourAt = -1;                 // -1 = the overview
    private android.animation.ValueAnimator tourAnim;

    private String chapterKey() { return "chapters_" + boardId; }

    private JSONArray chapters() {
        try { return new JSONArray(prefs.getString(chapterKey(), "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private void saveChapters(JSONArray a) { prefs.edit().putString(chapterKey(), a.toString()).apply(); }

    private static RectF chapterRect(JSONObject o) {
        return new RectF((float) o.optDouble("l"), (float) o.optDouble("t"), (float) o.optDouble("r"), (float) o.optDouble("b"));
    }

    /** Reading order: top to bottom in rows, left to right inside a row. */
    private void sortChapters(JSONArray a) {
        List<JSONObject> l = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) l.add(a.optJSONObject(i));
        float row = paperCell()[1] * 8;
        java.util.Collections.sort(l, (x, y) -> {
            int rx = Math.round((float) x.optDouble("t") / row), ry = Math.round((float) y.optDouble("t") / row);
            if (rx != ry) return Integer.compare(rx, ry);
            return Double.compare(x.optDouble("l"), y.optDouble("l"));
        });
        while (a.length() > 0) a.remove(0);
        for (JSONObject o : l) a.put(o);
    }

    private void chapterFromSel() {
        RectF b = selBounds();
        if (b == null || boardId == null) return;
        float pad = paperCell()[0] * 2;
        b.inset(-pad, -pad);
        EditText e = new EditText(this);
        e.setHint(L.t("z. B. Arbeit, Hebelgesetz, Wirkungsgrad"));
        e.setSingleLine(true);
        new AlertDialog.Builder(this)
            .setTitle(L.t("Kapitel benennen"))
            .setView(e)
            .setPositiveButton("OK", (d, w) -> {
                String t = e.getText().toString().trim();
                JSONArray a = chapters();
                try {
                    a.put(new JSONObject().put("n", t.isEmpty() ? L.t("Kapitel") + " " + (a.length() + 1) : t)
                        .put("l", b.left).put("t", b.top).put("r", b.right).put("b", b.bottom));
                } catch (Exception ignored) { }
                sortChapters(a);
                saveChapters(a);
                clearSel();
                hideSelBar();
                board.invalidate();
                if (tourBar != null) { closeTour(); tourToggle(); }
                Toast.makeText(this, L.t("📍 Kapitel gesetzt · 🗺 ÜBERSICHT zum Durchklicken"), Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton(L.t("Abbrechen"), null)
            .show();
    }

    /** No chapters yet? Take the clouds (groups of ink) as topics. */
    private JSONArray autoChapters() {
        board.cluster();
        JSONArray a = new JSONArray();
        float pad = paperCell()[0];
        int k = 1;
        for (float[] c : board.clusters) {
            try {
                a.put(new JSONObject().put("n", L.t("Thema") + " " + k++).put("auto", true)
                    .put("l", c[0] - pad).put("t", c[1] - pad).put("r", c[2] + pad).put("b", c[3] + pad));
            } catch (Exception ignored) { }
        }
        sortChapters(a);
        for (int i = 0; i < a.length(); i++) try { a.optJSONObject(i).put("n", L.t("Thema") + " " + (i + 1)); } catch (Exception ignored) { }
        return a;
    }

    private JSONArray tourList() {
        JSONArray a = chapters();
        return a.length() > 0 ? a : autoChapters();
    }

    private void tourToggle() {
        if (tourBar != null) { closeTour(); return; }
        if (boardId == null) return;
        FrameLayout root = (FrameLayout) board.getParent();
        JSONArray a = tourList();
        tourMarks = new TourMarks();
        root.addView(tourMarks, root.indexOfChild(board) + 1, new FrameLayout.LayoutParams(-1, -1));
        tourBar = new LinearLayout(this);
        tourBar.setGravity(Gravity.CENTER_VERTICAL);
        tourBar.setPadding(dp(8), dp(6), dp(8), dp(6));
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(card);
        bgd.setStroke(dp(1), line);
        bgd.setCornerRadius(dp(22));
        tourBar.setBackground(bgd);
        tourBar.setElevation(dp(8));
        tourBar.addView(chip(L.t("⌂ ALLES"), v -> tourGo(-1)));
        tourBar.addView(chip("‹", v -> tourStep(-1)));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(this);
        for (int i = 0; i < a.length(); i++) {
            int idx = i;
            TextView c = chip((i + 1) + " · " + a.optJSONObject(i).optString("n"), v -> tourGo(idx));
            c.setTag("ch" + i);
            if (!a.optJSONObject(i).optBoolean("auto")) c.setOnLongClickListener(v -> { chapterEdit(idx); return true; });
            list.addView(c);
        }
        if (a.length() == 0) {
            TextView t = new TextView(this);
            t.setText(L.t("Noch keine Themen – mit LASSO markieren → 📍 KAPITEL"));
            t.setTextColor(ink2);
            t.setPadding(dp(10), 0, dp(10), 0);
            list.addView(t);
        }
        hs.addView(list);
        tourBar.addView(hs, new LinearLayout.LayoutParams(0, -2, 1f));
        tourBar.addView(chip("›", v -> tourStep(1)));
        tourBar.addView(chip("✕", v -> closeTour()));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        lp.setMargins(dp(12), dp(150), dp(12), 0);
        root.addView(tourBar, lp);
        tourAt = -1;
        tourGo(-1);
        if (a.length() > 0 && chapters().length() == 0)
            Toast.makeText(this, L.t("Themen automatisch aus den Wolken · eigene: LASSO → 📍 KAPITEL"), Toast.LENGTH_LONG).show();
    }

    private void closeTour() {
        FrameLayout root = (FrameLayout) board.getParent();
        if (tourBar != null) root.removeView(tourBar);
        if (tourMarks != null) root.removeView(tourMarks);
        tourBar = null;
        tourMarks = null;
        tourAt = -1;
    }

    private void tourStep(int d) {
        int n = tourList().length();
        if (n == 0) return;
        int next = tourAt + d;
        if (next >= n) next = -1;                   // after the last topic: back to the whole picture
        else if (next < -1) next = n - 1;
        tourGo(next);
    }

    /** -1 = fly out to everything; otherwise into that chapter. */
    private void tourGo(int i) {
        JSONArray a = tourList();
        RectF target;
        if (i < 0 || i >= a.length()) {
            i = -1;
            List<Stroke> all = new ArrayList<>();
            for (Stroke s : strokes) if (!s.eraser) all.add(s);
            target = contentBox(all);
            if (target == null) return;
            for (int k = 0; k < a.length(); k++) target.union(chapterRect(a.optJSONObject(k)));
        } else target = chapterRect(a.optJSONObject(i));
        tourAt = i;
        if (tourBar != null) {
            View hl = tourBar.findViewWithTag("ch" + i);
            for (int k = 0; k < a.length(); k++) {
                View c = tourBar.findViewWithTag("ch" + k);
                if (c instanceof TextView) ((TextView) c).setTextColor(k == i ? ink : rust);
            }
            if (hl != null) ((View) hl.getParent().getParent()).post(() -> ((HorizontalScrollView) hl.getParent().getParent()).smoothScrollTo(Math.max(0, hl.getLeft() - dp(40)), 0));
        }
        flyToRect(target);
    }

    /** A presentation-style flight: out a little in the middle, then in to the rectangle. */
    private void flyToRect(RectF r) {
        float w = board.getWidth(), h = board.getHeight();
        float top = dp(210), bottom = dp(90);                 // keep clear of the toolbars and the chapter bar
        float aw = w - dp(48), ah = Math.max(dp(120), h - top - bottom);
        float z1 = paperOn() ? board.zoom : Math.max(0.15f, Math.min(5f, Math.min(aw / Math.max(1, r.width()), ah / Math.max(1, r.height()))));
        float tx1 = w / 2f - r.centerX() * z1, ty1 = top + ah / 2f - r.centerY() * z1;
        final float z0 = board.zoom, tx0 = board.tx, ty0 = board.ty;
        // the screen-centre point in board coordinates, start and end
        final float cx0 = (w / 2f - tx0) / z0, cy0 = (top + ah / 2f - ty0) / z0, cx1 = r.centerX(), cy1 = r.centerY();
        float far = (float) Math.hypot(cx1 - cx0, cy1 - cy0) * Math.min(z0, z1) / Math.max(w, h);
        final float dip = paperOn() ? 0 : Math.min(0.45f, far * 0.5f);
        if (tourAnim != null) tourAnim.cancel();
        tourAnim = android.animation.ValueAnimator.ofFloat(0, 1);
        tourAnim.setDuration(paperOn() ? 650 : 900);
        tourAnim.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        tourAnim.addUpdateListener(v -> {
            float f = (float) v.getAnimatedValue();
            float z = (float) (z0 * Math.pow(z1 / z0, f)) * (1 - dip * (float) Math.sin(Math.PI * f));
            float cx = cx0 + (cx1 - cx0) * f, cy = cy0 + (cy1 - cy0) * f;
            board.zoom = z;
            board.tx = w / 2f - cx * z;
            board.ty = top + ah / 2f - cy * z;
            board.update();
            if (tourMarks != null) tourMarks.invalidate();
        });
        tourAnim.start();
    }

    private void chapterEdit(int i) {
        JSONArray a = chapters();
        if (i >= a.length()) return;
        EditText e = new EditText(this);
        e.setText(a.optJSONObject(i).optString("n"));
        e.setSingleLine(true);
        new AlertDialog.Builder(this)
            .setTitle(L.t("Kapitel"))
            .setView(e)
            .setPositiveButton("OK", (d, w) -> {
                try { a.optJSONObject(i).put("n", e.getText().toString().trim()); } catch (Exception ignored) { }
                saveChapters(a);
                closeTour(); tourToggle();
            })
            .setNeutralButton(L.t("Löschen"), (d, w) -> { a.remove(i); saveChapters(a); closeTour(); tourToggle(); })
            .setNegativeButton(L.t("Abbrechen"), null)
            .show();
    }

    /** The chapter frames over the board: dashed, numbered; a tap on a number flies into it. */
    private final class TourMarks extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final List<RectF> hits = new ArrayList<>();

        TourMarks() { super(BoardActivity.this); }

        @Override protected void onDraw(Canvas c) {
            hits.clear();
            JSONArray a = tourList();
            for (int i = 0; i < a.length(); i++) {
                RectF r = chapterRect(a.optJSONObject(i));
                board.view.mapRect(r);
                boolean on = i == tourAt;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(on ? 2 : 1.5f));
                p.setColor(on ? rust : (rust & 0x00FFFFFF) | 0x88000000);
                p.setPathEffect(on ? null : new android.graphics.DashPathEffect(new float[]{dp(7), dp(6)}, 0));
                c.drawRoundRect(r, dp(10), dp(10), p);
                p.setPathEffect(null);
                String label = (i + 1) + "  " + a.optJSONObject(i).optString("n").toUpperCase(java.util.Locale.ROOT);
                p.setTextSize(dp(12));
                p.setTypeface(android.graphics.Typeface.MONOSPACE);
                p.setLetterSpacing(0.08f);
                float tw = p.measureText(label);
                RectF tag = new RectF(r.left, r.top - dp(26), r.left + tw + dp(20), r.top - dp(2));
                p.setStyle(Paint.Style.FILL);
                p.setColor(on ? rust : card);
                c.drawRoundRect(tag, dp(12), dp(12), p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(1));
                p.setColor(rust);
                c.drawRoundRect(tag, dp(12), dp(12), p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(on ? 0xFFFFFFFF : rust);
                c.drawText(label, tag.left + dp(10), tag.bottom - dp(8), p);
                hits.add(tag);
            }
        }

        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            if (e.getActionMasked() != android.view.MotionEvent.ACTION_DOWN && e.getActionMasked() != android.view.MotionEvent.ACTION_UP) return false;
            for (int i = 0; i < hits.size(); i++) {
                RectF h = new RectF(hits.get(i));
                h.inset(-dp(6), -dp(6));
                if (h.contains(e.getX(), e.getY())) {
                    if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP) tourGo(i == tourAt ? -1 : i);
                    return true;
                }
            }
            return false;                                            // everything else goes on to the board
        }
    }

    /* ---------- 🧮 RECHNER: a small calculator that floats over the board; the result can go onto the board ---------- */

    private LinearLayout calc;
    private TextView calcIn, calcOut;
    private String calcAns = "";

    private void calcToggle() {
        FrameLayout root = (FrameLayout) board.getParent();
        if (calc != null) { root.removeView(calc); calc = null; return; }
        calc = new LinearLayout(this);
        calc.setOrientation(LinearLayout.VERTICAL);
        calc.setPadding(dp(12), dp(8), dp(12), dp(12));
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(card);
        bgd.setStroke(dp(1), line);
        bgd.setCornerRadius(dp(18));
        calc.setBackground(bgd);
        calc.setElevation(dp(12));
        calc.setClickable(true);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        View dash = new View(this);
        dash.setBackgroundColor(rust);
        head.addView(dash, new LinearLayout.LayoutParams(dp(18), dp(2)));
        TextView lab = new TextView(this);
        lab.setText(L.t("RECHNER"));
        lab.setTypeface(android.graphics.Typeface.MONOSPACE);
        lab.setLetterSpacing(0.2f);
        lab.setTextSize(10);
        lab.setTextColor(ink3);
        lab.setPadding(dp(8), dp(8), 0, dp(8));
        head.addView(lab, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView x = new TextView(this);
        x.setText("✕");
        x.setTextColor(ink2);
        x.setPadding(dp(12), dp(6), dp(4), dp(6));
        x.setOnClickListener(v -> calcToggle());
        head.addView(x);
        calc.addView(head);
        float[] down = new float[2];
        head.setOnTouchListener((v, e) -> {                          // drag it by the header
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) { down[0] = e.getRawX() - calc.getTranslationX(); down[1] = e.getRawY() - calc.getTranslationY(); }
            else if (e.getActionMasked() == android.view.MotionEvent.ACTION_MOVE) { calc.setTranslationX(e.getRawX() - down[0]); calc.setTranslationY(e.getRawY() - down[1]); }
            return true;
        });
        calcIn = new TextView(this);
        calcIn.setTextColor(ink);
        calcIn.setTextSize(22);
        calcIn.setGravity(Gravity.END);
        calcIn.setSingleLine(true);
        calcIn.setHorizontallyScrolling(true);
        calcIn.setPadding(dp(6), dp(4), dp(6), 0);
        calc.addView(calcIn);
        calcOut = new TextView(this);
        calcOut.setTextColor(rust);
        calcOut.setTextSize(16);
        calcOut.setGravity(Gravity.END);
        calcOut.setPadding(dp(6), 0, dp(6), dp(8));
        calc.addView(calcOut);
        String[][] keys = {
            {"C", "⌫", "(", ")", "÷"},
            {"sin", "7", "8", "9", "×"},
            {"cos", "4", "5", "6", "−"},
            {"tan", "1", "2", "3", "+"},
            {"√", "^", "0", ".", "="},
            {"π", "g", "%", "ANS", "→"}};
        android.widget.GridLayout g = new android.widget.GridLayout(this);
        g.setColumnCount(5);
        for (String[] row : keys) for (String k : row) {
            TextView b = new TextView(this);
            b.setText(k.equals("→") ? "→ ✎" : k);
            b.setGravity(Gravity.CENTER);
            b.setTextSize(k.length() > 2 ? 13 : 18);
            boolean op = "÷×−+=^→".contains(k) && k.length() == 1;
            b.setTextColor(k.equals("=") || k.equals("→") ? 0xFFFFFFFF : op ? rust : ink);
            GradientDrawable kb = new GradientDrawable();
            kb.setCornerRadius(dp(10));
            kb.setColor(k.equals("=") || k.equals("→") ? rust : bg);
            kb.setStroke(dp(1), line);
            b.setBackground(kb);
            android.widget.GridLayout.LayoutParams lp = new android.widget.GridLayout.LayoutParams();
            lp.width = dp(54);
            lp.height = dp(44);
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            b.setOnClickListener(v -> calcKey(k));
            g.addView(b, lp);
        }
        calc.addView(g);
        TextView hint = new TextView(this);
        hint.setText(L.t("Winkel in Grad · g = 9.81 · → ✎ schreibt es aufs Board"));
        hint.setTextColor(ink3);
        hint.setTextSize(10);
        hint.setPadding(dp(4), dp(6), dp(4), 0);
        calc.addView(hint);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL);
        lp.setMargins(0, 0, dp(70), 0);
        root.addView(calc, lp);
        calcIn.setText(prefs.getString("calcIn", ""));
        calcLive();
    }

    private void calcKey(String k) {
        String t = calcIn.getText().toString();
        switch (k) {
            case "C": t = ""; break;
            case "⌫": t = t.isEmpty() ? t : t.endsWith("sin(") || t.endsWith("cos(") || t.endsWith("tan(") ? t.substring(0, t.length() - 4) : t.substring(0, t.length() - 1); break;
            case "sin": case "cos": case "tan": t += k + "("; break;
            case "√": t += "√("; break;
            case "ANS": t += calcAns; break;
            case "=": {
                String r = calcEval(t);
                if (r != null) { calcAns = r; t = r; }
                else Toast.makeText(this, L.t("Rechnung unvollständig"), Toast.LENGTH_SHORT).show();
                break;
            }
            case "→": calcToBoard(t); return;
            default: t += k;
        }
        calcIn.setText(t);
        prefs.edit().putString("calcIn", t).apply();
        calcLive();
    }

    private void calcLive() {
        String t = calcIn.getText().toString();
        String r = t.isEmpty() ? null : calcEval(t);
        calcOut.setText(r == null || r.equals(t) ? "" : "= " + r);
    }

    /** The current sum and its result in your colour, in the middle of what you see. */
    private void calcToBoard(String t) {
        String r = calcEval(t);
        if (t.isEmpty() || r == null) return;
        float cx = (board.getWidth() / 2f - board.tx) / board.zoom, cy = (board.getHeight() / 2f - board.ty) / board.zoom;
        float size = paperCell()[1] * 1.3f;
        writeHand(r.equals(t) ? t : t + " = " + r, cx, cy, size, size * 30, colour == 0 ? ink : colour, false);
        board.rebuild();
        save();
        Toast.makeText(this, L.t("Aufs Board geschrieben – mit LASSO verschieben"), Toast.LENGTH_SHORT).show();
    }

    /** Result as text, or null when the sum doesn't parse yet. */
    private static String calcEval(String t) {
        try {
            double v = new CalcParser(t).parse();
            if (Double.isNaN(v) || Double.isInfinite(v)) return null;
            if (Math.abs(v - Math.rint(v)) < 1e-9 && Math.abs(v) < 1e15) return Long.toString(Math.round(v));
            String s = new java.math.BigDecimal(v).round(new java.math.MathContext(10)).stripTrailingZeros().toPlainString();
            return s;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** + − × ÷ ^ %, brackets, √, sin/cos/tan in degrees, π, g; an implicit × between "2(" or "2π". */
    private static final class CalcParser {
        private final String s;
        private int i;

        CalcParser(String s) { this.s = s.replace(" ", ""); }

        double parse() {
            double v = sum();
            if (i != s.length()) throw new IllegalArgumentException();
            return v;
        }

        private boolean eat(char c) { if (i < s.length() && s.charAt(i) == c) { i++; return true; } return false; }

        private double sum() {
            double v = product();
            while (true) {
                if (eat('+')) v += product();
                else if (eat('−') || eat('-')) v -= product();
                else return v;
            }
        }

        private double product() {
            double v = power();
            while (true) {
                if (eat('×') || eat('*')) v *= power();
                else if (eat('÷') || eat('/') || eat(':')) v /= power();
                else if (i < s.length() && (s.charAt(i) == '(' || s.charAt(i) == 'π' || s.charAt(i) == '√' || s.charAt(i) == 'g'
                    || s.startsWith("sin", i) || s.startsWith("cos", i) || s.startsWith("tan", i))) v *= power();   // 2(…), 2π
                else return v;
            }
        }

        private double power() {
            double v = unary();
            if (eat('^')) v = Math.pow(v, power());
            return v;
        }

        private double unary() {
            if (eat('−') || eat('-')) return -unary();
            if (eat('+')) return unary();
            double v = atom();
            while (eat('%')) v /= 100;
            return v;
        }

        private double atom() {
            if (eat('(')) { double v = sum(); eat(')'); return v; }       // a missing ")" at the end is forgiven
            if (eat('π')) return Math.PI;
            if (eat('g')) return 9.81;
            if (eat('√')) return Math.sqrt(unary());
            for (String f : new String[]{"sin", "cos", "tan"}) {
                if (s.startsWith(f, i)) {
                    i += 3;
                    double a = Math.toRadians(unary());
                    double r = f.equals("sin") ? Math.sin(a) : f.equals("cos") ? Math.cos(a) : Math.tan(a);
                    return Math.abs(r) < 1e-12 ? 0 : r;
                }
            }
            int st = i;
            while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.' || s.charAt(i) == ',')) i++;
            if (st == i) throw new IllegalArgumentException();
            return Double.parseDouble(s.substring(st, i).replace(',', '.'));
        }
    }

    /* ---------- ▯ A4: a real-size page outline on the board; everything inside prints 1:1 on A4 ---------- */

    private PageMarks pageMarks;

    private String pageKey() { return "a4_" + boardId; }

    /** The page in board units, or null. 1 mm = paperCell / 5, the same scale as the 1:1 paper. */
    private RectF pageRect() {
        if (boardId == null) return null;
        try {
            JSONObject o = new JSONObject(prefs.getString(pageKey(), ""));
            float mm = paperCell()[0] / 5f;
            boolean land = o.optBoolean("land");
            float x = (float) o.optDouble("x"), y = (float) o.optDouble("y");
            return new RectF(x, y, x + (land ? 297 : 210) * mm, y + (land ? 210 : 297) * mm);
        } catch (Exception e) { return null; }
    }

    private boolean pageLand() {
        try { return new JSONObject(prefs.getString(pageKey(), "")).optBoolean("land"); } catch (Exception e) { return false; }
    }

    private void pageSave(float x, float y, boolean land) {
        try { prefs.edit().putString(pageKey(), new JSONObject().put("x", x).put("y", y).put("land", land).toString()).apply(); } catch (Exception ignored) { }
        if (pageMarks != null) pageMarks.invalidate();
    }

    private void pagePlace(boolean land) {
        if (boardId == null) return;
        float mm = paperCell()[0] / 5f, w = (land ? 297 : 210) * mm, h = (land ? 210 : 297) * mm;
        float cx = (board.getWidth() / 2f - board.tx) / board.zoom, cy = (board.getHeight() / 2f - board.ty) / board.zoom;
        pageSave(cx - w / 2, cy - h / 2, land);
        Toast.makeText(this, L.t("▯ A4 in echter Grösse · am Etikett verschieben · 🖨 druckt alles innerhalb"), Toast.LENGTH_LONG).show();
    }

    /** Draws the page area at 200 dpi on white and hands it to Android's print dialog as a one-page A4 PDF. */
    private void pagePrint() {
        RectF r = pageRect();
        if (r != null) printArea(r, pageLand(), false);
    }

    /** 🖨 from SHARE: the A4 page if there is one, otherwise everything on the board, fitted onto A4. */
    private void printBoard() {
        save();
        RectF r = pageRect();
        if (r != null) { printArea(r, pageLand(), false); return; }
        float[] b = board.bounds();
        if (b == null) { Toast.makeText(this, L.t("Noch leer"), Toast.LENGTH_SHORT).show(); return; }
        RectF all = new RectF(b[0], b[1], b[2], b[3]);
        printArea(all, all.width() > all.height() * 1.15f, true);
    }

    /** Only the ink and pictures go on white paper: no dots, no clouds, no tinted background. fit = scale into a 1 cm margin. */
    private void printArea(RectF r, boolean land, boolean fit) {
        int wpx = land ? 2339 : 1654, hpx = land ? 1654 : 2339;
        Bitmap bm;
        try { bm = Bitmap.createBitmap(wpx, hpx, Bitmap.Config.ARGB_8888); }
        catch (OutOfMemoryError e) { Toast.makeText(this, L.t("Zu wenig Speicher zum Drucken"), Toast.LENGTH_SHORT).show(); return; }
        Canvas c = new Canvas(bm);
        c.drawColor(0xFFFFFFFF);
        if (fit) {
            float m = wpx / 21f;                                          // 1 cm at this size
            float k = Math.min((wpx - 2 * m) / Math.max(1, r.width()), (hpx - 2 * m) / Math.max(1, r.height()));
            k = Math.min(k, wpx / (paperCell()[0] / 5f * (land ? 297 : 210)));   // never bigger than real size
            c.translate(m, m);
            c.scale(k, k);
            c.translate(-r.left, -r.top);
        } else {
            float k = wpx / r.width();
            c.scale(k, k);
            c.translate(-r.left, -r.top);
            c.clipRect(r);
        }
        List<Stroke> in = new ArrayList<>();
        for (Stroke st : strokes) if (st.eraser || RectF.intersects(box(st), r)) in.add(st);
        // light ink written at night would vanish on white paper: print it dark
        List<Stroke> swapped = new ArrayList<>();
        List<Integer> was = new ArrayList<>();
        for (Stroke st : in) {
            if (st.image != null || st.eraser) continue;
            int cc = st.colour;
            float lum = (0.299f * ((cc >> 16) & 255) + 0.587f * ((cc >> 8) & 255) + 0.114f * (cc & 255)) / 255f;
            if (lum > 0.85f) { was.add(cc); st.colour = (cc & 0xFF000000) | 0x1A1A1A; swapped.add(st); }
        }
        // the eraser clears to transparent: draw on a clear layer first, then onto the white page
        Bitmap ink = Bitmap.createBitmap(wpx, hpx, Bitmap.Config.ARGB_8888);
        Canvas ic = new Canvas(ink);
        ic.setMatrix(c.getMatrix());
        if (!fit) ic.clipRect(r);
        board.drawLayered(ic, in);
        for (int i = 0; i < swapped.size(); i++) swapped.get(i).colour = was.get(i);
        c.setMatrix(null);
        c.drawBitmap(ink, 0, 0, null);
        ink.recycle();
        File pdf = new File(getCacheDir(), "a4_print.pdf");
        android.graphics.pdf.PdfDocument doc = new android.graphics.pdf.PdfDocument();
        int pw = land ? 842 : 595, ph = land ? 595 : 842;                // A4 in points
        android.graphics.pdf.PdfDocument.Page page = doc.startPage(new android.graphics.pdf.PdfDocument.PageInfo.Builder(pw, ph, 1).create());
        Paint fp = new Paint(Paint.FILTER_BITMAP_FLAG);
        page.getCanvas().drawBitmap(bm, null, new RectF(0, 0, pw, ph), fp);
        doc.finishPage(page);
        try (FileOutputStream out = new FileOutputStream(pdf)) { doc.writeTo(out); }
        catch (IOException e) { doc.close(); Toast.makeText(this, L.t("PDF ließ sich nicht schreiben"), Toast.LENGTH_SHORT).show(); return; }
        doc.close();
        bm.recycle();
        String name = String.valueOf(title.getText()).trim();
        if (name.isEmpty()) name = "ARC Board";
        final String job = name;
        android.print.PrintManager pm = (android.print.PrintManager) getSystemService(PRINT_SERVICE);
        android.print.PrintAttributes attrs = new android.print.PrintAttributes.Builder()
            .setMediaSize(land ? android.print.PrintAttributes.MediaSize.ISO_A4.asLandscape() : android.print.PrintAttributes.MediaSize.ISO_A4)
            .setMinMargins(android.print.PrintAttributes.Margins.NO_MARGINS)
            .setColorMode(android.print.PrintAttributes.COLOR_MODE_COLOR).build();
        pm.print(job, new android.print.PrintDocumentAdapter() {
            @Override public void onLayout(android.print.PrintAttributes o, android.print.PrintAttributes n, android.os.CancellationSignal cs,
                                           LayoutResultCallback cb, Bundle extras) {
                if (cs.isCanceled()) { cb.onLayoutCancelled(); return; }
                cb.onLayoutFinished(new android.print.PrintDocumentInfo.Builder(job + ".pdf")
                    .setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(1).build(), true);
            }

            @Override public void onWrite(android.print.PageRange[] pages, android.os.ParcelFileDescriptor dest, android.os.CancellationSignal cs,
                                          WriteResultCallback cb) {
                try (FileInputStream in = new FileInputStream(pdf); FileOutputStream out = new FileOutputStream(dest.getFileDescriptor())) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    cb.onWriteFinished(new android.print.PageRange[]{android.print.PageRange.ALL_PAGES});
                } catch (IOException e) {
                    cb.onWriteFailed(e.getMessage());
                }
            }
        }, attrs);
    }

    /** The A4 outline: thin ink frame, a dashed 1 cm margin, and a label to drag it, print it or take it away. */
    private final class PageMarks extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF grip = new RectF(), print = new RectF(), close = new RectF();
        private float lastX, lastY;
        private boolean dragging;

        PageMarks() { super(BoardActivity.this); }

        @Override protected void onDraw(Canvas c) {
            RectF r = pageRect();
            if (r == null) { grip.setEmpty(); print.setEmpty(); close.setEmpty(); return; }
            float mm = paperCell()[0] / 5f;
            RectF in = new RectF(r.left + 10 * mm, r.top + 10 * mm, r.right - 10 * mm, r.bottom - 10 * mm);
            board.view.mapRect(r);
            board.view.mapRect(in);
            p.setStyle(Paint.Style.STROKE);
            p.setPathEffect(null);
            p.setStrokeWidth(dp(1.5f));
            p.setColor(ink2);
            c.drawRect(r, p);
            p.setStrokeWidth(dp(1));
            p.setColor((ink3 & 0x00FFFFFF) | 0x77000000);
            p.setPathEffect(new android.graphics.DashPathEffect(new float[]{dp(5), dp(5)}, 0));
            c.drawRect(in, p);
            p.setPathEffect(null);
            p.setTextSize(dp(12));
            p.setTypeface(android.graphics.Typeface.MONOSPACE);
            p.setLetterSpacing(0.1f);
            String a = pageLand() ? "⠿ A4 QUER" : "⠿ A4", b = L.t("🖨 DRUCKEN"), x = "✕";
            float h = dp(28), y = r.top - h - dp(4), gx = r.left;
            gx = tag(c, grip, a, gx, y, h, false);
            gx = tag(c, print, b, gx + dp(6), y, h, true);
            tag(c, close, x, gx + dp(6), y, h, false);
        }

        private float tag(Canvas c, RectF into, String s, float x, float y, float h, boolean main) {
            float w = p.measureText(s) + dp(22);
            into.set(x, y, x + w, y + h);
            p.setStyle(Paint.Style.FILL);
            p.setColor(main ? rust : card);
            c.drawRoundRect(into, h / 2, h / 2, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(1));
            p.setColor(main ? rust : line);
            c.drawRoundRect(into, h / 2, h / 2, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(main ? 0xFFFFFFFF : ink2);
            c.drawText(s, x + dp(11), y + h / 2 + dp(4), p);
            return into.right;
        }

        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            float ex = e.getX(), ey = e.getY();
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    dragging = grip.contains(ex, ey);
                    lastX = ex; lastY = ey;
                    return dragging || print.contains(ex, ey) || close.contains(ex, ey);
                case android.view.MotionEvent.ACTION_MOVE:
                    if (dragging) {
                        RectF r = pageRect();
                        if (r != null) pageSave(r.left + (ex - lastX) / board.zoom, r.top + (ey - lastY) / board.zoom, pageLand());
                        lastX = ex; lastY = ey;
                    }
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                    if (!dragging && print.contains(ex, ey)) pagePrint();
                    else if (!dragging && close.contains(ex, ey)) { prefs.edit().remove(pageKey()).apply(); invalidate(); }
                    dragging = false;
                    return true;
                default:
                    dragging = false;
                    return true;
            }
        }
    }
}
