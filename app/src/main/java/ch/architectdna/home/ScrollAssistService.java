package ch.architectdna.home;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.TextView;

/**
 * Head / eye scrolling in other apps (e.g. Chrome), switched on per app in the launcher's
 * Mediathek → "Kopf-Scroll pro App". When such an app comes to the front this service starts
 * the front camera (HeadTracker, on-device), shows an orange ring around the camera with the state,
 * and scrolls the app with gentle swipe gestures. Triple-tap the camera to pause; any tap or typing in the
 * app also pauses eye scrolling for 4 seconds.
 */
public class ScrollAssistService extends AccessibilityService implements HeadTracker.Listener {

    private static final String CHANNEL = "scroll";
    private static final long PAUSE_AFTER_TOUCH_MS = 4000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private WindowManager windows;
    private HeadTracker head;
    private android.view.View pill;
    private EdgeLight edge;
    private WindowManager.LayoutParams edgeParams;
    private String currentPkg = "", mode = "off";
    private boolean scrolling, foreground, gotFrame;
    /** One pause for all head scrolling (in apps and in the launcher's Mediathek), toggled by a tap on the camera ring. */
    static volatile boolean paused;
    private boolean ringHeld;

    /** If the camera never delivers a reading, say so instead of sitting there silently. */
    private final Runnable frameWatchdog = () -> {
        if (!gotFrame && !mode.equals("off")) {
            DiagLog.log("no camera readings 6 s after start");
            showPill(L.t("○ KEINE KAMERA-BILDER · GESICHT IM BILD?"));
        }
    };

    private int framesN, lostN, swipesN, overN;
    private float pitchMin = 999, pitchMax = -999;
    private long lastStat;

    private void frameArrived() {
        framesN++;
        long now = SystemClock.uptimeMillis();
        if (now - lastStat > 10000 && !mode.equals("off")) {
            // Numbers only: readings per 10 s, face lost, swipes, and the head-tilt range seen.
            DiagLog.log(String.format(java.util.Locale.ROOT, "scroll stats: %d readings, %d lost, %d swipes, tilt %.1f..%.1f°",
                framesN, lostN, swipesN, pitchMin == 999 ? 0 : pitchMin, pitchMax == -999 ? 0 : pitchMax));
            framesN = lostN = swipesN = 0;
            pitchMin = 999;
            pitchMax = -999;
            lastStat = now;
        }
        if (gotFrame) return;
        gotFrame = true;
        DiagLog.log("first camera reading");
    }
    private long pauseUntil, ownGestureUntil, ownDispatchedAt;
    private int ownPending;
    private int calibFrames;
    private float calibSum, base, smooth, speed;

    private final Runnable scroller = new Runnable() {
        @Override
        public void run() {
            if (speed == 0 || mode.equals("off") || paused || SystemClock.uptimeMillis() < pauseUntil) {
                scrolling = false;
                return;
            }
            // Faster = bigger swipes, closer together (650 ms apart when creeping, 270 ms flat out).
            // Beyond full speed (the boost after holding the tilt) the swipes also come closer together.
            long every = Math.round((650 - 380 * Math.min(1f, Math.abs(speed))) / Math.sqrt(Math.max(1f, Math.abs(speed))));
            swipe(speed, Math.min(380, every - 40));
            main.postDelayed(this, every);
        }
    };

    /** Same process as the launcher, so it can say "home is in front" without relying on events. */
    static ScrollAssistService instance;

    /* ---------- Easter egg: another assistant pops up over the home or the lock screen ---------- */

    /** Which assistant was last seen ("gemini", "claude", "chatgpt") and when (wall clock). */
    static volatile String assistant = "";
    static volatile long assistantAt;
    /** The home screen listens to react with the buddy. */
    static java.util.function.Consumer<String> onAssistant;

    private static String assistantOf(String pkg) {
        switch (pkg) {
            case "com.google.android.googlequicksearchbox":     // Gemini overlay, Circle to Search
            case "com.google.android.apps.bard":
                return "gemini";
            case "com.anthropic.claude":
                return "claude";
            case "com.openai.chatgpt":
                return "chatgpt";
            default:
                return null;
        }
    }

