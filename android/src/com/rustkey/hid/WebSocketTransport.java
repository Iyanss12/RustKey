package com.rustkey.hid;

import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure Java RFC 6455 WebSocket InputTransport for Wi-Fi and USB (adb reverse) modes.
 * Zero external dependencies.
 */
public class WebSocketTransport implements InputTransport {
    public static final class PairResult {
        public final boolean ok;
        public final String token;
        public final String pcName;
        public final String error;

        PairResult(boolean ok, String token, String pcName, String error) {
            this.ok = ok;
            this.token = token;
            this.pcName = pcName;
            this.error = error;
        }
    }

    private static final Map<Integer, String> USAGE_MAP = new HashMap<>();
    static {
        for (int i = 0; i < 26; i++) {
            USAGE_MAP.put(0x04 + i, String.valueOf((char) ('A' + i)));
        }
        String[] digits = { "1", "2", "3", "4", "5", "6", "7", "8", "9", "0" };
        for (int i = 0; i < digits.length; i++) USAGE_MAP.put(0x1E + i, digits[i]);
        USAGE_MAP.put(0x28, "ENTER");
        USAGE_MAP.put(0x29, "ESC");
        USAGE_MAP.put(0x2A, "BKSP");
        USAGE_MAP.put(0x2B, "TAB");
        USAGE_MAP.put(0x2C, "SPACE");
        USAGE_MAP.put(0x2D, "MINUS");
        USAGE_MAP.put(0x2E, "EQUAL");
        USAGE_MAP.put(0x2F, "LBRACKET");
        USAGE_MAP.put(0x30, "RBRACKET");
        USAGE_MAP.put(0x31, "BSLASH");
        USAGE_MAP.put(0x33, "SEMI");
        USAGE_MAP.put(0x34, "QUOTE");
        USAGE_MAP.put(0x35, "GRAVE");
        USAGE_MAP.put(0x36, "COMMA");
        USAGE_MAP.put(0x37, "DOT");
        USAGE_MAP.put(0x38, "SLASH");
        USAGE_MAP.put(0x39, "CAPS");
        for (int i = 0; i < 12; i++) USAGE_MAP.put(0x3A + i, "F" + (i + 1));
        USAGE_MAP.put(0x46, "PRTSC");
        USAGE_MAP.put(0x49, "INS");
        USAGE_MAP.put(0x4A, "HOME");
        USAGE_MAP.put(0x4B, "PGUP");
        USAGE_MAP.put(0x4C, "DEL");
        USAGE_MAP.put(0x4D, "END");
        USAGE_MAP.put(0x4E, "PGDN");
        USAGE_MAP.put(0x4F, "RIGHT");
        USAGE_MAP.put(0x50, "LEFT");
        USAGE_MAP.put(0x51, "DOWN");
        USAGE_MAP.put(0x52, "UP");
    }

    private final String modeLabel;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final SecureRandom rng = new SecureRandom();
    private final LinkedBlockingQueue<String> outQueue = new LinkedBlockingQueue<>();

    private volatile boolean running = false;
    private volatile boolean connected = false;
    private volatile boolean authRejected = false;
    private volatile int sessionGen = 0;

    private String host = "127.0.0.1";
    private int port = 8765;
    private String token = "";
    private String deviceId = "";
    private String pcLabel = "";

    private Socket socket;
    private OutputStream rawOut;
    private final Object writeLock = new Object();

    public WebSocketTransport(String modeLabel, Listener listener) {
        this.modeLabel = modeLabel;
        this.listener = listener;
    }

    public synchronized void connectTo(String host, int port, String token, String deviceId, String pcLabel) {
        stopInternal(false);
        this.host = host;
        this.port = port;
        this.token = token != null ? token : "";
        this.deviceId = deviceId != null ? deviceId : "";
        this.pcLabel = (pcLabel != null && !pcLabel.isEmpty()) ? pcLabel : (host + ":" + port);
        this.authRejected = false;
        this.running = true;
        final int myGen = ++sessionGen;

        if (this.token.isEmpty()) {
            this.running = false;
            notifyState(false, "", modeLabel + " belum pairing • Ketuk 'Pair'");
            return;
        }
        new Thread(new LoopTask(this, myGen)).start();
    }

    public synchronized void ensureConnected() {
        if (connected || running) return;
        if (token != null && !token.isEmpty() && !authRejected) {
            connectTo(host, port, token, deviceId, pcLabel);
        }
    }

    public synchronized void stop() {
        stopInternal(true);
    }

    private void stopInternal(boolean clearNotify) {
        running = false;
        connected = false;
        sessionGen++;
        outQueue.clear();
        closeSocket();
        if (clearNotify) {
            // Do not overwrite UI if another transport takes over immediately
        }
    }

    private void closeSocket() {
        Socket s = socket;
        socket = null;
        rawOut = null;
        if (s != null) {
            try { s.close(); } catch (Exception ignored) {}
        }
    }

