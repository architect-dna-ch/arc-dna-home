package ch.architectdna.home;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.wallpaper.WallpaperService;
import android.view.SurfaceHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * ARC Sticker Wall — a live wallpaper for the lock and home screen: a slab of die-cut stickers that
 * float, tilt and swap, each one a line of earned show-off. 50 designs, drawn in code (no images).
 *
 * Tap (double tap on most launchers) = a fresh shuffle. Every ~12 s one sticker peels off and a new one
 * slaps on. 30 fps while visible, nothing while hidden.
 */
public class StickerWallpaper extends WallpaperService {

    // shape ids
    static final int PILL = 0, RECT = 1, CIRCLE = 2, BURST = 3, TAG = 4, HEX = 5, BUBBLE = 6, TICKET = 7, SHIELD = 8, STAR = 9;

    /** text (\n = line break), shape, fill, ink, accent */
    static final Object[][] STICKERS = {
        {"SHIPPED\nBEFORE\nBREAKFAST", BURST, 0xFFFFD23F, 0xFF1A1A1A, 0xFFE5472F},
        {"447 BUILDS\n22 DAYS", TICKET, 0xFF1A1A1A, 0xFFFFFFFF, 0xFFE5472F},
        {"BUILT,\nNOT BOUGHT", CIRCLE, 0xFFE5472F, 0xFFFFFFFF, 0xFF1A1A1A},
        {"ARCHITECT\nOF MY OWN OS", SHIELD, 0xFF2D5BFF, 0xFFFFFFFF, 0xFFFFD23F},
        {"ZERO ADS\nZERO TRACKING", RECT, 0xFF0E0E0D, 0xFF2BD96B, 0xFF2BD96B},
        {"MADE IN\nBERN 🐻", CIRCLE, 0xFFFFFFFF, 0xFFB5271E, 0xFFB5271E},
        {"SOLO DEV\nFULL SEND", PILL, 0xFF7B2FF7, 0xFFFFFFFF, 0xFFFFD23F},
        {"NO TEMPLATE.\nEVER.", TAG, 0xFFF4F2EC, 0xFF1A1A1A, 0xFFE5472F},
        {"PIXEL\nPERFECT\nOR NOTHING", HEX, 0xFF00C2A8, 0xFF0E0E0D, 0xFFFFFFFF},
        {"I DESIGN\nI CODE\nI SHIP", RECT, 0xFFFFFFFF, 0xFF1A1A1A, 0xFFE5472F},
        {"5 LAUNCHERS\nDEEP", BUBBLE, 0xFFFF7A00, 0xFFFFFFFF, 0xFF1A1A1A},
        {"OFFLINE\nVOICE ✓", CIRCLE, 0xFF1A1A1A, 0xFFFFD23F, 0xFFFFD23F},
        {"VINYL IN\nA MUSIC APP", CIRCLE, 0xFF111111, 0xFFF4F2EC, 0xFFE5472F},
        {"MY PHONE\nRUNS MY CODE", PILL, 0xFF2BD96B, 0xFF0E0E0D, 0xFF0E0E0D},
        {"PLAY STORE\nLOADING…", TICKET, 0xFF34A853, 0xFFFFFFFF, 0xFFFFD23F},
        {"KING\nMODE 👑", STAR, 0xFFFFD23F, 0xFF1A1A1A, 0xFF7B2FF7},
        {"BOXER ·\nBUILDER", SHIELD, 0xFFB5271E, 0xFFFFFFFF, 0xFFF4F2EC},
        {"PING PONG\n> SMALL TALK", PILL, 0xFFF4F2EC, 0xFF1A1A1A, 0xFF2D5BFF},
        {"STEP OUT.\nSTEER.", CIRCLE, 0xFF0E0E0D, 0xFFE5472F, 0xFFF4F2EC},
        {"PRESSURE\nMAKES\nDIAMONDS 💎", HEX, 0xFF9AD7FF, 0xFF0E0E0D, 0xFF2D5BFF},
        {"UNDEFEATED\nBY BUGS*", BURST, 0xFF2BD96B, 0xFF0E0E0D, 0xFF0E0E0D},
        {"HOTFIX\nHERO", SHIELD, 0xFFE5472F, 0xFFFFD23F, 0xFFFFD23F},
        {"git push\n--courage", RECT, 0xFF0D1117, 0xFF58A6FF, 0xFF2BD96B},
        {"COMPILED,\nNOT\nCOMPLAINED", TAG, 0xFFFFD23F, 0xFF1A1A1A, 0xFFB5271E},
        {"DARK MODE\nBY DEFAULT", PILL, 0xFF000000, 0xFFFFFFFF, 0xFF7B2FF7},
        {"BUILT\nIN A DAY", STAR, 0xFFFF4FA3, 0xFFFFFFFF, 0xFF1A1A1A},
        {"CUSTOM\nEVERYTHING", BUBBLE, 0xFF2D5BFF, 0xFFFFFFFF, 0xFFFFD23F},
        {"HAND-MADE\nSOFTWARE", CIRCLE, 0xFFF4E1C1, 0xFF5A3A1A, 0xFFB5271E},
        {"LIMITED\nEDITION\nHUMAN", TICKET, 0xFFFFFFFF, 0xFF7B2FF7, 0xFF7B2FF7},
        {"1 OF 1", BURST, 0xFF1A1A1A, 0xFFFFD23F, 0xFFE5472F},
        {"SELF-TAUGHT\nSELF-SHIPPED", RECT, 0xFF00C2A8, 0xFFFFFFFF, 0xFF0E0E0D},
        {"ARC·DNA\nSYSTEMS", HEX, 0xFF0E0E0D, 0xFFF4F2EC, 0xFFE5472F},
        {"LATE START\nFAST FINISH", PILL, 0xFFFF7A00, 0xFF1A1A1A, 0xFFFFFFFF},
        {"HARDWARE: XIAOMI\nSOFTWARE: ME", TAG, 0xFFFF6900, 0xFFFFFFFF, 0xFF1A1A1A},
        {"MY TABLET\nOBEYS\nMY PHONE", BUBBLE, 0xFF1A1A1A, 0xFF2BD96B, 0xFF2BD96B},
        {"BLUETOOTH\nWHISPERER", CIRCLE, 0xFF0082FC, 0xFFFFFFFF, 0xFFFFFFFF},
        {"SONG HANDOFF\nMASTER 🎧", RECT, 0xFFE5472F, 0xFFFFFFFF, 0xFFFFD23F},
        {"FREE APPS.\nREAL ONES.", SHIELD, 0xFF2BD96B, 0xFF0E0E0D, 0xFFFFFFFF},
        {"LOW BUDGET\nHIGH OUTPUT", TICKET, 0xFFFFD23F, 0xFF1A1A1A, 0xFF1A1A1A},
        {"QUIET MIND\nIS A FLEX", PILL, 0xFFDCD6F7, 0xFF3A2A7A, 0xFF7B2FF7},
        {"STILL HERE.\nSTILL\nBUILDING.", STAR, 0xFFE5472F, 0xFFFFFFFF, 0xFFFFD23F},
        {"UX > EGO\n(ALSO EGO)", BURST, 0xFFF4F2EC, 0xFF1A1A1A, 0xFF2D5BFF},
        {"SPEED IS\nA FEATURE ⚡", TAG, 0xFF1A1A1A, 0xFFFFD23F, 0xFFFFD23F},
        {"STAY\nCURIOUS", CIRCLE, 0xFF7B2FF7, 0xFFFFFFFF, 0xFF2BD96B},
        {"UX SNIPER\n🎯", HEX, 0xFFFFFFFF, 0xFFE5472F, 0xFF1A1A1A},
        {"NO MEETING\nCOULD STOP ME", BUBBLE, 0xFFFFD23F, 0xFF1A1A1A, 0xFFE5472F},
        {"CODE\nBY NIGHT\nFIGHT BY DAY", SHIELD, 0xFF0E0E0D, 0xFFE5472F, 0xFFF4F2EC},
        {"SIGNED WITH\nARCHITECT-DNA", RECT, 0xFFFF6A2B, 0xFFFFFFFF, 0xFFFFFFFF},
        {"FOCUS\nIS MY\nSUPERPOWER", STAR, 0xFF00C2A8, 0xFF0E0E0D, 0xFFFFFFFF},
        {"BRAIN AT\nTHE WHEEL 🧠", PILL, 0xFFFF4FA3, 0xFF1A1A1A, 0xFF1A1A1A},
    };

