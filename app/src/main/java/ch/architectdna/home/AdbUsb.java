package ch.architectdna.home;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.interfaces.RSAPrivateCrtKey;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * A small ADB host over USB: lets this tablet talk to a phone exactly the way `adb` on a computer
 * does (the phone only needs USB debugging on and this key allowed once). Messages, RSA auth,
 * streams with flow control, "shell:" and the "sync:" file push.
 */
final class AdbUsb implements Closeable {

    private static final int A_CNXN = 0x4e584e43, A_AUTH = 0x48545541, A_OPEN = 0x4e45504f, A_OKAY = 0x59414b4f,
        A_CLSE = 0x45534c43, A_WRTE = 0x45545257;
    private static final int VERSION = 0x01000001, MAX_PAYLOAD = 256 * 1024;
    private static final int AUTH_TOKEN = 1, AUTH_SIGNATURE = 2, AUTH_RSAPUBLICKEY = 3;

    /** Is this a phone with USB debugging (the ADB interface: class ff, subclass 42, protocol 01)? */
    static UsbInterface adbInterface(UsbDevice d) {
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            UsbInterface f = d.getInterface(i);
            if (f.getInterfaceClass() == 0xff && f.getInterfaceSubclass() == 0x42 && f.getInterfaceProtocol() == 0x01) return f;
        }
        return null;
    }

    interface Status { void say(String s); }

    private final UsbDeviceConnection conn;
    private final UsbInterface intf;
    private final UsbEndpoint in, out;
    private final RSAPrivateCrtKey key;
    private final Object writeLock = new Object();
    private final Map<Integer, Stream> streams = new ConcurrentHashMap<>();
    private int nextId = 1;
    private int maxData = 4096;
    private volatile boolean closed;
    private Thread reader;

    AdbUsb(UsbManager um, UsbDevice dev, RSAPrivateCrtKey key) throws IOException {
        this.key = key;
        intf = adbInterface(dev);
        if (intf == null) throw new IOException("no ADB interface – is USB debugging on?");
        UsbEndpoint i = null, o = null;
        for (int k = 0; k < intf.getEndpointCount(); k++) {
            UsbEndpoint e = intf.getEndpoint(k);
            if (e.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
            if (e.getDirection() == UsbConstants.USB_DIR_IN) i = e; else o = e;
        }
        if (i == null || o == null) throw new IOException("ADB endpoints missing");
        in = i;
        out = o;
        conn = um.openDevice(dev);
        if (conn == null) throw new IOException("USB permission missing");
        if (!conn.claimInterface(intf, true)) { conn.close(); throw new IOException("USB interface busy"); }
    }

    /* ---------------- connect + auth ---------------- */

    /** Handshake; waits up to `allowMs` for the person to tap "Allow" if the phone doesn't know this key yet. */
    void connect(Status st, long allowMs) throws IOException {
        send(A_CNXN, VERSION, MAX_PAYLOAD, "host::\0".getBytes(StandardCharsets.UTF_8));
        boolean signed = false;
        long deadline = System.currentTimeMillis() + 15_000;
        while (true) {
            if (System.currentTimeMillis() > deadline) throw new IOException("phone did not answer");
            Msg m = readMsg(Math.max(500, (int) (deadline - System.currentTimeMillis())));
            if (m == null) continue;
            if (m.cmd == A_CNXN) {
                maxData = Math.min(MAX_PAYLOAD, Math.max(4096, m.arg1));
                break;
            }
            if (m.cmd == A_AUTH && m.arg0 == AUTH_TOKEN) {
                if (!signed) {
                    signed = true;
                    send(A_AUTH, AUTH_SIGNATURE, 0, sign(m.data));
                } else {
                    send(A_AUTH, AUTH_RSAPUBLICKEY, 0, publicKey(key));
                    st.say(L.t("Am Handy „USB-Debugging zulassen“ bestätigen (Immer zulassen)…"));
                    deadline = System.currentTimeMillis() + allowMs;
                }
            }
        }
        reader = new Thread(this::readLoop, "adb-usb-read");
        reader.setDaemon(true);
        reader.start();
    }

    /** RSA PKCS#1 v1.5 signature over the 20-byte token, treated as a SHA-1 digest (what adbd expects). */
    private byte[] sign(byte[] token) {
        int k = (key.getModulus().bitLength() + 7) / 8;
        byte[] prefix = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};
        byte[] em = new byte[k];
        em[0] = 0; em[1] = 1;
        int ps = k - 3 - prefix.length - token.length;
        for (int i = 0; i < ps; i++) em[2 + i] = (byte) 0xff;
        em[2 + ps] = 0;
        System.arraycopy(prefix, 0, em, 3 + ps, prefix.length);
        System.arraycopy(token, 0, em, 3 + ps + prefix.length, token.length);
        byte[] s = new BigInteger(1, em).modPow(key.getPrivateExponent(), key.getModulus()).toByteArray();
        byte[] outb = new byte[k];
        int copy = Math.min(k, s.length);
        System.arraycopy(s, s.length - copy, outb, k - copy, copy);
        return outb;
    }

    /** The public key in adb's own format (android_pubkey_encode), base64 + name. */
    static byte[] publicKey(RSAPrivateCrtKey key) {
        BigInteger n = key.getModulus();
        int words = n.bitLength() / 32;
        ByteBuffer b = ByteBuffer.allocate(4 + 4 + words * 4 * 2 + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(words);
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        long n0inv = r32.subtract(n.mod(r32).modInverse(r32)).longValue();
        b.putInt((int) n0inv);
        putLe(b, n, words * 4);
        BigInteger rr = BigInteger.ONE.shiftLeft(words * 32 * 2).mod(n);
        putLe(b, rr, words * 4);
        b.putInt(key.getPublicExponent().intValue());
        String s = Base64.encodeToString(b.array(), Base64.NO_WRAP) + " arc-dna@tablet\0";
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static void putLe(ByteBuffer b, BigInteger v, int len) {
        byte[] be = v.toByteArray();
        for (int i = 0; i < len; i++) {
            int j = be.length - 1 - i;
            b.put(j >= 0 ? be[j] : 0);
        }
    }

    /* ---------------- wire ---------------- */

    private static final class Msg { int cmd, arg0, arg1; byte[] data = new byte[0]; }

    private void send(int cmd, int a0, int a1, byte[] data) throws IOException {
        if (data == null) data = new byte[0];
        ByteBuffer h = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        int sum = 0;
        for (byte x : data) sum += x & 0xff;
        h.putInt(cmd).putInt(a0).putInt(a1).putInt(data.length).putInt(sum).putInt(~cmd);
        synchronized (writeLock) {
            bulkOut(h.array(), 24);
            if (data.length > 0) bulkOut(data, data.length);
        }
    }

    private void bulkOut(byte[] b, int len) throws IOException {
        int off = 0;
        while (off < len) {
            int n = Math.min(16384, len - off);
            int r = conn.bulkTransfer(out, b, off, n, 5000);
            if (r < 0) throw new IOException("USB write failed");
            off += r;
        }
    }

    private final byte[] rbuf = new byte[16384];
    private final ByteArrayOutputStream pending = new ByteArrayOutputStream();

    /** Reads one whole message, gathering short USB packets; null on timeout. */
    private Msg readMsg(int timeoutMs) throws IOException {
        long end = System.currentTimeMillis() + timeoutMs;
        while (true) {
            byte[] p = pending.toByteArray();
            if (p.length >= 24) {
                ByteBuffer h = ByteBuffer.wrap(p, 0, 24).order(ByteOrder.LITTLE_ENDIAN);
                Msg m = new Msg();
                m.cmd = h.getInt(); m.arg0 = h.getInt(); m.arg1 = h.getInt();
                int len = h.getInt();
                if (len < 0 || len > MAX_PAYLOAD * 2) throw new IOException("bad ADB message");
                if (p.length >= 24 + len) {
                    m.data = new byte[len];
                    System.arraycopy(p, 24, m.data, 0, len);
                    pending.reset();
                    pending.write(p, 24 + len, p.length - 24 - len);
                    return m;
                }
            }
            if (closed) throw new IOException("closed");
            int left = (int) (end - System.currentTimeMillis());
            if (left <= 0) return null;
            int r = conn.bulkTransfer(in, rbuf, rbuf.length, Math.min(left, 1000));
            if (r > 0) pending.write(rbuf, 0, r);
        }
    }

    private void readLoop() {
        try {
            while (!closed) {
                Msg m = readMsg(1000);
                if (m == null) continue;
                Stream s = streams.get(m.arg1);
                if (s == null) {
                    if (m.cmd == A_WRTE) send(A_CLSE, 0, m.arg0, null);
                    continue;
                }
                switch (m.cmd) {
                    case A_OKAY:
                        s.remote = m.arg0;
                        s.ready.release();
                        break;
                    case A_WRTE:
                        s.data.offer(m.data);
                        send(A_OKAY, s.local, s.remote, null);
                        break;
                    case A_CLSE:
                        s.remoteClosed = true;
                        s.data.offer(new byte[0]);
                        s.ready.release(16);
                        streams.remove(s.local);
                        break;
                    default:
                }
            }
        } catch (IOException e) {
            for (Stream s : streams.values()) { s.remoteClosed = true; s.data.offer(new byte[0]); s.ready.release(16); }
        }
    }

    boolean alive() { return !closed && reader != null && reader.isAlive(); }

    /* ---------------- streams ---------------- */

    final class Stream extends InputStream implements Closeable {
        final int local;
        volatile int remote;
        volatile boolean remoteClosed;
        final Semaphore ready = new Semaphore(0);
        final LinkedBlockingQueue<byte[]> data = new LinkedBlockingQueue<>();
        private byte[] cur;
        private int pos;

        Stream(int local) { this.local = local; }

        @Override public int read() throws IOException {
            byte[] b = new byte[1];
            return read(b, 0, 1) <= 0 ? -1 : b[0] & 0xff;
        }

        @Override public int read(byte[] b, int off, int len) throws IOException {
            while (cur == null || pos >= cur.length) {
                if (remoteClosed && data.isEmpty()) return -1;
                try { cur = data.take(); } catch (InterruptedException e) { throw new IOException("interrupted"); }
                pos = 0;
                if (cur.length == 0 && remoteClosed) return -1;
            }
            int n = Math.min(len, cur.length - pos);
            System.arraycopy(cur, pos, b, off, n);
            pos += n;
            return n;
        }

        void readFully(byte[] b) throws IOException {
            int o = 0;
            while (o < b.length) {
                int n = read(b, o, b.length - o);
                if (n < 0) throw new IOException("stream closed");
                o += n;
            }
        }

        /** Writes, waiting for the phone's OKAY after every chunk (ADB flow control). */
        void write(byte[] b, int off, int len) throws IOException {
            while (len > 0) {
                if (remoteClosed) throw new IOException("stream closed");
                int n = Math.min(maxData, len);
                byte[] chunk = new byte[n];
                System.arraycopy(b, off, chunk, 0, n);
                send(A_WRTE, local, remote, chunk);
                try {
                    if (!ready.tryAcquire(10, TimeUnit.SECONDS)) throw new IOException("phone stopped reading");
                } catch (InterruptedException e) { throw new IOException("interrupted"); }
                off += n;
                len -= n;
            }
        }

        void write(byte[] b) throws IOException { write(b, 0, b.length); }

        @Override public void close() {
            if (!remoteClosed) { try { send(A_CLSE, local, remote, null); } catch (IOException ignored) { } }
            remoteClosed = true;
            data.offer(new byte[0]);
            streams.remove(local);
        }
    }

    /** Opens a service ("shell:…", "localabstract:…", "sync:"); null if the phone refuses it. */
    Stream open(String dest) throws IOException {
        Stream s;
        synchronized (this) { s = new Stream(nextId++); }
        streams.put(s.local, s);
        send(A_OPEN, s.local, 0, (dest + "\0").getBytes(StandardCharsets.UTF_8));
        try {
            if (!s.ready.tryAcquire(10, TimeUnit.SECONDS)) { streams.remove(s.local); return null; }
        } catch (InterruptedException e) { throw new IOException("interrupted"); }
        if (s.remoteClosed) return null;
        return s;
    }

    /** Runs a shell command and returns everything it printed. */
    String shell(String cmd) throws IOException {
        Stream s = open("shell:" + cmd);
        if (s == null) throw new IOException("shell refused");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        for (int n; (n = s.read(b, 0, b.length)) > 0; ) o.write(b, 0, n);
        s.close();
        return o.toString("UTF-8");
    }

    /** `adb push` via the sync service. */
    void push(byte[] file, String remotePath, int mode) throws IOException {
        Stream s = open("sync:");
        if (s == null) throw new IOException("sync refused");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] pm = (remotePath + "," + mode).getBytes(StandardCharsets.UTF_8);
        o.write(syncHead("SEND", pm.length));
        o.write(pm);
        for (int off = 0; off < file.length; off += 65536) {
            int n = Math.min(65536, file.length - off);
            o.write(syncHead("DATA", n));
            o.write(file, off, n);
        }
        o.write(syncHead("DONE", (int) (System.currentTimeMillis() / 1000)));
        s.write(o.toByteArray());
        byte[] r = new byte[8];
        s.readFully(r);
        String id = new String(r, 0, 4, StandardCharsets.US_ASCII);
        if (!"OKAY".equals(id)) {
            int len = ByteBuffer.wrap(r, 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            byte[] msg = new byte[Math.max(0, Math.min(len, 4096))];
            try { s.readFully(msg); } catch (IOException ignored) { }
            s.close();
            throw new IOException("push failed: " + new String(msg, StandardCharsets.UTF_8));
        }
        try { s.write(syncHead("QUIT", 0)); } catch (IOException ignored) { }
        s.close();
    }

    /** `adb push` of a big file, streamed in 64 KB pieces (an APK doesn't have to fit in memory twice). */
    void push(java.io.File file, String remotePath, int mode) throws IOException {
        Stream s = open("sync:");
        if (s == null) throw new IOException("sync refused");
        byte[] pm = (remotePath + "," + mode).getBytes(StandardCharsets.UTF_8);
        s.write(syncHead("SEND", pm.length));
        s.write(pm);
        byte[] buf = new byte[65536];
        try (java.io.InputStream in = new java.io.FileInputStream(file)) {
            for (int n; (n = in.read(buf)) > 0; ) {
                s.write(syncHead("DATA", n));
                s.write(buf, 0, n);
            }
        }
        s.write(syncHead("DONE", (int) (System.currentTimeMillis() / 1000)));
        byte[] r = new byte[8];
        s.readFully(r);
        String id = new String(r, 0, 4, StandardCharsets.US_ASCII);
        if (!"OKAY".equals(id)) { s.close(); throw new IOException("push failed"); }
        try { s.write(syncHead("QUIT", 0)); } catch (IOException ignored) { }
        s.close();
    }

    private static byte[] syncHead(String id, int n) {
        ByteBuffer b = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        b.put(id.getBytes(StandardCharsets.US_ASCII)).putInt(n);
        return b.array();
    }

    @Override public void close() {
        closed = true;
        for (Stream s : streams.values()) s.close();
        try { conn.releaseInterface(intf); } catch (Exception ignored) { }
        conn.close();
    }
}
