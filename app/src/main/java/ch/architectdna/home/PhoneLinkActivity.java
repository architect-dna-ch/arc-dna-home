package ch.architectdna.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.InputType;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAKeyGenParameterSpec;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Handy-Spiegel: plug the phone into this tablet and it unlocks the phone, shows its screen here
 * and lets you use it by touch – the phone's own screen stays black. Works like scrcpy on a Mac:
 * over the cable with USB debugging, nothing to install on the phone, no Wi-Fi needed.
 * Uses scrcpy's server (Apache 2.0, Genymobile) from assets/.
 */
public class PhoneLinkActivity extends Activity implements SurfaceHolder.Callback {

    private static final String SCRCPY_VERSION = "5.0.1";
    private static final String REMOTE_JAR = "/data/local/tmp/arc-scrcpy-server.jar";
    private static final String ACTION_PERM = "ch.architectdna.home.PHONE_LINK_PERMISSION";
    private static final int PICK_KEY = 61;

    private SharedPreferences prefs;
    private FrameLayout root;
    private SurfaceView surface;
    private TextView status;
    private LinearLayout bar;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CountDownLatch surfaceReady = new CountDownLatch(1);
    private final ExecutorService ctl = Executors.newSingleThreadExecutor();

    private volatile AdbUsb adb;
    private volatile AdbUsb.Stream video, control, server;
    private volatile int videoW, videoH;
    private volatile boolean running;
    private Thread worker;

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        prefs = getSharedPreferences("phonelink", MODE_PRIVATE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        surface = new SurfaceView(this);
        surface.getHolder().addCallback(this);
        surface.setOnTouchListener((v, e) -> { touch(e); return true; });
        root.addView(surface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        status = new TextView(this);
        status.setTextColor(0xFFE8E4DA);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(32), 0, dp(32), 0);
        root.addView(status, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        bar = new LinearLayout(this);
        bar.setPadding(dp(10), dp(10), dp(10), dp(10));
        bar.addView(chip("⚙", v -> settings()));
        bar.addView(chip("◀", v -> backKey()));
        bar.addView(chip(prefs.getBoolean("black", true) ? "◐" : "◑", v -> toggleBlack((TextView) v)));
        TextView cover = chip(prefs.getBoolean("cover", false) ? "▀ AN" : "▀", null);
        cover.setOnClickListener(v -> coverToggle(cover));
        cover.setOnLongClickListener(v -> {
            String[] opts = {"½", "⅔", "¾"};
            float[] fr = {0.5f, 0.67f, 0.75f};
            new android.app.AlertDialog.Builder(this).setTitle(L.t("Wie viel oben schwarz?"))
                .setItems(opts, (dl, w) -> { prefs.edit().putFloat("coverFrac", fr[w]).putBoolean("cover", false).apply(); coverToggle(cover); })
                .show();
            return true;
        });
        bar.addView(cover);
        bar.addView(chip("✕", v -> finish()));
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        root.addView(bar, bl);
        setContentView(root);
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fitSurface());

        IntentFilter f = new IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED);
        f.addAction(ACTION_PERM);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usb, f, RECEIVER_NOT_EXPORTED);
        else registerReceiver(usb, f);

        say(L.t("Handy per Kabel anschliessen…"));
        start(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (!running) start(i);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(usb); } catch (RuntimeException ignored) { }
        stop();
        ctl.shutdownNow();
    }

    private final BroadcastReceiver usb = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(i.getAction())) {
                UsbDevice d = i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if (d != null && AdbUsb.adbInterface(d) != null && running) finish();
            } else if (ACTION_PERM.equals(i.getAction())) {
                if (i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) start(null);
                else say(L.t("Ohne USB-Erlaubnis geht's nicht. Kabel neu einstecken."));
            }
        }
    };

    /* ---------------- ▀ the phone's broken upper part: black, and touches there are swallowed ---------------- */

    private void coverToggle(TextView chipV) {
        AdbUsb a = adb;
        if (a == null) { android.widget.Toast.makeText(this, L.t("Erst das Handy per Kabel verbinden"), android.widget.Toast.LENGTH_LONG).show(); return; }
        boolean on = !prefs.getBoolean("cover", false);
        float frac = prefs.getFloat("coverFrac", 0.67f);
        chipV.setText("▀ …");
        new Thread(() -> {
            String msg;
            try {
                String pkg = getPackageName();
                if (on) {
                    android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(pkg, 0);
                    @SuppressWarnings("deprecation") long mine = android.os.Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                    String v = a.shell("dumpsys package " + pkg + " | grep -m1 versionCode");
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("versionCode=(\\d+)").matcher(v);
                    long theirs = m.find() ? Long.parseLong(m.group(1)) : -1;
                    if (theirs < mine) {                                     // ARC onto the phone first (it brings the cover)
                        main.post(() -> say(L.t("Bringe ARC aufs Handy … (einmalig, ~1 Min)")));
                        a.push(new java.io.File(getApplicationInfo().sourceDir), "/data/local/tmp/arc.apk", 0100644);
                        String r = a.shell("pm install -r /data/local/tmp/arc.apk; rm -f /data/local/tmp/arc.apk");
                        main.post(() -> say(null));
                        if (!r.contains("Success")) throw new java.io.IOException(r.trim());
                    }
                    a.shell("appops set " + pkg + " SYSTEM_ALERT_WINDOW allow; pm grant " + pkg + " android.permission.POST_NOTIFICATIONS 2>/dev/null");
                    a.shell("am start-foreground-service -n " + pkg + "/.ScreenCoverService --ef frac " + frac);
                    msg = L.t("📵 Oben ist jetzt aus – Kabel darf ab. Am Handy: Benachrichtigung tippen = wieder ganz an.");
                } else {
                    a.shell("am start-foreground-service -n " + pkg + "/.ScreenCoverService --ez off true");
                    msg = L.t("Handy-Bildschirm wieder ganz an");
                }
                prefs.edit().putBoolean("cover", on).apply();
            } catch (Exception e) {
                msg = L.t("Ging nicht: ") + e.getMessage();
            }
            final String m2 = msg;
            main.post(() -> {
                chipV.setText(prefs.getBoolean("cover", false) ? "▀ AN" : "▀");
                android.widget.Toast.makeText(this, m2, android.widget.Toast.LENGTH_LONG).show();
            });
        }, "phone-cover").start();
    }

    /* ---------------- connect → unlock → mirror ---------------- */

    private void start(Intent i) {
        UsbManager um = getSystemService(UsbManager.class);
        UsbDevice dev = i == null ? null : i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
        if (dev == null || AdbUsb.adbInterface(dev) == null) {
            dev = null;
            for (UsbDevice d : um.getDeviceList().values()) if (AdbUsb.adbInterface(d) != null) { dev = d; break; }
        }
        if (dev == null) {
            say(L.t("Kein Handy mit USB-Debugging gefunden.\n\nKabel einstecken. Am Handy muss USB-Debugging an sein.\nFalls nichts passiert: am Tablet in der USB-Meldung „USB gesteuert von: dieses Gerät“ wählen."));
            return;
        }
        if (!um.hasPermission(dev)) {
            Intent pi = new Intent(ACTION_PERM).setPackage(getPackageName());
            um.requestPermission(dev, PendingIntent.getBroadcast(this, 0, pi, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            return;
        }
        final UsbDevice d = dev;
        running = true;
        worker = new Thread(() -> {
            try {
                run(um, d);
            } catch (Exception e) {
                if (running) say(L.t("Verbindung abgebrochen") + ":\n" + e.getMessage());
            } finally {
                running = false;
            }
        }, "phone-link");
        worker.start();
    }

    private void run(UsbManager um, UsbDevice dev) throws Exception {
        say(L.t("Verbinde mit dem Handy…"));
        AdbUsb a = new AdbUsb(um, dev, key());
        adb = a;
        a.connect(this::say, 60_000);

        String pin = pin();
        if (pin != null) {
            say(L.t("Entsperre…"));
            String r = a.shell(unlockCmd(pin));
            if (r.contains("UNLOCKED")) Thread.sleep(700);
        } else {
            a.shell("input keyevent KEYCODE_WAKEUP");
        }

        say(L.t("Starte Bild…"));
        byte[] jar = asset("scrcpy-server.jar");
        a.push(jar, REMOTE_JAR, 0100644);
        int maxSize = Math.min(1920, Math.max(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels));
        server = a.open("shell:CLASSPATH=" + REMOTE_JAR + " app_process / com.genymobile.scrcpy.Server " + SCRCPY_VERSION
            + " tunnel_forward=true audio=false control=true cleanup=true power_off_on_close=true stay_awake=true"
            + " max_size=" + maxSize + " video_bit_rate=8000000 max_fps=60"
            + " send_device_meta=false send_dummy_byte=false send_stream_meta=true send_frame_meta=true log_level=warn");
        if (server == null) throw new IOException(L.t("Server liess sich nicht starten"));
        AdbUsb.Stream v = null;
        for (int k = 0; k < 40 && v == null; k++) {
            v = a.open("localabstract:scrcpy");
            if (v == null) Thread.sleep(150);
        }
        if (v == null) throw new IOException(L.t("Kein Bild vom Handy") + " " + drain(server));
        video = v;
        control = a.open("localabstract:scrcpy");

        surfaceReady.await(10, TimeUnit.SECONDS);
        say(null);
        if (prefs.getBoolean("black", true)) main.postDelayed(() -> displayPower(false), 800);
        decode(v);
    }

    /** Wake, swipe up, type the PIN – only if the phone is actually locked. */
    private static String unlockCmd(String pin) {
        return "if dumpsys window policy | grep -q mInputRestricted=true || dumpsys window | grep -qE "
            + "'mDreamingLockscreen=true|isKeyguardShowing=true|mShowingLockscreen=true'; then "
            + "set -- $(wm size | tail -n 1 | sed 's/.*: //; s/x/ /'); W=$1; H=$2; "
            + "input keyevent KEYCODE_WAKEUP; sleep 0.2; "
            + "input swipe $((W/2)) $((H*85/100)) $((W/2)) $((H*30/100)) 150; sleep 0.35; "
            + "input text " + pin + "; input keyevent KEYCODE_ENTER; echo UNLOCKED; "
            + "else input keyevent KEYCODE_WAKEUP; echo OPEN; fi";
    }

    private void decode(AdbUsb.Stream v) throws Exception {
        byte[] id = new byte[4];
        v.readFully(id);
        if (ByteBuffer.wrap(id).getInt() != 0x68323634) throw new IOException(L.t("Handy liefert kein H.264-Bild"));
        byte[] h = new byte[12];
        MediaCodec dec = null;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        try {
            while (running) {
                v.readFully(h);
                ByteBuffer hb = ByteBuffer.wrap(h);
                if ((h[0] & 0x80) != 0) {                         // new session: size changed (rotation)
                    hb.getInt();
                    int w = hb.getInt(), ht = hb.getInt();
                    videoW = w;
                    videoH = ht;
                    main.post(this::fitSurface);
                    if (dec != null) { dec.stop(); dec.release(); }
                    dec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
                    MediaFormat fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, ht);
                    if (Build.VERSION.SDK_INT >= 30) fmt.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
                    dec.configure(fmt, surface.getHolder().getSurface(), null, 0);
                    dec.start();
                    continue;
                }
                long pts = hb.getLong();
                int size = hb.getInt();
                if (size < 0 || size > 16 * 1024 * 1024) throw new IOException("bad frame");
                byte[] pkt = new byte[size];
                v.readFully(pkt);
                if (dec == null) continue;
                boolean config = (pts & (1L << 62)) != 0;
                int idx = dec.dequeueInputBuffer(50_000);
                if (idx >= 0) {
                    ByteBuffer ib = dec.getInputBuffer(idx);
                    ib.clear();
                    ib.put(pkt);
                    dec.queueInputBuffer(idx, 0, size, config ? 0 : (pts & 0x1FFFFFFFFFFFFFFFL),
                        config ? MediaCodec.BUFFER_FLAG_CODEC_CONFIG : 0);
                }
                for (int o; (o = dec.dequeueOutputBuffer(info, 0)) >= 0 || o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED; ) {
                    if (o >= 0) dec.releaseOutputBuffer(o, true);
                }
            }
        } finally {
            if (dec != null) { try { dec.stop(); } catch (Exception ignored) { } dec.release(); }
        }
    }

    private void stop() {
        running = false;
        AdbUsb a = adb;
        adb = null;
        if (a != null) ctl.execute(a::close);
    }

    private String drain(AdbUsb.Stream s) {
        try {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            long end = System.currentTimeMillis() + 500;
            while (System.currentTimeMillis() < end && !s.data.isEmpty()) {
                int n = s.read(b, 0, b.length);
                if (n <= 0) break;
                o.write(b, 0, n);
            }
            return o.toString("UTF-8").trim();
        } catch (Exception e) {
            return "";
        }
    }

    /* ---------------- control (scrcpy control messages) ---------------- */

    private void touch(MotionEvent e) {
        if (control == null || videoW == 0) return;
        int act = e.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN && bar.getVisibility() == View.VISIBLE) main.postDelayed(() -> bar.setAlpha(0.35f), 1500);
        int[] which;
        int sendAct;
        if (act == MotionEvent.ACTION_MOVE) {
            which = new int[e.getPointerCount()];
            for (int i = 0; i < which.length; i++) which[i] = i;
            sendAct = 2;
        } else if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_POINTER_DOWN) {
            which = new int[]{e.getActionIndex()};
            sendAct = 0;
        } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_POINTER_UP || act == MotionEvent.ACTION_CANCEL) {
            which = new int[]{e.getActionIndex()};
            sendAct = 1;
        } else {
            return;
        }
        float sx = videoW / (float) Math.max(1, surface.getWidth()), sy = videoH / (float) Math.max(1, surface.getHeight());
        ByteBuffer b = ByteBuffer.allocate(32 * which.length);
        for (int i : which) {
            b.put((byte) 2).put((byte) sendAct).putLong(e.getPointerId(i));
            b.putInt(Math.round(e.getX(i) * sx)).putInt(Math.round(e.getY(i) * sy));
            b.putShort((short) videoW).putShort((short) videoH);
            b.putShort(sendAct == 1 ? (short) 0 : (short) 0xFFFF);
            b.putInt(0).putInt(0);
        }
        sendControl(b.array());
    }

    private void backKey() { sendControl(new byte[]{4, 0, 4, 1}); }

    private void displayPower(boolean on) { sendControl(new byte[]{10, (byte) (on ? 1 : 0)}); }

    private void toggleBlack(TextView v) {
        boolean black = !prefs.getBoolean("black", true);
        prefs.edit().putBoolean("black", black).apply();
        v.setText(black ? "◐" : "◑");
        displayPower(!black);
    }

    private void sendControl(byte[] msg) {
        AdbUsb.Stream c = control;
        if (c == null) return;
        ctl.execute(() -> { try { c.write(msg); } catch (IOException ignored) { } });
    }

    /* ---------------- settings: PIN + key ---------------- */

    private void settings() {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(22), dp(10), dp(22), 0);
        EditText pin = new EditText(this);
        pin.setHint(pin() == null ? L.t("Handy-PIN (bleibt verschlüsselt hier)") : L.t("PIN gespeichert – neu eingeben zum Ändern"));
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        f.addView(pin);
        Switch black = new Switch(this);
        black.setText(L.t("Handy-Bildschirm schwarz"));
        black.setChecked(prefs.getBoolean("black", true));
        black.setPadding(0, dp(12), 0, dp(12));
        f.addView(black);
        TextView keyInfo = new TextView(this);
        keyInfo.setText(L.t("Damit das Handy dieses Tablet ohne Nachfrage akzeptiert: den Mac-Schlüssel übernehmen (~/.android/adbkey). Sonst einmal am Handy „USB-Debugging zulassen → Immer“ bestätigen."));
        keyInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        f.addView(keyInfo);
        new AlertDialog.Builder(this).setTitle(L.t("Handy-Spiegel")).setView(f)
            .setPositiveButton(L.t("Speichern"), (d, i) -> {
                String p = pin.getText().toString().trim();
                if (!p.isEmpty()) {
                    if (!p.matches("[0-9A-Za-z]{4,16}")) Toast.makeText(this, L.t("PIN: 4–16 Ziffern/Buchstaben"), Toast.LENGTH_SHORT).show();
                    else savePin(p);
                }
                prefs.edit().putBoolean("black", black.isChecked()).apply();
                if (!running) start(null);
            })
            .setNeutralButton(L.t("Mac-Schlüssel…"), (d, i) -> {
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                try { startActivityForResult(pick, PICK_KEY); } catch (RuntimeException ignored) { }
            })
            .setNegativeButton(L.t("Abbrechen"), null).show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK_KEY || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        try (InputStream in = getContentResolver().openInputStream(u)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            byte[] der = pemToPkcs8(o.toString("UTF-8"));
            KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));   // validate
            try (FileOutputStream f = new FileOutputStream(keyFile())) { f.write(der); }
            boolean gone = false;
            try { gone = android.provider.DocumentsContract.deleteDocument(getContentResolver(), u); } catch (Exception ignored) { }
            Toast.makeText(this, L.t("Mac-Schlüssel übernommen") + (gone ? "" : " – " + L.t("bitte die Datei jetzt löschen")), Toast.LENGTH_LONG).show();
            if (!running) start(null);
        } catch (Exception e) {
            Toast.makeText(this, L.t("Das ist kein adbkey") + ": " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private File keyFile() { return new File(getFilesDir(), "adbkey.pk8"); }

    /** This tablet's ADB key (made once, or the Mac's if imported). */
    private RSAPrivateCrtKey key() throws Exception {
        File f = keyFile();
        if (!f.exists()) {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(new RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4));
            byte[] der = g.generateKeyPair().getPrivate().getEncoded();
            try (FileOutputStream o = new FileOutputStream(f)) { o.write(der); }
        }
        byte[] der = Files.readAllBytes(f.toPath());
        return (RSAPrivateCrtKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    /** PEM → PKCS#8 DER; an old "RSA PRIVATE KEY" (PKCS#1) is wrapped. */
    static byte[] pemToPkcs8(String pem) throws IOException {
        boolean pkcs1 = pem.contains("BEGIN RSA PRIVATE KEY");
        String b64 = pem.replaceAll("-----[^-]+-----", "").replaceAll("\\s", "");
        byte[] der = Base64.decode(b64, Base64.DEFAULT);
        if (!pkcs1) return der;
        byte[] algo = {0x30, 0x0d, 0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00};
        byte[] ver = {0x02, 0x01, 0x00};
        byte[] oct = der(0x04, der);
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(ver);
        body.write(algo);
        body.write(oct);
        return der(0x30, body.toByteArray());
    }

    private static byte[] der(int tag, byte[] content) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(tag);
        int n = content.length;
        if (n < 128) o.write(n);
        else if (n < 256) { o.write(0x81); o.write(n); }
        else if (n < 65536) { o.write(0x82); o.write(n >> 8); o.write(n & 0xff); }
        else { o.write(0x83); o.write(n >> 16); o.write((n >> 8) & 0xff); o.write(n & 0xff); }
        o.write(content, 0, n);
        return o.toByteArray();
    }

    /* PIN: AES-GCM with a key that never leaves the Android Keystore. */

    private SecretKey pinKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias("arc_phone_pin")) {
            KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder("arc_phone_pin", KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            g.generateKey();
        }
        return (SecretKey) ks.getKey("arc_phone_pin", null);
    }

    private void savePin(String pin) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, pinKey());
            byte[] ct = c.doFinal(pin.getBytes(StandardCharsets.UTF_8));
            prefs.edit().putString("pin_iv", Base64.encodeToString(c.getIV(), Base64.NO_WRAP))
                .putString("pin", Base64.encodeToString(ct, Base64.NO_WRAP)).apply();
            Toast.makeText(this, L.t("PIN gespeichert"), Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, L.t("PIN konnte nicht gespeichert werden"), Toast.LENGTH_SHORT).show();
        }
    }

    private String pin() {
        String ct = prefs.getString("pin", null), iv = prefs.getString("pin_iv", null);
        if (ct == null || iv == null) return null;
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, pinKey(), new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            String p = new String(c.doFinal(Base64.decode(ct, Base64.NO_WRAP)), StandardCharsets.UTF_8);
            return p.matches("[0-9A-Za-z]{4,16}") ? p : null;
        } catch (Exception e) {
            return null;
        }
    }

    /* ---------------- view ---------------- */

    @Override public void surfaceCreated(SurfaceHolder h) { surfaceReady.countDown(); }
    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int ht) { }
    @Override public void surfaceDestroyed(SurfaceHolder h) { }

    /** Letterbox the phone picture into the tablet screen. */
    private void fitSurface() {
        int W = root.getWidth(), H = root.getHeight();
        if (W == 0 || videoW == 0) return;
        float k = Math.min(W / (float) videoW, H / (float) videoH);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round(videoW * k), Math.round(videoH * k), Gravity.CENTER);
        surface.setLayoutParams(lp);
    }

    private void say(String s) {
        main.post(() -> {
            status.setText(s == null ? "" : s);
            status.setVisibility(s == null ? View.GONE : View.VISIBLE);
        });
    }

    private byte[] asset(String name) throws IOException {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toByteArray();
        }
    }

    private TextView chip(String s, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(0xFFF2EEE4);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(44));
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable d = new GradientDrawable();
        d.setColor(0x99202020);
        d.setCornerRadius(dp(22));
        t.setBackground(d);
        t.setOnClickListener(v -> { bar.setAlpha(1f); l.onClick(v); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(dp(4), 0, dp(4), 0);
        t.setLayoutParams(lp);
        return t;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
