package ch.architectdna.mirror;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Surface;
import android.view.WindowManager;

import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/** On the phone: films the screen, finds the tablet on the network, streams to it, takes its touches back. */
public class SendService extends Service {
    static volatile String status = "";
    static volatile boolean running;

    private MediaProjection mp;
    private VirtualDisplay vd;
    private MediaCodec enc;
    private Socket sock;
    private PowerManager.WakeLock wl;
    private int oldBright = -1, oldMode = -1;
    private boolean auto;
    private final Handler main = new Handler(Looper.getMainLooper());

    static void say(String s) { status = s; }

    @Override public int onStartCommand(Intent i, int f, int id) {
        if (i != null && "stop".equals(i.getAction())) { stopSelf(); return START_NOT_STICKY; }
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel("m") == null) nm.createNotificationChannel(new NotificationChannel("m", "ARC Mirror", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "m").setSmallIcon(android.R.drawable.ic_menu_slideshow)
            .setContentTitle("ARC Mirror läuft").setContentText("Dieses Handy wird aufs Tablet gespiegelt")
            .addAction(new Notification.Action.Builder(null, "Stopp",
                PendingIntent.getService(this, 1, new Intent(this, SendService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)).build())
            .setOngoing(true).build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(9, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        else startForeground(9, n);
        if (running || i == null) return START_NOT_STICKY;
        int code = i.getIntExtra("code", 0);
        Intent data = i.getParcelableExtra("data");
        String ip = i.getStringExtra("ip");
        auto = i.getBooleanExtra("auto", false);
        mp = getSystemService(MediaProjectionManager.class).getMediaProjection(code, data);
        if (mp == null) { say("Bildschirmaufnahme abgelehnt"); stopSelf(); return START_NOT_STICKY; }
        mp.registerCallback(new MediaProjection.Callback() { @Override public void onStop() { stopSelf(); } }, main);
        running = true;
        new Thread(() -> run(ip), "arc-mirror-send").start();
        return START_NOT_STICKY;
    }

    private void run(String manualIp) {
        try {
            say("Sucht das Tablet …");
            sock = find(manualIp);
            // by cable the tablet's viewer may still be opening: keep looking for ~45 s
            for (int k = 0; auto && sock == null && running && k < 9; k++) { Thread.sleep(5000); sock = find(manualIp); }
            if (sock == null) { say("Kein Tablet gefunden. Am Tablet «Handy hier anzeigen» öffnen."); main.post(this::stopSelf); return; }
            getSharedPreferences("m", MODE_PRIVATE).edit().putString("last", sock.getInetAddress().getHostAddress()).apply();
            sock.setTcpNoDelay(true);
            say("Verbunden mit " + sock.getInetAddress().getHostAddress());
            keepAwake(true);
            if (auto) main.post(this::toggleDim);           // by cable: phone goes dark right away

            DisplayMetrics dm = new DisplayMetrics();
            getSystemService(WindowManager.class).getDefaultDisplay().getRealMetrics(dm);
            float k = Math.min(1f, 1600f / Math.max(dm.widthPixels, dm.heightPixels));
            int w = Math.round(dm.widthPixels * k / 16f) * 16, h = Math.round(dm.heightPixels * k / 16f) * 16;

            MediaFormat fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
            fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            fmt.setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000);
            fmt.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
            fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
            fmt.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000);
            enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            Surface in = enc.createInputSurface();
            enc.start();
            vd = mp.createVirtualDisplay("arc-mirror", w, h, dm.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, in, null, null);

            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(sock.getOutputStream(), 1 << 16));
            out.writeInt(Proto.MAGIC); out.writeInt(w); out.writeInt(h); out.flush();
            Socket s = sock;
            new Thread(() -> readInput(s), "arc-mirror-input").start();

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            byte[] buf = new byte[1 << 16];
            while (running) {
                int ix = enc.dequeueOutputBuffer(info, 20_000);
                if (ix < 0) continue;
                ByteBuffer bb = enc.getOutputBuffer(ix);
                if (bb != null && info.size > 0) {
                    if (buf.length < info.size) buf = new byte[info.size * 2];
                    bb.position(info.offset); bb.get(buf, 0, info.size);
                    out.writeByte((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0 ? Proto.CONFIG : Proto.FRAME);
                    out.writeInt(info.size);
                    out.write(buf, 0, info.size);
                    out.flush();
                }
                enc.releaseOutputBuffer(ix, false);
            }
        } catch (Exception e) {
            if (running) say("Verbindung weg: " + e.getMessage());
        } finally {
            main.post(this::stopSelf);
        }
    }

