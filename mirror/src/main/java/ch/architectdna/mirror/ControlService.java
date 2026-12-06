package ch.architectdna.mirror;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;

/** On the phone: turns the tablet's touches and typing into real taps, swipes and text. */
public class ControlService extends AccessibilityService {
    static volatile ControlService me;

    private final List<float[]> pts = new ArrayList<>();   // x, y (px), t (ms)
    private long downAt;

    @Override protected void onServiceConnected() { me = this; }
    @Override public void onDestroy() { me = null; super.onDestroy(); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    private float[] size() {
        DisplayMetrics m = new DisplayMetrics();
        getSystemService(WindowManager.class).getDefaultDisplay().getRealMetrics(m);
        return new float[]{m.widthPixels, m.heightPixels};
    }

    /** x, y in 0..1. A whole touch is collected and played back on release (tap, long press or swipe). */
    synchronized void touch(byte action, float x, float y) {
        float[] s = size();
        float px = Math.max(0, Math.min(s[0] - 1, x * s[0])), py = Math.max(0, Math.min(s[1] - 1, y * s[1]));
        long now = SystemClock.uptimeMillis();
        if (action == Proto.DOWN) { pts.clear(); downAt = now; }
        if (pts.isEmpty() && action != Proto.DOWN) downAt = now;
        pts.add(new float[]{px, py, now - downAt});
        if (action != Proto.UP) return;
        long dur = Math.max(40, Math.min(3000, now - downAt));
        float[] a = pts.get(0);
        float dist = 0;
        for (float[] p : pts) dist = Math.max(dist, Math.abs(p[0] - a[0]) + Math.abs(p[1] - a[1]));
        Path path = new Path();
        path.moveTo(a[0], a[1]);
        if (dist < 20) {
            path.lineTo(a[0] + 1, a[1] + 1);                       // tap / long press: stay in place
        } else {
            for (int i = 1; i < pts.size(); i++) path.lineTo(pts.get(i)[0], pts.get(i)[1]);
        }
        GestureDescription g = new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(path, 0, dur)).build();
        dispatchGesture(g, null, null);
        pts.clear();
    }

    void key(byte k) {
        switch (k) {
            case Proto.K_BACK: performGlobalAction(GLOBAL_ACTION_BACK); break;
            case Proto.K_HOME: performGlobalAction(GLOBAL_ACTION_HOME); break;
            case Proto.K_RECENTS: performGlobalAction(GLOBAL_ACTION_RECENTS); break;
            case Proto.K_DEL: edit(null, true); break;
            case Proto.K_ENTER: enter(); break;
            default: break;
        }
    }

    void text(String t) { edit(t, false); }

    private void edit(String add, boolean del) {
        AccessibilityNodeInfo f = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f == null) return;
        CharSequence cur = f.getText();
        if (cur == null || (Build.VERSION.SDK_INT >= 26 && f.isShowingHintText())) cur = "";
        String now = cur.toString();
        if (del) { if (now.isEmpty()) return; now = now.substring(0, now.offsetByCodePoints(now.length(), -1)); }
        else now = now + add;
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, now);
        f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
    }

    private void enter() {
        AccessibilityNodeInfo f = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f == null) return;
        if (Build.VERSION.SDK_INT >= 30) f.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
        else edit("\n", false);
    }
}
