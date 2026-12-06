package ch.architectdna.mirror;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** On the tablet: waits for the phone, shows its screen, sends touches, keys and text back. */
public class ViewActivity extends Activity implements SurfaceHolder.Callback {
    private SurfaceView sv;
    private FrameLayout stage;
    private TextView wait;
    private EditText typer;
    private volatile android.view.Surface surface;
    private volatile boolean alive = true;
    private ServerSocket server;
    private volatile Socket peer;
    private volatile DataOutputStream out;
    private final ExecutorService tx = Executors.newSingleThreadExecutor();
    private int vw, vh;
    private long lastMove;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.BLACK); getWindow().setNavigationBarColor(Color.BLACK);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(Color.BLACK);
        stage = new FrameLayout(this);
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1f));
        sv = new SurfaceView(this);
        sv.getHolder().addCallback(this);
        stage.addView(sv, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        wait = new TextView(this); wait.setTextColor(0xFFE8EEF2); wait.setTextSize(18); wait.setGravity(Gravity.CENTER);
        wait.setPadding(40, 40, 40, 40); wait.setBackgroundColor(Color.BLACK);
        stage.addView(wait, new FrameLayout.LayoutParams(-1, -1));
        sv.setOnTouchListener((v, e) -> { onTouch(e); return true; });

        typer = new EditText(this);
        typer.setTextColor(Color.WHITE); typer.setHintTextColor(0xFF5B6874); typer.setHint("Text fürs Handy … Enter = senden");
        typer.setSingleLine(true); typer.setImeOptions(EditorInfo.IME_ACTION_SEND); typer.setVisibility(View.GONE);
        typer.setOnEditorActionListener((v, id, e) -> { sendText(typer.getText().toString()); typer.setText(""); return true; });
        root.addView(typer, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout bar = new LinearLayout(this); bar.setGravity(Gravity.CENTER); bar.setPadding(0, 8, 0, 8);
        bar.addView(btn("◀", v -> key(Proto.K_BACK)), w());
        bar.addView(btn("●", v -> key(Proto.K_HOME)), w());
        bar.addView(btn("■", v -> key(Proto.K_RECENTS)), w());
        bar.addView(btn("⌨", v -> toggleTyper()), w());
        bar.addView(btn("🔅", v -> key(Proto.K_DIM)), w());
        bar.addView(btn("✕", v -> finish()), w());
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        showWait("Warte aufs Handy …");
        new Thread(this::serve, "arc-mirror-view").start();
    }

    private TextView btn(String s, View.OnClickListener l) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(20); t.setTextColor(0xFFE8EEF2); t.setGravity(Gravity.CENTER);
        t.setPadding(0, 18, 0, 18); t.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable g = new GradientDrawable(); g.setColor(0xFF10141A); g.setCornerRadius(40); t.setBackground(g);
        t.setOnClickListener(l); return t;
    }
    private LinearLayout.LayoutParams w() { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1f); l.setMargins(6, 0, 6, 0); return l; }

    private void showWait(String head) {
        StringBuilder ips = new StringBuilder();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(ni.getInetAddresses()))
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) ips.append(a.getHostAddress()).append("  ");
        } catch (Exception ignored) { }
        String msg = head + "\n\nAm Handy: ARC Mirror → «Dieses Handy zeigen».\nBeide im selben WLAN oder Hotspot.\n\nTablet-Adresse: " + ips.toString().trim();
        runOnUiThread(() -> { wait.setText(msg); wait.setVisibility(View.VISIBLE); });
    }

    @Override public void surfaceCreated(SurfaceHolder h) { surface = h.getSurface(); }
    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { surface = h.getSurface(); }
    @Override public void surfaceDestroyed(SurfaceHolder h) { surface = null; }

    private void serve() {
        try {
            server = new ServerSocket(Proto.PORT);
            server.setReuseAddress(true);
            while (alive) {
                Socket s = server.accept();
                try { if (peer != null) peer.close(); } catch (Exception ignored) { }
                peer = s;
                s.setTcpNoDelay(true);
                out = new DataOutputStream(s.getOutputStream());
                play(s);
                if (alive) showWait("Verbindung beendet. Warte aufs Handy …");
            }
        } catch (Exception e) {
            if (alive) showWait("Fehler: " + e.getMessage());
        }
    }

    private void play(Socket s) {
        MediaCodec dec = null;
        try {
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 1 << 16));
            if (in.readInt() != Proto.MAGIC) return;
            vw = in.readInt(); vh = in.readInt();
            runOnUiThread(() -> { wait.setVisibility(View.GONE); fit(); });
            while (surface == null) Thread.sleep(50);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (alive) {
                byte type = in.readByte();
                int len = in.readInt();
                byte[] data = new byte[len];
                in.readFully(data);
                if (type == Proto.CONFIG) {
                    if (dec != null) { try { dec.stop(); dec.release(); } catch (Exception ignored) { } }
                    MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, vw, vh);
                    f.setByteBuffer("csd-0", ByteBuffer.wrap(data));
                    dec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
                    dec.configure(f, surface, null, 0);
                    dec.start();
                    continue;
                }
                if (dec == null) continue;
                int ix = dec.dequeueInputBuffer(50_000);
                if (ix >= 0) {
                    ByteBuffer ib = dec.getInputBuffer(ix);
                    ib.clear(); ib.put(data);
                    dec.queueInputBuffer(ix, 0, len, System.nanoTime() / 1000, 0);
                }
                int ox;
                while ((ox = dec.dequeueOutputBuffer(info, 0)) >= 0) dec.releaseOutputBuffer(ox, true);
            }
        } catch (Exception ignored) {
        } finally {
            if (dec != null) try { dec.stop(); dec.release(); } catch (Exception ignored) { }
        }
    }

    /** Keep the phone's aspect ratio, centred. */
    private void fit() {
        int W = stage.getWidth(), H = stage.getHeight();
        if (W == 0 || H == 0 || vw == 0) { stage.post(this::fit); return; }
        float k = Math.min(W / (float) vw, H / (float) vh);
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(Math.round(vw * k), Math.round(vh * k), Gravity.CENTER);
        sv.setLayoutParams(l);
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration c) { super.onConfigurationChanged(c); stage.post(this::fit); }

    private void onTouch(MotionEvent e) {
        int a = e.getActionMasked();
        byte act;
        if (a == MotionEvent.ACTION_DOWN) act = Proto.DOWN;
        else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) act = Proto.UP;
        else if (a == MotionEvent.ACTION_MOVE) {
            long now = System.currentTimeMillis();
            if (now - lastMove < 25) return;
            lastMove = now; act = Proto.MOVE;
        } else return;
        float x = e.getX() / sv.getWidth(), y = e.getY() / sv.getHeight();
        byte fa = act;
        send(o -> { o.writeByte(Proto.TOUCH); o.writeByte(fa); o.writeFloat(x); o.writeFloat(y); });
    }

    private void key(byte k) { send(o -> { o.writeByte(Proto.KEY); o.writeByte(k); }); }
    private void sendText(String t) { if (!t.isEmpty()) send(o -> { o.writeByte(Proto.TEXT); o.writeUTF(t); }); }

    private void toggleTyper() {
        boolean show = typer.getVisibility() != View.VISIBLE;
        typer.setVisibility(show ? View.VISIBLE : View.GONE);
        InputMethodManager im = getSystemService(InputMethodManager.class);
        if (show) { typer.requestFocus(); im.showSoftInput(typer, 0); } else im.hideSoftInputFromWindow(typer.getWindowToken(), 0);
    }

    /** A hardware keyboard on the tablet types straight into the phone (when the text row is closed). */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (typer.getVisibility() == View.VISIBLE || e.getAction() != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(e);
        int kc = e.getKeyCode();
        if (kc == KeyEvent.KEYCODE_DEL) { key(Proto.K_DEL); return true; }
        if (kc == KeyEvent.KEYCODE_ENTER) { key(Proto.K_ENTER); return true; }
        if (kc == KeyEvent.KEYCODE_ESCAPE) { key(Proto.K_BACK); return true; }
        int ch = e.getUnicodeChar();
        if (ch > 0) { sendText(new String(Character.toChars(ch))); return true; }
        return super.dispatchKeyEvent(e);
    }

    interface W { void go(DataOutputStream o) throws Exception; }
    private void send(W w) {
        DataOutputStream o = out;
        if (o == null) return;
        tx.execute(() -> { try { w.go(o); o.flush(); } catch (Exception ignored) { } });
    }

    @Override protected void onDestroy() {
        alive = false;
        try { if (server != null) server.close(); } catch (Exception ignored) { }
        try { if (peer != null) peer.close(); } catch (Exception ignored) { }
        tx.shutdownNow();
        super.onDestroy();
    }
}