    private void readInput(Socket s) {
        try (DataInputStream in = new DataInputStream(s.getInputStream())) {
            while (running) {
                byte t = in.readByte();
                ControlService c = ControlService.me;
                if (t == Proto.TOUCH) {
                    byte a = in.readByte(); float x = in.readFloat(), y = in.readFloat();
                    if (c != null) c.touch(a, x, y);
                } else if (t == Proto.TEXT) {
                    String txt = in.readUTF();
                    if (c != null) main.post(() -> c.text(txt));
                } else if (t == Proto.KEY) {
                    byte k = in.readByte();
                    if (k == Proto.K_DIM) main.post(this::toggleDim);
                    else if (c != null) main.post(() -> c.key(k));
                }
            }
        } catch (Exception ignored) {
            main.post(this::stopSelf);
        }
    }

    /** Last tablet first, then every address on this phone's networks (hotspot included), port PORT. */
    private Socket find(String manualIp) {
        List<String> first = new ArrayList<>();
        if (manualIp != null && !manualIp.isEmpty()) first.add(manualIp);
        String last = getSharedPreferences("m", MODE_PRIVATE).getString("last", "");
        if (!last.isEmpty()) first.add(last);
        for (String ip : first) { Socket s = connect(ip, 800); if (s != null) return s; }
        List<String> cand = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress a = ia.getAddress();
                    if (!(a instanceof Inet4Address) || ia.getNetworkPrefixLength() < 16) continue;
                    byte[] b = a.getAddress();
                    for (int x = 1; x < 255; x++) {
                        if ((b[3] & 0xff) == x) continue;
                        cand.add((b[0] & 0xff) + "." + (b[1] & 0xff) + "." + (b[2] & 0xff) + "." + x);
                    }
                }
            }
        } catch (Exception ignored) { }
        AtomicReference<Socket> hit = new AtomicReference<>();
        ExecutorService pool = Executors.newFixedThreadPool(48);
        for (String ip : cand) pool.execute(() -> {
            if (hit.get() != null) return;
            Socket s = connect(ip, 600);
            if (s != null && !hit.compareAndSet(null, s)) try { s.close(); } catch (Exception ignored) { }
        });
        pool.shutdown();
        try { pool.awaitTermination(25, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        return hit.get();
    }

    private static Socket connect(String ip, int timeout) {
        try { Socket s = new Socket(); s.connect(new InetSocketAddress(ip, Proto.PORT), timeout); return s; } catch (Exception e) { return null; }
    }

    @SuppressWarnings("deprecation")
    private void keepAwake(boolean on) {
        if (on && wl == null) {
            wl = getSystemService(PowerManager.class).newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK | PowerManager.ON_AFTER_RELEASE, "arcmirror:on");
            wl.acquire(6 * 60 * 60_000L);
        } else if (!on && wl != null) { if (wl.isHeld()) wl.release(); wl = null; }
    }

    /** "Phone screen dark": brightness to the minimum (an app can't switch the panel off without a computer). */
    private void toggleDim() {
        if (!Settings.System.canWrite(this)) { say("Für «Dunkel»: Systemeinstellungen ändern erlauben (in der App)"); return; }
        try {
            if (oldBright < 0) {
                oldBright = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
                oldMode = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
                Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
                Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 0);
            } else restoreDim();
        } catch (Exception ignored) { }
    }

    private void restoreDim() {
        if (oldBright < 0) return;
        try {
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, oldBright);
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, oldMode);
        } catch (Exception ignored) { }
        oldBright = -1;
    }

    @Override public void onDestroy() {
        running = false;
        restoreDim();
        keepAwake(false);
        try { if (sock != null) sock.close(); } catch (Exception ignored) { }
        try { if (vd != null) vd.release(); } catch (Exception ignored) { }
        try { if (enc != null) { enc.stop(); enc.release(); } } catch (Exception ignored) { }
        try { if (mp != null) mp.stop(); } catch (Exception ignored) { }
        if (!status.startsWith("Kein") && !status.startsWith("Verbindung")) say("Gestoppt");
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
