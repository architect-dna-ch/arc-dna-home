package ch.architectdna.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Prof. Plan B, the whiteboard's correcting buddy. A small drawn teacher that walks over the board:
 * thinking while the AI reads (eyes wander, "…"), bouncing and beaming with confetti when you got it,
 * and – strict mode – glasses down, brows in, tapping your mistake with a pointer stick while the
 * bubble says what's right and why. Tap the buddy for the next mistake. Draws only while it's out.
 */
final class CoachView extends View {

    enum Mood { THINK, HAPPY, STRICT, CALM }

    interface Board {
        /** Board coordinates → screen x/y of this view. */
        float sx(float bx);

        float sy(float by);
    }

    interface OnTap { void tap(); }

    private final Board board;
    private final float d;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random();
    private final List<float[]> confetti = new ArrayList<>();      // x, y, vx, vy, colour, life
    private Mood mood = Mood.CALM;
    private String say = "";
    private StaticLayout bubble;
    private boolean out;
    private float x = -1, y = -1, tx, ty;                           // where it stands / walks to (screen)
    private float targetBx = Float.NaN, targetBy;                    // the mistake it points at (board)
    private long started, moodAt;
    private OnTap onTap;
    private final RectF body = new RectF(), bub = new RectF();

    CoachView(Context c, Board b) {
        super(c);
        board = b;
        d = c.getResources().getDisplayMetrics().density;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        text.setTextSize(16 * d);
        text.setColor(0xFF1A1A1A);
        setVisibility(GONE);
    }

    void setOnTap(OnTap t) { onTap = t; }

    boolean isOut() { return out; }

    /** Thinking pose in the lower right while the AI reads the sheet. */
    void think(String line) {
        appear();
        mood = Mood.THINK;
        moodAt = now();
        targetBx = Float.NaN;
        walkTo(getWidth() - 110 * d, getHeight() - 230 * d);
        setSay(line);
    }

    void happy(String line) {
        appear();
        mood = Mood.HAPPY;
        moodAt = now();
        targetBx = Float.NaN;
        walkTo(getWidth() * 0.5f, getHeight() - 230 * d);
        setSay(line);
        for (int i = 0; i < 70; i++) {
            int[] cs = {0xFFFF5A5F, 0xFFFFC400, 0xFF2BBF6A, 0xFF3C8DFF, 0xFFA77BFF, 0xFFF29A1F};
            confetti.add(new float[]{getWidth() * 0.5f, getHeight() * 0.35f, (rnd.nextFloat() - 0.5f) * 26 * d,
                -(4 + rnd.nextFloat() * 14) * d, cs[rnd.nextInt(cs.length)], 1f});
        }
    }

    /** Strict: walk next to the mistake at board (bx, by) and tap it with the stick. */
    void strict(float bx, float by, String line) {
        appear();
        mood = Mood.STRICT;
        moodAt = now();
        targetBx = bx;
        targetBy = by;
        if (Float.isNaN(bx)) { walkTo(getWidth() * 0.5f, getHeight() - 230 * d); setSay(line); return; }
        float px = board.sx(bx), py = board.sy(by);
        float side = px > getWidth() * 0.6f ? -1 : 1;
        walkTo(clamp(px + side * 95 * d, 60 * d, getWidth() - 60 * d), clamp(py + 40 * d, 200 * d, getHeight() - 120 * d));
        setSay(line);
    }

    /** Friendly note on a mistake: no stick, soft face. */
    void calm(float bx, float by, String line) {
        strict(bx, by, line);
        mood = Mood.CALM;
    }

    void hide() {
        out = false;
        confetti.clear();
        setVisibility(GONE);
    }

    private void appear() {
        if (!out) {
            out = true;
            started = now();
            setVisibility(VISIBLE);
            if (x < 0) { x = getWidth() + 80 * d; y = getHeight() - 230 * d; }
        }
        postInvalidateOnAnimation();
    }

    private void walkTo(float nx, float ny) {
        if (getWidth() == 0) { post(() -> walkTo(nx, ny)); return; }
        tx = nx;
        ty = ny;
        if (x < 0) { x = getWidth() + 80 * d; y = ny; }
    }