    @Override
    public Engine onCreateEngine() { return new Wall(); }

    private final class Wall extends Engine {
        private final Handler h = new Handler(Looper.getMainLooper());
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random rnd = new Random();
        private final List<Slot> slots = new ArrayList<>();
        private boolean visible;
        private int w, ht;
        private float density, offset;
        private long nextSwap;

        private final Runnable frame = this::draw;

        /** One placed sticker. */
        private final class Slot {
            int idx; float x, y, size, rot, phase, pop = 1f; long bornAt; boolean leaving; long leftAt;
        }

        @Override public void onCreate(SurfaceHolder holder) {
            super.onCreate(holder);
            density = getResources().getDisplayMetrics().density;
            setTouchEventsEnabled(false);
        }

        @Override public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            super.onSurfaceChanged(holder, format, width, height);
            w = width; ht = height;
            layout();
            draw();
        }

        @Override public void onVisibilityChanged(boolean v) {
            visible = v;
            if (v) { nextSwap = SystemClock.uptimeMillis() + 4000; draw(); } else h.removeCallbacks(frame);
        }

        @Override public void onSurfaceDestroyed(SurfaceHolder holder) { visible = false; h.removeCallbacks(frame); super.onSurfaceDestroyed(holder); }

        @Override public void onOffsetsChanged(float xo, float yo, float xs, float ys, int xp, int yp) { offset = xo; }