    private void notifyState(boolean conn, String name, String detail) {
        mainHandler.post(() -> {
            if (listener != null) listener.onStateChanged(conn, name, detail);
        });
    }

    void runLoop(int myGen) {
        while (running && myGen == sessionGen) {
            notifyState(false, pcLabel, "Menyambungkan " + modeLabel + " (" + host + ":" + port + ")...");
            Socket s = null;
            try {
                s = new Socket();
                s.setTcpNoDelay(true);
                s.connect(new InetSocketAddress(host, port), 3000);
                s.setSoTimeout(5000);

                byte[] keyBytes = new byte[16];
                rng.nextBytes(keyBytes);
                String wsKey = Base64.encodeToString(keyBytes, Base64.NO_WRAP);
                String qTok = URLEncoder.encode(token, "UTF-8");
                String qDev = URLEncoder.encode(deviceId, "UTF-8");
                String req = "GET /ws?token=" + qTok + "&device_id=" + qDev + " HTTP/1.1\r\n"
                    + "Host: " + host + ":" + port + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + wsKey + "\r\n"
                    + "Sec-WebSocket-Version: 13\r\n\r\n";

                OutputStream out = s.getOutputStream();
                InputStream in = s.getInputStream();
                out.write(req.getBytes(StandardCharsets.UTF_8));
                out.flush();

                String header = readHttpHeader(in);
                if (header.startsWith("HTTP/1.1 403") || header.startsWith("HTTP/1.0 403")) {
                    authRejected = true;
                    running = false;
                    notifyState(false, "", modeLabel + " ditolak • Ketuk 'Pair' ulang");
                    return;
                }
                if (!header.contains(" 101 ")) {
                    throw new RuntimeException("Handshake gagal");
                }

                s.setSoTimeout(0);
                synchronized (this) {
                    if (!running || myGen != sessionGen) {
                        try { s.close(); } catch (Exception ignored) {}
                        return;
                    }
                    this.socket = s;
                    this.rawOut = out;
                    this.connected = true;
                }
                outQueue.clear();
                Thread writer = new Thread(new WriterTask(this, myGen));
                writer.start();

                notifyState(true, pcLabel, modeLabel + " • " + pcLabel);
                readFrames(in, myGen);
            } catch (Exception ignored) {
                // Retry below while running
            } finally {
                if (myGen == sessionGen) {
                    connected = false;
                    closeSocket();
                    outQueue.offer("__STOP__");
                } else if (s != null) {
                    try { s.close(); } catch (Exception ignored) {}
                }
            }

            if (running && myGen == sessionGen && !authRejected) {
                notifyState(false, "", modeLabel + " terputus • Menyambung ulang...");
                try { Thread.sleep(2000); } catch (InterruptedException ignored) {}
            }
        }
    }

