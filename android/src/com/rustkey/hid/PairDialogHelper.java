package com.rustkey.hid;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Lightweight pairing dialog supporting QR scan intent + manual IP:PORT & 6-digit PIN fallback. */
public class PairDialogHelper {
    public static final int REQ_QR_SCAN = 204;

    public interface Callback {
        void onPaired(String host, int port, String token, String pcName);
    }

    private final Activity activity;
    private final String deviceId;
    private final Callback callback;

    public PairDialogHelper(Activity activity, String deviceId, Callback callback) {
        this.activity = activity;
        this.deviceId = deviceId;
        this.callback = callback;
    }

    public void showOptions(final String defaultHost, final int defaultPort) {
        String[] items = {
            "Scan QR Code (Kamera)",
            "Input Manual (IP:PORT + PIN 6 digit)",
            "Tempel Payload rustkey://..."
        };
        new AlertDialog.Builder(activity)
            .setTitle("Pairing PC (Wi-Fi / USB)")
            .setItems(items, (d, which) -> {
                if (which == 0) launchQrScanner(defaultHost, defaultPort);
                else if (which == 1) showManualDialog(defaultHost, defaultPort);
                else showPastePayloadDialog(defaultHost, defaultPort);
            })
            .setNegativeButton("Batal", null)
            .show();
    }

    private void launchQrScanner(String defaultHost, int defaultPort) {
        Intent scan = new Intent("com.google.zxing.client.android.SCAN");
        scan.putExtra("SCAN_MODE", "QR_CODE_MODE");
        if (scan.resolveActivity(activity.getPackageManager()) != null) {
            try {
                activity.startActivityForResult(scan, REQ_QR_SCAN);
                return;
            } catch (Exception ignored) {}
        }
        new AlertDialog.Builder(activity)
            .setTitle("Pemindai QR Tidak Tersedia")
            .setMessage("Tidak ditemukan aplikasi pemindai QR ringan di HP. Gunakan Input Manual (IP:PORT + PIN 6 digit) atau tempel payload rustkey://...")
            .setPositiveButton("Input Manual", (d, w) -> showManualDialog(defaultHost, defaultPort))
            .setNeutralButton("Tempel Payload", (d, w) -> showPastePayloadDialog(defaultHost, defaultPort))
            .setNegativeButton("Batal", null)
            .show();
    }

    public void handleQrResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_QR_SCAN) return;
        if (resultCode == Activity.RESULT_OK && data != null) {
            String raw = data.getStringExtra("SCAN_RESULT");
            if (raw != null) {
                parseAndPairPayload(raw.trim());
                return;
            }
        }
        Toast.makeText(activity, "Scan QR dibatalkan", Toast.LENGTH_SHORT).show();
    }

    private void showPastePayloadDialog(final String defaultHost, final int defaultPort) {
        final EditText input = new EditText(activity);
        input.setHint("rustkey://192.168.x.x:8765/token...");
        input.setSingleLine(true);
        new AlertDialog.Builder(activity)
            .setTitle("Tempel Payload QR")
            .setView(input)
            .setPositiveButton("Sambungkan", (d, w) -> parseAndPairPayload(input.getText().toString().trim()))
            .setNegativeButton("Input Manual", (d, w) -> showManualDialog(defaultHost, defaultPort))
            .show();
    }

    public void showManualDialog(String defaultHost, int defaultPort) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 12);

        TextView lblHost = new TextView(activity);
        lblHost.setText("IP:PORT PC (contoh: 192.168.0.182:8765)");
        lblHost.setTextColor(Color.parseColor("#64748B"));
        box.addView(lblHost);

        final EditText edHost = new EditText(activity);
        edHost.setSingleLine(true);
        String prefHost = (defaultHost != null && !defaultHost.isEmpty()) ? defaultHost : "192.168.0.182";
        edHost.setText(prefHost + ":" + (defaultPort > 0 ? defaultPort : 8765));
        box.addView(edHost);

        TextView lblPin = new TextView(activity);
        lblPin.setText("PIN 6 Digit (dari menu Pair Device di tray PC)");
        lblPin.setTextColor(Color.parseColor("#64748B"));
        lblPin.setPadding(0, 20, 0, 0);
        box.addView(lblPin);

        final EditText edPin = new EditText(activity);
        edPin.setSingleLine(true);
        edPin.setHint("123456");
        edPin.setInputType(InputType.TYPE_CLASS_NUMBER);
        edPin.setFilters(new InputFilter[] { new InputFilter.LengthFilter(6) });
        box.addView(edPin);

        new AlertDialog.Builder(activity)
            .setTitle("Pairing Manual (PIN 6 Digit)")
            .setView(box)
            .setPositiveButton("Pair & Sambung", (d, w) -> {
                String[] hp = parseHostPort(edHost.getText().toString().trim(), 8765);
                String pin = edPin.getText().toString().trim();
                if (hp == null || pin.length() != 6) {
                    Toast.makeText(activity, "Format IP:PORT atau PIN 6 digit tidak valid", Toast.LENGTH_LONG).show();
                    return;
                }
                executePair(hp[0], Integer.parseInt(hp[1]), pin, null);
            })
            .setNegativeButton("Batal", null)
            .show();
    }

    private void parseAndPairPayload(String raw) {
        if (!raw.startsWith("rustkey://")) {
            Toast.makeText(activity, "Payload harus berawalan rustkey://", Toast.LENGTH_LONG).show();
            return;
        }
        String rest = raw.substring("rustkey://".length());
        int slash = rest.indexOf('/');
        if (slash <= 0 || slash >= rest.length() - 1) {
            Toast.makeText(activity, "Format QR tidak lengkap", Toast.LENGTH_LONG).show();
            return;
        }
        String[] hp = parseHostPort(rest.substring(0, slash), 8765);
        String qrToken = rest.substring(slash + 1).trim();
        if (hp == null || qrToken.isEmpty()) {
            Toast.makeText(activity, "Alamat IP/token QR tidak valid", Toast.LENGTH_LONG).show();
            return;
        }
        executePair(hp[0], Integer.parseInt(hp[1]), null, qrToken);
    }

    private static String[] parseHostPort(String s, int fallbackPort) {
        if (s == null || s.isEmpty()) return null;
        int colon = s.lastIndexOf(':');
        if (colon > 0 && colon < s.length() - 1) {
            String host = s.substring(0, colon).trim();
            String portStr = s.substring(colon + 1).trim();
            try {
                int p = Integer.parseInt(portStr);
                if (!host.isEmpty() && p > 0 && p <= 65535) {
                    return new String[] { host, String.valueOf(p) };
                }
            } catch (NumberFormatException ignored) {}
            return null;
        }
        return new String[] { s, String.valueOf(fallbackPort) };
    }

    private void executePair(final String host, final int port, final String pin, final String qrToken) {
        final String devName = (Build.MODEL != null && !Build.MODEL.isEmpty()) ? Build.MODEL : "Android";
        Toast.makeText(activity, "Menghubungi " + host + ":" + port + "...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final WebSocketTransport.PairResult res = WebSocketTransport.pair(host, port, pin, qrToken, deviceId, devName);
            activity.runOnUiThread(() -> {
                if (res.ok) {
                    Toast.makeText(activity, "Berhasil paired dengan " + res.pcName, Toast.LENGTH_SHORT).show();
                    if (callback != null) callback.onPaired(host, port, res.token, res.pcName);
                } else {
                    Toast.makeText(activity, "Pairing gagal: " + (res.error != null ? res.error : "Error"), Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }
}