        @Override public Bundle onCommand(String action, int x, int y, int z, Bundle extras, boolean result) {
            if ("android.wallpaper.tap".equals(action)) { layout(); }
            return null;
        }

        /** A loose grid with jitter, so stickers overlap a little, like a real laptop lid. */
        private void layout() {
            slots.clear();
            if (w == 0) return;
            float cell = Math.min(w, ht) / (w > ht ? 3.4f : 2.7f);
            int cols = Math.max(2, Math.round(w / cell)), rows = Math.max(3, Math.round(ht / cell));
            float cw = w / (float) cols, ch = ht / (float) rows;
            List<Integer> bag = new ArrayList<>();
            for (int i = 0; i < STICKERS.length; i++) bag.add(i);
            java.util.Collections.shuffle(bag, rnd);
            int k = 0;
            long now = SystemClock.uptimeMillis();
            for (int r = 0; r < rows; r++) for (int c = 0; c < cols; c++) {
                Slot s = new Slot();
                s.idx = bag.get(k++ % bag.size());
                s.size = Math.min(cw, ch) * (0.82f + rnd.nextFloat() * 0.28f);
                s.x = cw * (c + 0.5f) + (rnd.nextFloat() - 0.5f) * cw * 0.25f;
                s.y = ch * (r + 0.5f) + (rnd.nextFloat() - 0.5f) * ch * 0.25f;
                s.rot = (rnd.nextFloat() - 0.5f) * 26f;
                s.phase = rnd.nextFloat() * 6.28f;
                s.bornAt = now + (r * cols + c) * 45L;    // slap on one after another
                s.pop = 0f;
                slots.add(s);
            }
        }

        private void swapOne(long now) {
            if (slots.isEmpty()) return;
            Slot old = slots.get(rnd.nextInt(slots.size()));
            if (old.leaving) return;
            old.leaving = true;
            old.leftAt = now;
            Slot s = new Slot();
            java.util.Set<Integer> used = new java.util.HashSet<>();
            for (Slot o : slots) used.add(o.idx);
            do { s.idx = rnd.nextInt(STICKERS.length); } while (used.contains(s.idx) && used.size() < STICKERS.length);
            s.size = old.size; s.x = old.x + (rnd.nextFloat() - 0.5f) * 30 * density; s.y = old.y + (rnd.nextFloat() - 0.5f) * 30 * density;
            s.rot = (rnd.nextFloat() - 0.5f) * 26f; s.phase = rnd.nextFloat() * 6.28f; s.bornAt = now + 350; s.pop = 0f;
            slots.add(s);
        }