    void runWriter(int myGen) {
        while (running && connected && myGen == sessionGen) {
            try {
                String msg = outQueue.take();
                if ("__STOP__".equals(msg)) break;
                sendFrame(0x1, msg.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                break;
            }
        }
    }

    private void readFrames(InputStream in, int myGen) throws Exception {
        while (running && myGen == sessionGen) {
            int b0 = in.read();
            if (b0 < 0) break;
            int b1 = in.read();
            if (b1 < 0) break;
            int op = b0 & 0x0F;
            boolean masked = (b1 & 0x80) != 0;
            int len = b1 & 0x7F;
            if (len == 126) {
                int h = in.read(), l = in.read();
                if (h < 0 || l < 0) break;
                len = (h << 8) | l;
            } else if (len == 127) {
                break;
            }
            byte[] mask = new byte[4];
            if (masked) readFully(in, mask, 4);
            byte[] payload = new byte[len];
            if (len > 0) readFully(in, payload, len);
            if (op == 8) break;
            if (op == 9) sendFrame(0xA, new byte[0]); // Pong
        }
    }

    private void sendFrame(int opcode, byte[] payload) throws Exception {
        synchronized (writeLock) {
            OutputStream out = rawOut;
            if (out == null) return;
            ByteArrayOutputStream frame = new ByteArrayOutputStream(payload.length + 10);
            frame.write(0x80 | (opcode & 0x0F));
            if (payload.length < 126) {
                frame.write(0x80 | payload.length);
            } else {
                frame.write(0x80 | 126);
                frame.write((payload.length >> 8) & 0xFF);
                frame.write(payload.length & 0xFF);
            }
            byte[] mask = new byte[4];
            rng.nextBytes(mask);
            frame.write(mask);
            for (int i = 0; i < payload.length; i++) {
                frame.write(payload[i] ^ mask[i & 3]);
            }
            out.write(frame.toByteArray());
            out.flush();
        }
    }

    private static String readHttpHeader(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(256);
        int state = 0;
        while (buf.size() < 4096) {
            int c = in.read();
            if (c < 0) throw new EOFException("EOF header");
            buf.write(c);
            if ((state == 0 && c == '\r') || (state == 2 && c == '\r')) state++;
            else if ((state == 1 && c == '\n') || (state == 3 && c == '\n')) {
                state++;
                if (state == 4) break;
            } else {
                state = 0;
            }
        }
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void readFully(InputStream in, byte[] dst, int count) throws Exception {
        int off = 0;
        while (off < count) {
            int r = in.read(dst, off, count - off);
            if (r <= 0) throw new EOFException();
            off += r;
        }
    }

    private void enqueue(String msg) {
        if (!connected || msg == null) return;
        outQueue.offer(msg);
    }

    private static String modToKey(int bit) {
        switch (bit) {
            case HidKeyboard.MOD_LCTRL:  return "LCTRL";
            case HidKeyboard.MOD_LSHIFT: return "LSHIFT";
            case HidKeyboard.MOD_LALT:   return "LALT";
            case HidKeyboard.MOD_LGUI:   return "LWIN";
            case HidKeyboard.MOD_RCTRL:  return "RCTRL";
            case HidKeyboard.MOD_RSHIFT: return "RSHIFT";
            case HidKeyboard.MOD_RALT:   return "RALT";
            default: return null;
        }
    }

    @Override
    public void setModifier(int bit, boolean down) {
        String k = modToKey(bit);
        if (k != null) enqueue((down ? "D:" : "U:") + k);
    }

    @Override
    public void keyDown(int usage) {
        String k = USAGE_MAP.get(usage);
        if (k != null) enqueue("D:" + k);
    }

    @Override
    public void keyUp(int usage) {
        String k = USAGE_MAP.get(usage);
        if (k != null) enqueue("U:" + k);
    }

    @Override
    public void releaseAll() {
        enqueue("REL");
    }

    @Override
    public boolean isConnected() {
        return connected;
    }

    @Override
    public void typeAscii(final String text) {
        if (text == null || text.isEmpty() || !connected) return;
        new Thread(() -> {
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                int usage = 0;
                boolean shift = false;
                if (c >= 'a' && c <= 'z') usage = 0x04 + (c - 'a');
                else if (c >= 'A' && c <= 'Z') { usage = 0x04 + (c - 'A'); shift = true; }
                else if (c == ' ') usage = 0x2C;
                else if (c == '\n') usage = 0x28;
                if (usage != 0) {
                    if (shift) setModifier(HidKeyboard.MOD_LSHIFT, true);
                    keyDown(usage);
                    try { Thread.sleep(20); } catch (InterruptedException ignored) {}
                    keyUp(usage);
                    if (shift) setModifier(HidKeyboard.MOD_LSHIFT, false);
                    try { Thread.sleep(20); } catch (InterruptedException ignored) {}
                }
            }
        }).start();
    }

    /** Calls PC Tray Server HTTP /pair endpoint with either PIN or master QR token. */
    public static PairResult pair(String host, int port, String pin, String qrToken, String deviceId, String deviceName) {
        HttpURLConnection conn = null;
        try {
            StringBuilder qs = new StringBuilder();
            qs.append("device_id=").append(URLEncoder.encode(deviceId, "UTF-8"));
            qs.append("&name=").append(URLEncoder.encode(deviceName, "UTF-8"));
            if (pin != null && !pin.trim().isEmpty()) {
                qs.append("&pin=").append(URLEncoder.encode(pin.trim(), "UTF-8"));
            }
            if (qrToken != null && !qrToken.trim().isEmpty()) {
                qs.append("&token=").append(URLEncoder.encode(qrToken.trim(), "UTF-8"));
            }
            URL url = new URL("http://" + host + ":" + port + "/pair?" + qs);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);
            conn.setRequestMethod("GET");

            int code = conn.getResponseCode();
            InputStream is = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            String body = readAll(is);
            if (code == 200 && body.contains("\"ok\":true")) {
                String tok = extractJson(body, "token");
                String pc = extractJson(body, "pc_name");
                if (tok != null && !tok.isEmpty()) {
                    return new PairResult(true, tok, pc != null && !pc.isEmpty() ? pc : host, null);
                }
            }
            String err = extractJson(body, "error");
            return new PairResult(false, null, null, err != null ? err : ("HTTP " + code));
        } catch (Exception e) {
            return new PairResult(false, null, null, e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream is) throws Exception {
        if (is == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream(256);
        byte[] buf = new byte[512];
        int r;
        while ((r = is.read(buf)) > 0) out.write(buf, 0, r);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String extractJson(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }

    private static final class LoopTask implements Runnable {
        private final WebSocketTransport owner;
        private final int gen;
        LoopTask(WebSocketTransport owner, int gen) { this.owner = owner; this.gen = gen; }
        @Override public void run() { owner.runLoop(gen); }
    }

    private static final class WriterTask implements Runnable {
        private final WebSocketTransport owner;
        private final int gen;
        WriterTask(WebSocketTransport owner, int gen) { this.owner = owner; this.gen = gen; }
        @Override public void run() { owner.runWriter(gen); }
    }
}