    private void setSay(String s) {
        say = s == null ? "" : s;
        int w = (int) Math.min(getWidth() > 0 ? getWidth() * 0.7f : 600 * d, 380 * d);
        bubble = say.isEmpty() ? null : StaticLayout.Builder.obtain(say, 0, say.length(), text, Math.max(120, w))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0, 1.1f).build();
        invalidate();
    }

    private static long now() { return android.os.SystemClock.uptimeMillis(); }

    private static float clamp(float v, float a, float b) { return Math.max(a, Math.min(b, v)); }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!out) return false;
        boolean hit = body.contains(e.getX(), e.getY()) || bub.contains(e.getX(), e.getY());
        if (!hit) return false;                                         // the board underneath stays usable
        if (e.getActionMasked() == MotionEvent.ACTION_UP && onTap != null) onTap.tap();
        return true;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (!out) return;
        float t = (now() - started) / 1000f, since = (now() - moodAt) / 1000f;
        // walk
        x += (tx - x) * 0.12f;
        y += (ty - y) * 0.12f;
        boolean walking = Math.abs(tx - x) + Math.abs(ty - y) > 3 * d;
        float bob = walking ? (float) Math.abs(Math.sin(t * 12)) * -8 * d
            : mood == Mood.HAPPY ? (float) Math.abs(Math.sin(t * 7)) * -22 * d * Math.max(0.2f, 1 - since / 4f)
            : (float) Math.sin(t * 2.2f) * 3 * d;
        float r = 42 * d, cx = x, cy = y + bob;
        body.set(cx - r, cy - r, cx + r, cy + r * 1.2f);

        // shadow
        fill.setColor(0x22000000);
        c.drawOval(cx - r * 0.8f, y + r * 1.15f, cx + r * 0.8f, y + r * 1.35f, fill);

        // pointer stick (strict): from the hand to the mistake, tapping
        float hx = cx + (Float.isNaN(targetBx) ? r : (board.sx(targetBx) < cx ? -r : r)) * 0.95f, hy = cy + r * 0.35f;
        if (mood == Mood.STRICT && !Float.isNaN(targetBx) && !walking) {
            float px = board.sx(targetBx), py = board.sy(targetBy);
            float tap = (float) Math.max(0, Math.sin(since * 9)) * 10 * d * (since < 2.5f ? 1 : 0.15f);
            float dx = px - hx, dy = py - hy, len = (float) Math.hypot(dx, dy);
            float k = Math.max(0f, (len - 14 * d - tap) / Math.max(1f, len));
            stroke.setColor(0xFF7A4A21);
            stroke.setStrokeWidth(5 * d);
            c.drawLine(hx, hy, hx + dx * k, hy + dy * k, stroke);
            fill.setColor(0xFFD32F2F);
            c.drawCircle(hx + dx * k, hy + dy * k, 5 * d, fill);
            // ring around the mistake
            stroke.setColor(0xAAD32F2F);
            stroke.setStrokeWidth(3 * d);
            c.drawCircle(px, py, 26 * d + (float) Math.sin(since * 6) * 3 * d, stroke);
        }

        // body
        int skin = mood == Mood.STRICT ? 0xFFF3D9B1 : 0xFFFFE0A3;
        fill.setColor(0xFF2F3A56);                                       // jacket
        c.drawRoundRect(cx - r * 0.85f, cy + r * 0.35f, cx + r * 0.85f, cy + r * 1.2f, r * 0.4f, r * 0.4f, fill);
        fill.setColor(skin);
        c.drawCircle(cx, cy, r * 0.82f, fill);
        stroke.setColor(0xFF1A1A1A);
        stroke.setStrokeWidth(2.2f * d);
        c.drawCircle(cx, cy, r * 0.82f, stroke);
        // hair tuft
        fill.setColor(0xFF5B3A1E);
        Path hair = new Path();
        hair.moveTo(cx - r * 0.6f, cy - r * 0.55f);
        hair.quadTo(cx - r * 0.2f, cy - r * 1.15f, cx + r * 0.1f, cy - r * 0.8f);
        hair.quadTo(cx + r * 0.4f, cy - r * 1.1f, cx + r * 0.62f, cy - r * 0.5f);
        hair.quadTo(cx, cy - r * 0.7f, cx - r * 0.6f, cy - r * 0.55f);
        c.drawPath(hair, fill);

        // eyes
        float look = mood == Mood.THINK ? (float) Math.sin(t * 2.5f) * r * 0.12f
            : !Float.isNaN(targetBx) ? Math.signum(board.sx(targetBx) - cx) * r * 0.1f : 0;
        float ey = cy - r * 0.12f, ex = r * 0.3f;
        boolean blink = (t % 3.7f) < 0.12f;
        fill.setColor(0xFF1A1A1A);
        if (mood == Mood.HAPPY) {                                       // ^ ^ eyes
            stroke.setStrokeWidth(3 * d);
            for (int s = -1; s <= 1; s += 2) {
                Path p = new Path();
                p.moveTo(cx + s * ex - r * 0.12f, ey + r * 0.04f);
                p.lineTo(cx + s * ex, ey - r * 0.1f);
                p.lineTo(cx + s * ex + r * 0.12f, ey + r * 0.04f);
                c.drawPath(p, stroke);
            }
        } else if (blink) {
            stroke.setStrokeWidth(3 * d);
            c.drawLine(cx - ex - r * 0.1f, ey, cx - ex + r * 0.1f, ey, stroke);
            c.drawLine(cx + ex - r * 0.1f, ey, cx + ex + r * 0.1f, ey, stroke);
        } else {
            c.drawCircle(cx - ex + look, ey, r * 0.08f, fill);
            c.drawCircle(cx + ex + look, ey, r * 0.08f, fill);
        }
        // strict: glasses + brows
        if (mood == Mood.STRICT) {
            stroke.setStrokeWidth(2.4f * d);
            c.drawRoundRect(cx - ex - r * 0.2f, ey - r * 0.15f, cx - ex + r * 0.2f, ey + r * 0.15f, r * 0.06f, r * 0.06f, stroke);
            c.drawRoundRect(cx + ex - r * 0.2f, ey - r * 0.15f, cx + ex + r * 0.2f, ey + r * 0.15f, r * 0.06f, r * 0.06f, stroke);
            c.drawLine(cx - ex + r * 0.2f, ey, cx + ex - r * 0.2f, ey, stroke);
            stroke.setStrokeWidth(3.4f * d);
            c.drawLine(cx - ex - r * 0.2f, ey - r * 0.32f, cx - ex + r * 0.18f, ey - r * 0.22f, stroke);
            c.drawLine(cx + ex + r * 0.2f, ey - r * 0.32f, cx + ex - r * 0.18f, ey - r * 0.22f, stroke);
        }
        // mouth
        stroke.setStrokeWidth(3 * d);
        float my = cy + r * 0.3f;
        if (mood == Mood.HAPPY) {
            fill.setColor(0xFF8B1E1E);
            c.drawArc(cx - r * 0.32f, my - r * 0.22f, cx + r * 0.32f, my + r * 0.28f, 0, 180, true, fill);
            c.drawArc(cx - r * 0.32f, my - r * 0.22f, cx + r * 0.32f, my + r * 0.28f, 0, 180, true, stroke);
        } else if (mood == Mood.STRICT) {
            c.drawLine(cx - r * 0.22f, my + r * 0.04f, cx + r * 0.22f, my - r * 0.02f, stroke);
        } else if (mood == Mood.THINK) {
            c.drawCircle(cx + r * 0.08f, my, r * 0.07f, stroke);
        } else {
            c.drawArc(cx - r * 0.25f, my - r * 0.15f, cx + r * 0.25f, my + r * 0.12f, 20, 140, false, stroke);
        }
        // cheeks
        if (mood == Mood.HAPPY || mood == Mood.CALM) {
            fill.setColor(0x55FF7A7A);
            c.drawCircle(cx - r * 0.5f, cy + r * 0.12f, r * 0.12f, fill);
            c.drawCircle(cx + r * 0.5f, cy + r * 0.12f, r * 0.12f, fill);
        }
        // arms: happy waves both up
        stroke.setStrokeWidth(5 * d);
        stroke.setColor(0xFF2F3A56);
        if (mood == Mood.HAPPY) {
            float wave = (float) Math.sin(t * 10) * r * 0.2f;
            c.drawLine(cx - r * 0.8f, cy + r * 0.5f, cx - r * 1.25f, cy - r * 0.3f + wave, stroke);
            c.drawLine(cx + r * 0.8f, cy + r * 0.5f, cx + r * 1.25f, cy - r * 0.3f - wave, stroke);
        } else if (mood == Mood.THINK) {
            c.drawLine(cx + r * 0.7f, cy + r * 0.6f, cx + r * 0.25f, cy + r * 0.5f, stroke);   // hand to chin
        }

        // thinking dots
        if (mood == Mood.THINK) {
            fill.setColor(0xFF9A9A98);
            for (int i = 0; i < 3; i++) {
                float a = (float) Math.max(0, Math.sin(t * 4 - i * 0.7f));
                c.drawCircle(cx + r * (0.7f + i * 0.35f), cy - r * (1.1f + i * 0.25f), (3 + i * 1.5f) * d * (0.6f + a * 0.4f), fill);
            }
        }

        // confetti
        for (int i = confetti.size() - 1; i >= 0; i--) {
            float[] p = confetti.get(i);
            p[0] += p[2] * 0.5f;
            p[1] += p[3] * 0.5f;
            p[3] += 0.45f * d;
            p[2] *= 0.985f;
            p[5] -= 0.006f;
            if (p[5] <= 0 || p[1] > getHeight()) { confetti.remove(i); continue; }
            fill.setColor(((int) p[4] & 0xFFFFFF) | ((int) (255 * Math.min(1, p[5] * 2)) << 24));
            c.save();
            c.rotate(p[0] + p[1], p[0], p[1]);
            c.drawRect(p[0] - 4 * d, p[1] - 2 * d, p[0] + 4 * d, p[1] + 2 * d, fill);
            c.restore();
        }

        // speech bubble above (or below when near the top)
        if (bubble != null) {
            float bw = 0;
            for (int i = 0; i < bubble.getLineCount(); i++) bw = Math.max(bw, bubble.getLineWidth(i));
            float pad = 12 * d, w = bw + pad * 2, h = bubble.getHeight() + pad * 2;
            float bx = clamp(cx - w / 2, 10 * d, getWidth() - w - 10 * d);
            boolean above = cy - r * 1.4f - h > 90 * d;
            float by = above ? cy - r * 1.35f - h : cy + r * 1.5f;
            bub.set(bx, by, bx + w, by + h);
            fill.setColor(0xFFFFFFFF);
            stroke.setColor(mood == Mood.STRICT ? 0xFFD32F2F : mood == Mood.HAPPY ? 0xFF1E9E57 : 0xFF1A1A1A);
            stroke.setStrokeWidth(2.4f * d);
            Path tail = new Path();
            float tx0 = clamp(cx, bx + 20 * d, bx + w - 20 * d);
            if (above) { tail.moveTo(tx0 - 9 * d, by + h - 1); tail.lineTo(cx, cy - r * 0.95f); tail.lineTo(tx0 + 9 * d, by + h - 1); }
            else { tail.moveTo(tx0 - 9 * d, by + 1); tail.lineTo(cx, cy + r * 1.25f); tail.lineTo(tx0 + 9 * d, by + 1); }
            c.drawPath(tail, fill);
            c.drawPath(tail, stroke);
            c.drawRoundRect(bub, 14 * d, 14 * d, fill);
            c.drawRoundRect(bub, 14 * d, 14 * d, stroke);
            fill.setColor(0xFFFFFFFF);
            if (above) c.drawRect(tx0 - 8 * d, by + h - 3 * d, tx0 + 8 * d, by + h + 1, fill);
            else c.drawRect(tx0 - 8 * d, by - 1, tx0 + 8 * d, by + 3 * d, fill);
            c.save();
            c.translate(bx + pad, by + pad);
            bubble.draw(c);
            c.restore();
        } else {
            bub.setEmpty();
        }
        postInvalidateOnAnimation();
    }
}