        private void draw() {
            h.removeCallbacks(frame);
            SurfaceHolder holder = getSurfaceHolder();
            Canvas c = null;
            long now = SystemClock.uptimeMillis();
            if (visible && now > nextSwap) { swapOne(now); nextSwap = now + 12_000; }
            try {
                c = holder.lockCanvas();
                if (c != null) paint(c, now);
            } catch (RuntimeException ignored) {
            } finally {
                if (c != null) try { holder.unlockCanvasAndPost(c); } catch (RuntimeException ignored) { }
            }
            if (visible) h.postDelayed(frame, 33);
        }

        private void paint(Canvas c, long now) {
            // the "lid": dark brushed grey, like the tablet back
            p.setShader(new LinearGradient(0, 0, w, ht, 0xFF2A2B2E, 0xFF151618, Shader.TileMode.CLAMP));
            p.setStyle(Paint.Style.FILL);
            c.drawRect(0, 0, w, ht, p);
            p.setShader(null);
            float t = now / 1000f, par = (offset - 0.5f) * 40 * density;
            for (int i = 0; i < slots.size(); i++) {
                Slot s = slots.get(i);
                float age = (now - s.bornAt) / 260f;
                if (age < 0) continue;
                s.pop = Math.min(1f, age);
                float scale = s.pop < 1 ? 1.35f - 0.35f * ease(s.pop) : 1f, alpha = 1f;
                if (s.leaving) {
                    float out = (now - s.leftAt) / 450f;
                    if (out >= 1) { slots.remove(i--); continue; }
                    scale = 1f + 0.15f * out; alpha = 1f - out;
                }
                float bob = (float) Math.sin(t * 0.7f + s.phase) * 3.5f * density;
                float tilt = s.rot + (float) Math.sin(t * 0.4f + s.phase) * 2.2f;
                c.save();
                c.translate(s.x + par * (0.6f + (i % 3) * 0.2f), s.y + bob);
                c.rotate(tilt);
                c.scale(scale, scale);
                drawSticker(c, STICKERS[s.idx], s.size, alpha);
                c.restore();
            }
        }

        private float ease(float f) { return 1 - (1 - f) * (1 - f); }