    private void noteAssistant(String pkg) {
        String who = assistantOf(pkg);
        if (who == null) return;
        long now = System.currentTimeMillis();
        boolean fresh = !who.equals(assistant) || now - assistantAt > 20_000;
        assistant = who;
        assistantAt = now;
        if (!fresh) return;
        DiagLog.log("assistant on top: " + who);
        java.util.function.Consumer<String> l = onAssistant;
        if (l != null) main.post(() -> l.accept(who));
    }

    /** The launcher came to the front: no pill and no camera here (it frees the camera for home). */
    /** Lock the phone now (the accessibility "lock screen" action); false if the service isn't on. */
    static boolean lockScreen() {
        ScrollAssistService s = instance;
        return s != null && Build.VERSION.SDK_INT >= 28 && s.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
    }

    static void homeInFront(String pkg) {
        ScrollAssistService s = instance;
        if (s == null) return;
        s.main.removeCallbacks(s.settle);
        s.pendingPkg = pkg;
        s.currentPkg = pkg;
        s.apply("off");
    }

    @Override
    protected void onServiceConnected() {
        instance = this;
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        paused = prefs.getBoolean("headPaused", false);
        windows = (WindowManager) getSystemService(WINDOW_SERVICE);
        DiagLog.init(this);
        DiagLog.log("scroll service connected");
        android.content.IntentFilter f = new android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF);
        f.addAction(android.content.Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screen, f, RECEIVER_NOT_EXPORTED);
        else registerReceiver(screen, f);
        faceMood = new FaceMood(this, windows, main, new FaceMood.Host() {
            @Override public boolean cameraFree() { return mode.equals("off") && !theftOn; }
            @Override public boolean startForeground() { return foreground || goForeground(); }
            @Override public void endForeground() {
                if (foreground && mode.equals("off") && !theftOn) {
                    stopForeground(STOP_FOREGROUND_REMOVE);
                    foreground = false;
                }
            }
        });
        faceMood.start();
    }

    /** Stimmung by face every 15 min while the screen is in use (see FaceMood). */
    private FaceMood faceMood;

    /**
     * Screen off / locked: the camera stops, no swipes on the lock screen or the shade. After
     * unlocking, the app that was in front decides again.
     */
    private final android.content.BroadcastReceiver screen = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context c, android.content.Intent i) {
            if (android.content.Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                if (!currentPkg.isEmpty()) lockedPkg = currentPkg;
                main.removeCallbacks(settle);
                currentPkg = "";
                if (!mode.equals("off")) DiagLog.log("screen off: head scroll stopped");
                apply("off");
                if (faceMood != null) faceMood.stop();
            } else if (android.content.Intent.ACTION_USER_PRESENT.equals(i.getAction())) {
                rainbowUntil = SystemClock.uptimeMillis() + 2600;    // the ring starts in the lock screen's rainbow
                if (faceMood != null) faceMood.poke();
                if (pill != null) pill.invalidate();
            }
            if (android.content.Intent.ACTION_USER_PRESENT.equals(i.getAction()) && !lockedPkg.isEmpty()) {
                pendingPkg = lockedPkg;
                lockedPkg = "";
                main.removeCallbacks(settle);
                main.postDelayed(settle, 500);
            }
        }
    };
    private String lockedPkg = "";
    /** Until when the shade / a system panel counts as open (it doesn't always say when it closes). */
    private long shadeUntil;

    /** Lock screen showing, or the notification shade / a system panel on top: hands off. */
    private boolean systemOnTop() {
        android.app.KeyguardManager km = getSystemService(android.app.KeyguardManager.class);
        return SystemClock.uptimeMillis() < shadeUntil || (km != null && km.isKeyguardLocked());
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (prefs == null || event.getPackageName() == null) return;
        String pkg = event.getPackageName().toString();
        int type = event.getEventType();
        OpenerOverlay.onEvent(this, event, pkg);   // the WhatsApp message coach (toolbar only there)
        PassKey.onEvent(this, event, pkg);         // ARC Passwords: the 🔑 key above the keyboard on login fields
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            noteAssistant(pkg);
            VpnWarnActivity.check(this, pkg);      // Tor Browser without a VPN → the call-style warning
            // Overlays, dialogs and keyboards report windows too, for a moment; only real apps
            // (with a launcher icon) that stay in front ~0.5 s may switch the mode.
            if (pkg.equals("com.android.systemui")) {
                // Notification shade, quick settings, lock screen: no swiping into those.
                shadeUntil = SystemClock.uptimeMillis() + 6000;
                setSpeed(0);
            }
            // Our own floating pill / overlays are ARC-DNA windows too: they said "the launcher is in
            // front" half a second after head scroll started in an app, which switched it off again.
            // Only a real ARC-DNA screen (an Activity) counts as the launcher.
            if (pkg.equals(getPackageName())) {
                CharSequence cn = event.getClassName();
                if (cn == null || !cn.toString().endsWith("Activity")) return;
            }
            if (ignored(pkg) || !launchable(pkg)) {
                main.removeCallbacks(settle);
                return;
            }
            shadeUntil = 0;
            pendingPkg = pkg;
            LearnGuard.front(this, pkg, event.getClassName() == null ? null : event.getClassName().toString());
            noteRecent(pkg);                       // keep the app-switcher's recent list current
            main.removeCallbacks(settle);
            main.postDelayed(settle, 500);
        } else if (pkg.equals(currentPkg)) {
            // A tap, long-press or typing in the app: rest for a moment (and the shade is gone).
            shadeUntil = 0;
            userTouched();
        }
    }

    /** Any real touch (or typing) pauses head / eye scrolling for 4 s, so your finger wins. */
    private void userTouched() {
        if (mode.equals("off")) return;
        pauseUntil = SystemClock.uptimeMillis() + PAUSE_AFTER_TOUCH_MS;
        speed = 0;
        main.removeCallbacks(scroller);
        scrolling = false;
        showPill(null);
        main.removeCallbacks(refreshPill);
        main.postDelayed(refreshPill, PAUSE_AFTER_TOUCH_MS + 50);
    }

    private final Runnable refreshPill = () -> showPill(null);

    private String pendingPkg = "";
    private final java.util.Map<String, Boolean> launchableCache = new java.util.HashMap<>();

    private final Runnable settle = () -> {
        String pkg = pendingPkg;
        if (pkg.isEmpty() || pkg.equals(currentPkg)) return;
        currentPkg = pkg;
        // Main switch first: unless you allowed it, the camera never starts outside the launcher.
        boolean allowed = prefs.getBoolean("scrollOutside", false);
        String m = !allowed || pkg.equals(getPackageName()) ? "off"
            : prefs.getString("appScroll:" + pkg, prefs.getString("appScrollAll", "off")).replace("gaze", "nod");
        // Package names of other apps are not logged, only whether scrolling is on for them.
        DiagLog.log("front app changed" + (pkg.equals(getPackageName()) ? " (launcher)" : "") + ", scroll mode=" + m);
        apply(m);
    };

    /** Most-recent-first list of real apps, for the ⌥Tab switcher. */
    static final java.util.List<String> recent = new java.util.ArrayList<>();

    private void noteRecent(String pkg) {
        if (pkg.equals(getPackageName())) return;
        synchronized (recent) {
            recent.remove(pkg);
            recent.add(0, pkg);
            while (recent.size() > 12) recent.remove(recent.size() - 1);
        }
    }

    private boolean launchable(String pkg) {
        if (pkg.equals(getPackageName())) return true;
        Boolean known = launchableCache.get(pkg);
        if (known == null) {
            known = getPackageManager().getLaunchIntentForPackage(pkg) != null;
            launchableCache.put(pkg, known);
        }
        return known;
    }

    /** System UI, keyboards and the like pop up over apps; they shouldn't switch the mode. */
    private static boolean ignored(String pkg) {
        return pkg.equals("android") || pkg.equals("com.android.systemui") || pkg.contains("inputmethod")
            || pkg.equals("com.google.android.permissioncontroller");
    }

    private void apply(String m) {
        if (m.equals(mode)) return;
        if (theftOn && !m.equals("off")) return;       // locked: the watch has the camera
        if (!m.equals("off") && LowPower.active(this)) {
            // Under 15 %: no camera. Next app switch checks again (so it's back once charging).
            stopTracking();
            mode = "off";
            showPill(L.t("🔋 UNTER ") + LowPower.LIMIT + L.t(" % · KOPF-SCROLL PAUSIERT"));
            main.postDelayed(() -> {
                if (mode.equals("off") && !theftOn) hidePill();
            }, 3000);
            return;
        }
        stopTracking();
        mode = m;
        if (m.equals("off")) {
            hidePill();
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            showPill(L.t("○ KAMERA FEHLT – IM LAUNCHER ERLAUBEN"));
            return;
        }
        // Show the overlay first: a visible window lets Android grant the camera while another app is in front.
        showPill(L.t("◉ KAMERA STARTET …"));
        if (!goForeground()) {
            showPill(L.t("○ KAMERA IM HINTERGRUND BLOCKIERT"));
            return;
        }
        if (head == null) head = new HeadTracker(this, this);
        calibFrames = 0;
        calibSum = 0;
        smooth = m.equals("gaze") ? prefs.getFloat("gazeMid", 0f) : 0;
        gotFrame = false;
        head.start(m.equals("gaze") ? HeadTracker.Mode.GAZE : HeadTracker.Mode.NOD);
        DiagLog.log("head tracking started, mode=" + m);
        if (m.equals("gaze") && !prefs.contains("gazeMid")) {
            android.widget.Toast.makeText(this, L.t("BLICK ist noch nicht kalibriert: ARC-DNA ⚙ Einstellungen → Kopf-Scroll → Blick kalibrieren"),
                android.widget.Toast.LENGTH_LONG).show();
        }
        showEdge();
        main.removeCallbacks(frameWatchdog);
        main.postDelayed(frameWatchdog, 6000);
    }

    /* ---------------- Anti-theft watch on the lock screen (asked for by the wallpaper) ---------------- */

    private boolean theftOn;

    /** The wallpaper shows the lock screen with "STEAL ME." on: camera, microphone and GPS on / off. */
    static void theft(boolean on) {
        ScrollAssistService s = instance;
        if (s != null) s.main.post(() -> s.setTheft(on));
        else if (on) DiagLog.log("theft watch: ARC-DNA Scroll (Bedienungshilfe) is off – no camera on the lock screen");
    }

    private void setTheft(boolean on) {
        if (on == theftOn) return;
        if (on && LowPower.active(this)) {
            TheftWatch.status = L.t("Akku unter ") + LowPower.LIMIT + L.t(" % – pausiert");
            DiagLog.log("theft watch: paused, battery under " + LowPower.LIMIT + " %");
            return;
        }
        if (on) apply("off");          // the camera is the watch's now (head scroll picks up again after unlocking)
        theftOn = on;
        if (on) {
            if (!theftForeground()) {
                theftOn = false;
                TheftWatch.status = L.t("Hintergrund blockiert");
                return;
            }
            showPill(L.t("◉ WACHE · KAMERA · MIKRO · GPS"));
            TheftWatch.start(this);
        } else {
            TheftWatch.stop();
            if (mode.equals("off")) hidePill();
            if (foreground && mode.equals("off")) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                foreground = false;
            }
        }
    }

    private boolean theftForeground() {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(new NotificationChannel(CHANNEL, L.t("Kopf-Scroll"), NotificationManager.IMPORTANCE_MIN));
            }
            Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_cube)
                .setContentTitle(L.t("ARC-DNA Diebstahl-Wache"))
                .setContentText(L.t("Sperrbildschirm: Selfie-Kamera, Mikrofon, GPS – nur auf dem Handy, nichts gespeichert."))
                .setOngoing(true)
                .build();
            int[] tries = Build.VERSION.SDK_INT >= 30 ? new int[]{
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE | ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA} : new int[]{0};
            RuntimeException last = null;
            for (int type : tries) {
                try {
                    if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, type);
                    else startForeground(1, n);
                    foreground = true;
                    DiagLog.log("theft watch foreground ok, types=" + type);
                    return true;
                } catch (RuntimeException e) {
                    last = e;
                }
            }
            DiagLog.log("theft watch foreground refused: " + (last == null ? "" : last.getMessage()));
        } catch (RuntimeException e) {
            DiagLog.log("theft watch foreground refused: " + e.getMessage());
        }
        return false;
    }

    private void stopTracking() {
        if (head != null) head.stop();
        hideEdge();
        speed = 0;
        main.removeCallbacks(scroller);
        scrolling = false;
        if (foreground && !theftOn) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            foreground = false;
        }
    }

    /** Camera use while another app is in front needs a camera foreground service + notification. */
    private boolean goForeground() {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(new NotificationChannel(CHANNEL, L.t("Kopf-Scroll"), NotificationManager.IMPORTANCE_MIN));
            }
            Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_cube)
                .setContentTitle(L.t("ARC-DNA Kopf-Scroll aktiv"))
                .setContentText(L.t("Kamera liest die Kopfneigung, nur auf dem Handy."))
                .setOngoing(true)
                .build();
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
            else startForeground(1, n);
            foreground = true;
            DiagLog.log("camera foreground service ok");
        } catch (RuntimeException e) {
            foreground = false;
            DiagLog.log("camera foreground service refused: " + e.getClass().getSimpleName() + " " + e.getMessage());
        }
        return foreground;
    }

    /* ---------------- Readings → speed (same feel as in the Mediathek) ---------------- */

    private float lastYaw;

    @Override
    public void onPose(float pitch, float yaw) {
        lastYaw = yaw;
    }

    @Override
    public void onTilt(float pitch) {
        frameArrived();
        if (Math.abs(lastYaw) > 18 && calibFrames >= 6) {     // head turned aside: no nod reading
            overN = 0;
            setSpeed(0);
            return;
        }
        if (calibFrames < 6) {
            calibSum += pitch;
            if (++calibFrames == 6) base = calibSum / 6f;
            return;
        }
        if (edge != null) edge.face(true);
        smooth = smooth * 0.8f + (pitch - base) * 0.2f;      // calmer: the log showed up/down flip-flopping
        float d = smooth;
        pitchMin = Math.min(pitchMin, d);
        pitchMax = Math.max(pitchMax, d);
        // Your own nod (calibrated in the launcher): start at half of it, keep going until back
        // within 30 %; two readings in a row to start. Neutral follows posture only slowly.
        float frac = MainActivity.nodFraction(prefs, d);
        boolean sameWay = speed != 0 && Math.signum(speed) == (d > 0 ? -1 : 1);
        if (frac < (sameWay ? 0.4f : 0.6f)) {
            overN = 0;
            if (frac < 0.4f) base = base * 0.997f + pitch * 0.003f;
            setSpeed(0);
            return;
        }
        if (speed == 0 && ++overN < 3) return;
        float s = MainActivity.nodSpeed(frac);
        // Held at full tilt for 5 s: it speeds up, +10 % at once, then +10 % a second, up to double.
        long now = SystemClock.uptimeMillis();
        if (s >= 0.9f) {
            if (fullSince == 0) fullSince = now;
            long held = now - fullSince;
            if (held > 5000) s *= 1 + Math.min(1f, 0.1f + 0.1f * (held - 5000) / 1000f);
        } else {
            fullSince = 0;
        }
        setSpeed(d > 0 ? -s : s);   // looking up scrolls up
    }

    @Override
    public void onGaze(float vertical) {
        frameArrived();
        if (edge != null) edge.face(true);
        float mid = prefs.getFloat("gazeMid", 0f);
        float down = Math.max(0.03f, prefs.getFloat("gazeBottom", mid + 0.08f) - mid);
        float up = Math.max(0.03f, mid - prefs.getFloat("gazeTop", mid - 0.08f));
        smooth = smooth * 0.6f + vertical * 0.4f;
        float pos = smooth - mid;
        float frac = pos > 0 ? pos / down : -pos / up;
        int dir = pos > 0 ? 1 : -1;
        boolean sameWay = speed != 0 && Math.signum(speed) == dir;
        // Wide calm middle: start only at 70 % of the way to your calibrated top / bottom,
        // stop again under 45 %.
        if (frac < (sameWay ? 0.45f : 0.7f)) {
            setSpeed(0);
            return;
        }
        setSpeed(dir * (0.4f + 0.6f * Math.min(1f, (frac - 0.45f) / 0.55f)));
    }

    @Override
    public void onLost() {
        frameArrived();
        lostN++;
        overN = 0;
        if (edge != null) edge.face(false);
        setSpeed(0);
    }

    @Override
    public void onError(String message) {
        DiagLog.log("head tracker error: " + message);
        stopTracking();
        showPill("○ " + message.toUpperCase());
    }

    private long fullSince;

    private void setSpeed(float s) {
        if (s == 0) fullSince = 0;
        boolean resting = paused || SystemClock.uptimeMillis() < pauseUntil;
        if (resting) s = 0;
        if (s != 0 && speed == 0) DiagLog.log("scrolling " + (s > 0 ? "down" : "up"));
        speed = s;
        showPill(null);
        if (s != 0 && !scrolling) {
            scrolling = true;
            main.post(scroller);
        }
    }

    /** One gentle swipe in the middle of the screen; slow enough not to fling. */
    private void swipe(float s, long ms) {
        if (paused) return;            // paused means no swipe at all, whatever asked for it
        if (systemOnTop()) {
            setSpeed(0);
            return;
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float h = dm.heightPixels, x = dm.widthPixels * 0.5f, y = h * 0.55f;
        float dist = Math.min(h * 0.48f, h * (0.04f + 0.26f * Math.min(1f, Math.abs(s))) * (float) Math.sqrt(Math.max(1f, Math.abs(s))));
        Path path = new Path();
        path.moveTo(x, y);
        path.lineTo(x, s > 0 ? y - dist : y + dist);   // finger up = content scrolls down
        // Our own swipe also shows up as a touch outside the pill; don't let it pause us.
        ownGestureUntil = SystemClock.uptimeMillis() + ms + 120;
        ownPending++;
        ownDispatchedAt = SystemClock.uptimeMillis();
        swipesN++;
        try {
            boolean ok = dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, ms)).build(), new GestureResultCallback() {
                    @Override
                    public void onCancelled(GestureDescription g) {
                        // Your finger landed while our swipe ran (the system cancels ours then):
                        // that's you scrolling yourself, so rest like after any touch.
                        DiagLog.log("swipe cancelled by a touch: pause");
                        main.post(() -> userTouched());
                    }
                }, null);
            if (!ok) DiagLog.log("swipe rejected (gestures not allowed?)");
        } catch (RuntimeException e) {
            DiagLog.log("swipe failed: " + e);
        }
    }

    /* ---------------- Status ring around the front camera ---------------- */

    /**
     * Instead of a pill (which ended up in the navigation bar), the state is an orange ring around
     * the front camera: solid = ready, a running arc = scrolling (up / down), dim = paused or your
     * finger is in charge, two rings = BLICK. Triple-tap the camera to pause / resume, long-press
     * to switch NICKEN ↔ BLICK. Errors come as a short message.
     */
    private final class CameraRing extends android.view.View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF arc = new android.graphics.RectF();
        float holeR;

        CameraRing() {
            super(ScrollAssistService.this);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = holeR + dp(5);
            long now = SystemClock.uptimeMillis();
            boolean resting = now < pauseUntil;
            int rust = 0xFFE0552F;
            if (error) {
                p.setColor(0x99A0A0A0);
                p.setStrokeWidth(dp(2));
                p.setPathEffect(new android.graphics.DashPathEffect(new float[]{dp(3), dp(3)}, 0));
                c.drawCircle(cx, cy, r, p);
                p.setPathEffect(null);
                return;
            }
            float breathe = 0.75f + 0.25f * (float) Math.sin(now / 420.0);
            int alpha = paused ? 255 : resting ? 140 : (int) (255 * breathe);
            // Green = ready but paused (tap to go on); orange = watching.
            p.setColor((alpha << 24) | ((paused ? 0xFF2BBF6A : rust) & 0xFFFFFF));
            p.setStrokeWidth(dp(2.5f));
            c.drawCircle(cx, cy, r, p);
            // Just unlocked: the lock screen's rainbow ring first, melting into the orange.
            if (now < rainbowUntil) {
                float k = Math.min(1f, (rainbowUntil - now) / 800f);
                android.graphics.SweepGradient sw = new android.graphics.SweepGradient(cx, cy,
                    new int[]{0xFFFF3B3B, 0xFFFF9A1F, 0xFFFFE31F, 0xFF2BD96B, 0xFF1FA8FF, 0xFF8A4BFF, 0xFFFF3BB0, 0xFFFF3B3B}, null);
                android.graphics.Matrix m = new android.graphics.Matrix();
                m.setRotate(-(now % 2000) * 0.18f * 2, cx, cy);
                sw.setLocalMatrix(m);
                p.setShader(sw);
                p.setAlpha((int) (255 * k));
                p.setStrokeWidth(dp(3));
                c.drawCircle(cx, cy, r, p);
                p.setShader(null);
            }
            if (mode.equals("gaze")) c.drawCircle(cx, cy, r + dp(4), p);
            if (!paused && !resting && speed != 0) {
                // A bright arc running round: clockwise = down, anticlockwise = up.
                p.setColor(0xFFFFB27A);
                p.setStrokeWidth(dp(4));
                float a = (now / 3f * Math.signum(speed)) % 360;
                arc.set(cx - r, cy - r, cx + r, cy + r);
                c.drawArc(arc, a, 70, false, p);
            }
            postInvalidateOnAnimation();
        }
    }

    private boolean error;
    private long rainbowUntil;
    private float downX, downY;

    /** Long hold on the ring: the launcher's nod calibration (live camera, dots, confirm / redo). */
    private final Runnable ringHold = () -> {
        ringHeld = true;
        if (pill != null) pill.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        android.content.Intent cal = new android.content.Intent(MainActivity.CALIBRATE_NOD)
            .setClass(this, MainActivity.class)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            startActivity(cal);
        } catch (RuntimeException e) {
            DiagLog.log("ring calibrate failed: " + e);
        }
    };

    private void showPill(String message) {
        if (windows == null) return;
        if (pill == null) {
            CameraRing ring = new CameraRing();
            ring.setClickable(true);
            ring.setContentDescription(L.t("Kopf-Scroll: tippen = Pause, halten = kalibrieren"));
            ring.setOnTouchListener((v, e) -> {
                // Every touch elsewhere on the screen: your finger is in charge for a moment.
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_OUTSIDE) {
                    // Our own swipe touches down right when it's dispatched; anything else – even while
                    // swipes keep coming – is your finger. (The old time window covered almost all the
                    // time while scrolling, so real touches were missed.)
                    long t = SystemClock.uptimeMillis();
                    if (ownPending > 0 && t - ownDispatchedAt < 250) ownPending--;
                    else {
                        ownPending = 0;
                        userTouched();
                    }
                    return true;
                }
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP || e.getActionMasked() == android.view.MotionEvent.ACTION_CANCEL) {
                    main.removeCallbacks(ringHold);
                    // A tap (not a hold, not a drag) pauses / resumes.
                    if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP && !ringHeld
                        && Math.hypot(e.getRawX() - downX, e.getRawY() - downY) < dp(16)) {
                        paused = !paused;
                        prefs.edit().putBoolean("headPaused", paused).apply();
                        setSpeed(0);
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);
                        DiagLog.log("head scroll " + (paused ? "paused" : "resumed") + " by tap");
                        bigNote(paused ? L.t("⏸  KOPF-SCROLL PAUSIERT · TIPPEN = WEITER") : L.t("▶  KOPF-SCROLL LÄUFT"), paused ? 0xFF2BBF6A : 0xFFE0552F);
                        v.invalidate();
                    }
                }
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_MOVE && Math.hypot(e.getRawX() - downX, e.getRawY() - downY) > dp(16)) {
                    main.removeCallbacks(ringHold);
                }
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                    downX = e.getRawX();
                    downY = e.getRawY();
                    ringHeld = false;
                    main.removeCallbacks(ringHold);
                    main.postDelayed(ringHold, 650);
                }
                return false;
            });
            pill = ring;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            if (Build.VERSION.SDK_INT >= 30) {
                lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
                lp.setFitInsetsTypes(0);
            }
            placeRing(lp);
            try {
                windows.addView(pill, lp);
            } catch (RuntimeException e) {
                pill = null;
                return;
            }
        }
        error = message != null && message.startsWith("○");
        if (error) android.widget.Toast.makeText(this, message.substring(1).trim(), android.widget.Toast.LENGTH_LONG).show();
        pill.invalidate();
    }

    /** A big notice just under the camera for 2 s (toasts are small and can't be styled from here). */
    private android.widget.TextView note;

    private void bigNote(String text, int colour) {
        if (windows == null) return;
        if (note != null) {
            try {
                windows.removeView(note);
            } catch (RuntimeException ignored) {
            }
        }
        android.widget.TextView t = new android.widget.TextView(this);
        t.setText(text);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(16);
        t.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD));
        t.setLetterSpacing(0.06f);
        t.setPadding(dp(20), dp(14), dp(20), dp(14));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0x99121211);      // see-through: what's underneath stays readable
        bg.setStroke(dp(2), colour);
        bg.setCornerRadius(dp(28));
        t.setBackground(bg);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = dp(64);
        lp.alpha = 0.8f;            // ≤ 0.8: touches always go through to the app underneath
        try {
            windows.addView(t, lp);
        } catch (RuntimeException e) {
            return;
        }
        note = t;
        t.setAlpha(0f);
        t.setScaleX(0.85f);
        t.setScaleY(0.85f);
        t.animate().alpha(0.9f).scaleX(1f).scaleY(1f).setDuration(180).start();
        main.postDelayed(() -> {
            if (note != t) return;
            t.animate().alpha(0f).setDuration(250).withEndAction(() -> {
                try {
                    windows.removeView(t);
                } catch (RuntimeException ignored) {
                }
                if (note == t) note = null;
            }).start();
        }, 1500);
    }

    /** Centre the ring window on the camera hole (from the display cutout; top centre as a fallback). */
    private void placeRing(WindowManager.LayoutParams lp) {
        android.graphics.Rect hole = null;
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.DisplayCutout cut = windows.getCurrentWindowMetrics().getWindowInsets().getDisplayCutout();
            // The bounding rect runs up to the screen edge; the cutout path is the hole itself.
            if (cut != null && Build.VERSION.SDK_INT >= 31 && cut.getCutoutPath() != null) {
                android.graphics.RectF b = new android.graphics.RectF();
                cut.getCutoutPath().computeBounds(b, true);
                if (!b.isEmpty()) hole = new android.graphics.Rect(Math.round(b.left), Math.round(b.top), Math.round(b.right), Math.round(b.bottom));
            }
            if (hole == null && cut != null && !cut.getBoundingRects().isEmpty()) hole = cut.getBoundingRects().get(0);
        }
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        float cx = hole != null ? hole.exactCenterX() : dm.widthPixels / 2f;
        float cy = hole != null ? hole.exactCenterY() : dp(20);
        float holeR = hole != null ? Math.max(hole.width(), hole.height()) / 2f : dp(8);
        int size = Math.round(holeR * 2 + dp(36));
        lp.width = size;
        lp.height = size;
        lp.x = Math.round(cx - size / 2f);
        lp.y = Math.round(cy - size / 2f);
        if (pill instanceof CameraRing) ((CameraRing) pill).holeR = holeR;
        DiagLog.log("camera ring at " + Math.round(cx) + "," + Math.round(cy) + " hole r=" + Math.round(holeR));
    }

    /** Full-screen, untouchable overlay for the corner LEDs; they light up only in the dark. */
    private void showEdge() {
        if (windows == null || edge != null) return;
        // Corner LEDs only; the screen brightness is left alone.
        edge = new EdgeLight(this, null);
        edgeParams = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= 30) {
            edgeParams.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        try {
            windows.addView(edge, edgeParams);
            edge.watch(true);
        } catch (RuntimeException e) {
            edge = null;
        }
    }

    private void hideEdge() {
        if (edge == null) return;
        edge.watch(false);
        try {
            windows.removeView(edge);
        } catch (RuntimeException ignored) {
        }
        edge = null;
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        // Rotation moves the camera hole: follow it.
        if (pill != null && windows != null) {
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) pill.getLayoutParams();
            placeRing(lp);
            try {
                windows.updateViewLayout(pill, lp);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private void hidePill() {
        if (pill != null && windows != null) {
            try {
                windows.removeView(pill);
            } catch (RuntimeException ignored) {
            }
        }
        pill = null;
    }

    @Override
    public void onInterrupt() {
        stopTracking();
    }

    @Override
    public void onDestroy() {
        if (faceMood != null) faceMood.stop();
        if (instance == this) instance = null;
        TheftWatch.stop();
        try {
            unregisterReceiver(screen);
        } catch (RuntimeException ignored) {
        }
        stopTracking();
        hidePill();
        if (head != null) head.close();
        super.onDestroy();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