        /** Die-cut sticker: drop shadow, thick white border, coloured shape, bold centred text. */
        private void drawSticker(Canvas c, Object[] st, float size, float alpha) {
            String text = (String) st[0];
            int shape = (Integer) st[1], fill = (Integer) st[2], ink = (Integer) st[3], accent = (Integer) st[4];
            float wv = size, hv = size;
            if (shape == PILL || shape == TAG || shape == TICKET || shape == RECT) hv = size * 0.62f;
            Path path = shapePath(shape, wv, hv);
            int a = (int) (255 * alpha);
            // shadow
            c.save();
            c.translate(3 * density, 5 * density);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb((int) (90 * alpha), 0, 0, 0));
            c.drawPath(path, p);
            c.restore();
            // white die-cut border
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(9 * density);
            p.setColor(Color.argb(a, 255, 255, 255));
            c.drawPath(path, p);
            // body
            p.setStyle(Paint.Style.FILL);
            p.setColor((fill & 0xFFFFFF) | (a << 24));
            c.drawPath(path, p);
            // accent: inner hairline
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2 * density);
            p.setColor((accent & 0xFFFFFF) | ((int) (a * 0.8f) << 24));
            c.save();
            c.scale(0.9f, 0.9f);
            c.drawPath(path, p);
            c.restore();
            // text, fitted
            String[] lines = text.split("\n");
            p.setStyle(Paint.Style.FILL);
            p.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
            p.setTextAlign(Paint.Align.CENTER);
            float box = wv * (shape == CIRCLE || shape == BURST || shape == STAR || shape == HEX || shape == SHIELD ? 0.66f : 0.82f);
            float ts = hv * 0.8f / (lines.length * 1.12f);
            p.setTextSize(ts);
            float widest = 0;
            for (String l : lines) widest = Math.max(widest, p.measureText(l));
            if (widest > box) { ts *= box / widest; p.setTextSize(ts); }
            p.setColor((ink & 0xFFFFFF) | (a << 24));
            float lh = ts * 1.08f, y0 = -lh * (lines.length - 1) / 2f + ts * 0.36f;
            for (int i = 0; i < lines.length; i++) c.drawText(lines[i], 0, y0 + i * lh, p);
            p.setTextAlign(Paint.Align.LEFT);
        }

        private Path shapePath(int shape, float wv, float hv) {
            Path path = new Path();
            float hw = wv / 2, hh = hv / 2;
            switch (shape) {
                case PILL: path.addRoundRect(new RectF(-hw, -hh, hw, hh), hh, hh, Path.Direction.CW); break;
                case RECT: path.addRoundRect(new RectF(-hw, -hh, hw, hh), 10 * density, 10 * density, Path.Direction.CW); break;
                case CIRCLE: path.addCircle(0, 0, hw, Path.Direction.CW); break;
                case BURST: star(path, 16, hw, hw * 0.84f); break;
                case STAR: star(path, 5, hw, hw * 0.55f); break;
                case HEX: poly(path, 6, hw); break;
                case TAG: {
                    float n = hh * 0.7f;
                    path.moveTo(-hw + n, -hh); path.lineTo(hw, -hh); path.lineTo(hw, hh); path.lineTo(-hw + n, hh); path.lineTo(-hw, 0); path.close();
                    path.addCircle(-hw + n * 0.9f, 0, hh * 0.13f, Path.Direction.CCW);
                    break;
                }
                case TICKET: {
                    path.addRoundRect(new RectF(-hw, -hh, hw, hh), 8 * density, 8 * density, Path.Direction.CW);
                    Path bite = new Path();
                    bite.addCircle(-hw, 0, hh * 0.28f, Path.Direction.CW);
                    bite.addCircle(hw, 0, hh * 0.28f, Path.Direction.CW);
                    path.op(bite, Path.Op.DIFFERENCE);
                    break;
                }
                case BUBBLE: {
                    path.addRoundRect(new RectF(-hw, -hh * 0.85f, hw, hh * 0.6f), hh * 0.5f, hh * 0.5f, Path.Direction.CW);
                    Path tail = new Path();
                    tail.moveTo(-hw * 0.35f, hh * 0.5f); tail.lineTo(-hw * 0.55f, hh); tail.lineTo(-hw * 0.05f, hh * 0.5f); tail.close();
                    path.op(tail, Path.Op.UNION);
                    break;
                }
                case SHIELD: {
                    path.moveTo(0, -hh); path.lineTo(hw, -hh * 0.7f); path.lineTo(hw * 0.88f, hh * 0.2f);
                    path.quadTo(hw * 0.6f, hh * 0.75f, 0, hh); path.quadTo(-hw * 0.6f, hh * 0.75f, -hw * 0.88f, hh * 0.2f);
                    path.lineTo(-hw, -hh * 0.7f); path.close();
                    break;
                }
                default: path.addCircle(0, 0, hw, Path.Direction.CW);
            }
            return path;
        }

        private void star(Path path, int points, float outer, float inner) {
            for (int i = 0; i < points * 2; i++) {
                double a = Math.PI * i / points - Math.PI / 2;
                float r = i % 2 == 0 ? outer : inner;
                float x = (float) (Math.cos(a) * r), y = (float) (Math.sin(a) * r);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            path.close();
        }

        private void poly(Path path, int n, float r) {
            for (int i = 0; i < n; i++) {
                double a = 2 * Math.PI * i / n - Math.PI / 2;
                float x = (float) (Math.cos(a) * r), y = (float) (Math.sin(a) * r);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            path.close();
        }
    }
}
