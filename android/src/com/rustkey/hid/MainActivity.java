package com.rustkey.hid;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothDevice;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.UUID;

public class MainActivity extends Activity {
    private static final String PREF = "rustkey_pref";
    private static final String KEY_LAST_ADDR = "last_addr";
    private static final String KEY_LAST_MODE = "last_mode";
    private static final String KEY_DEVICE_ID = "device_id";
    private static final String KEY_WIFI_HOST = "wifi_host";
    private static final String KEY_WIFI_PORT = "wifi_port";
    private static final String KEY_WIFI_TOKEN = "wifi_token";
    private static final String KEY_WIFI_PC = "wifi_pc_name";
    private static final int DEFAULT_PORT = 8765;

    private BluetoothHidTransport btTransport;
    private WebSocketTransport wifiTransport;
    private WebSocketTransport usbTransport;
    private TransportRouter router;
    private PairDialogHelper pairHelper;

    private KeyboardView kbView;
    private TextView statusTxt;
    private View dotView;
    private Button pillBt;
    private Button pillWifi;
    private Button pillUsb;
    private Button btnAction;

    private String deviceId;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        SharedPreferences sp = getSharedPreferences(PREF, MODE_PRIVATE);
        deviceId = sp.getString(KEY_DEVICE_ID, null);
        if (deviceId == null || deviceId.isEmpty()) {
            deviceId = UUID.randomUUID().toString();
            sp.edit().putString(KEY_DEVICE_ID, deviceId).apply();
        }

        btTransport = new BluetoothHidTransport(this, new ModeListener(this, TransportRouter.MODE_BT));
        wifiTransport = new WebSocketTransport("WI-FI", new ModeListener(this, TransportRouter.MODE_WIFI));
        usbTransport = new WebSocketTransport("USB", new ModeListener(this, TransportRouter.MODE_USB));
        router = new TransportRouter(btTransport);

        pairHelper = new PairDialogHelper(this, deviceId, (host, port, token, pcName) -> {
            SharedPreferences.Editor ed = getSharedPreferences(PREF, MODE_PRIVATE).edit();
            if (!"127.0.0.1".equals(host)) {
                ed.putString(KEY_WIFI_HOST, host);
                ed.putInt(KEY_WIFI_PORT, port);
            }
            ed.putString(KEY_WIFI_TOKEN, token);
            ed.putString(KEY_WIFI_PC, pcName);
            ed.apply();

            int cur = router.getMode();
            if (cur == TransportRouter.MODE_USB) {
                usbTransport.connectTo("127.0.0.1", port, token, deviceId, pcName);
            } else {
                switchMode(TransportRouter.MODE_WIFI, false);
            }
        });

        buildUi();
        applyImmersive();

        String savedMode = sp.getString(KEY_LAST_MODE, "BT");
        switchMode(TransportRouter.parseMode(savedMode), false);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B0D14"));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(20, 6, 16, 6);
        bar.setBackgroundColor(Color.parseColor("#111522"));

        dotView = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(Color.parseColor("#EF4444"));
        dotView.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(18, 18);
        dotLp.rightMargin = 14;
        bar.addView(dotView, dotLp);

        statusTxt = new TextView(this);
        statusTxt.setText("Menyiapkan...");
        statusTxt.setTextColor(Color.parseColor("#CBD5E1"));
        statusTxt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        statusTxt.setSingleLine(true);
        bar.addView(statusTxt, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Compact pill switcher: [ BT ] • [ WI-FI ] • [ USB ]
        LinearLayout pillGroup = new LinearLayout(this);
        pillGroup.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable pgBg = new GradientDrawable();
        pgBg.setColor(Color.parseColor("#171C2B"));
        pgBg.setCornerRadius(16f);
        pgBg.setStroke(2, Color.parseColor("#2A3148"));
        pillGroup.setBackground(pgBg);
        pillGroup.setPadding(4, 3, 4, 3);

        pillBt = makePillBtn("BT");
        pillBt.setOnClickListener(v -> switchMode(TransportRouter.MODE_BT, true));
        pillWifi = makePillBtn("WI-FI");
        pillWifi.setOnClickListener(v -> switchMode(TransportRouter.MODE_WIFI, true));
        pillUsb = makePillBtn("USB");
        pillUsb.setOnClickListener(v -> switchMode(TransportRouter.MODE_USB, true));

        pillGroup.addView(pillBt);
        pillGroup.addView(makeSep());
        pillGroup.addView(pillWifi);
        pillGroup.addView(makeSep());
        pillGroup.addView(pillUsb);

        LinearLayout.LayoutParams pgLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pgLp.rightMargin = 12;
        bar.addView(pillGroup, pgLp);

        Button btnReset = makeBarBtn("Reset");
        btnReset.setOnClickListener(v -> kbView.resetState());
        bar.addView(btnReset);

        btnAction = makeBarBtn("Pilih PC");
        btnAction.setOnClickListener(v -> onActionClicked());
        bar.addView(btnAction);

        root.addView(bar, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        kbView = new KeyboardView(this, router);
        root.addView(kbView, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
    }

    private TextView makeSep() {
        TextView tv = new TextView(this);
        tv.setText("•");
        tv.setTextColor(Color.parseColor("#475569"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        tv.setPadding(2, 0, 2, 0);
        tv.setGravity(Gravity.CENTER);
        return tv;
    }

    private Button makePillBtn(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(18, 4, 18, 4);
        b.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private Button makeBarBtn(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor("#E2E8F0"));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#1E293B"));
        bg.setCornerRadius(10f);
        b.setBackground(bg);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(22, 6, 22, 6);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = 10;
        b.setLayoutParams(lp);
        return b;
    }

    private void updatePillStyles(int mode) {
        stylePill(pillBt, mode == TransportRouter.MODE_BT);
        stylePill(pillWifi, mode == TransportRouter.MODE_WIFI);
        stylePill(pillUsb, mode == TransportRouter.MODE_USB);
        btnAction.setText(mode == TransportRouter.MODE_BT ? "Pilih PC" : "Pair");
    }

    private void stylePill(Button b, boolean active) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(12f);
        bg.setColor(active ? Color.parseColor("#2563EB") : Color.TRANSPARENT);
        b.setBackground(bg);
        b.setTextColor(active ? Color.WHITE : Color.parseColor("#94A3B8"));
    }

    private void switchMode(int mode, boolean promptIfUnpaired) {
        if (kbView != null) kbView.resetState();
        getSharedPreferences(PREF, MODE_PRIVATE).edit()
            .putString(KEY_LAST_MODE, TransportRouter.modeName(mode)).apply();
        updatePillStyles(mode);

        SharedPreferences sp = getSharedPreferences(PREF, MODE_PRIVATE);
        if (mode == TransportRouter.MODE_BT) {
            wifiTransport.stop();
            usbTransport.stop();
            router.setActive(TransportRouter.MODE_BT, btTransport);
            ensureBtPermissionsAndStart();
        } else if (mode == TransportRouter.MODE_WIFI) {
            usbTransport.stop();
            router.setActive(TransportRouter.MODE_WIFI, wifiTransport);
            String host = sp.getString(KEY_WIFI_HOST, null);
            int port = sp.getInt(KEY_WIFI_PORT, DEFAULT_PORT);
            String token = sp.getString(KEY_WIFI_TOKEN, null);
            String pc = sp.getString(KEY_WIFI_PC, host);
            if (host != null && !host.isEmpty() && token != null && !token.isEmpty()) {
                wifiTransport.connectTo(host, port, token, deviceId, pc);
            } else {
                applyStatus(false, "WI-FI belum pairing • Ketuk 'Pair'");
                if (promptIfUnpaired) pairHelper.showOptions("192.168.0.182", port);
            }
        } else {
            wifiTransport.stop();
            router.setActive(TransportRouter.MODE_USB, usbTransport);
            int port = sp.getInt(KEY_WIFI_PORT, DEFAULT_PORT);
            String token = sp.getString(KEY_WIFI_TOKEN, null);
            String pc = sp.getString(KEY_WIFI_PC, "USB PC");
            if (token != null && !token.isEmpty()) {
                usbTransport.connectTo("127.0.0.1", port, token, deviceId, pc);
            } else {
                applyStatus(false, "USB belum pairing • Ketuk 'Pair'");
                if (promptIfUnpaired) pairHelper.showOptions("127.0.0.1", port);
            }
        }
    }

    private void onActionClicked() {
        int mode = router.getMode();
        if (mode == TransportRouter.MODE_BT) {
            showDevicePicker();
        } else {
            SharedPreferences sp = getSharedPreferences(PREF, MODE_PRIVATE);
            int port = sp.getInt(KEY_WIFI_PORT, DEFAULT_PORT);
            String defHost = (mode == TransportRouter.MODE_USB)
                ? "127.0.0.1"
                : sp.getString(KEY_WIFI_HOST, "192.168.0.182");
            pairHelper.showOptions(defHost, port);
        }
    }

    private void ensureBtPermissionsAndStart() {
        if (Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN
            }, 101);
            return;
        }
        SharedPreferences sp = getSharedPreferences(PREF, MODE_PRIVATE);
        btTransport.start(sp.getString(KEY_LAST_ADDR, null));
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (router.getMode() == TransportRouter.MODE_BT) {
            SharedPreferences sp = getSharedPreferences(PREF, MODE_PRIVATE);
            btTransport.start(sp.getString(KEY_LAST_ADDR, null));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        pairHelper.handleQrResult(requestCode, resultCode, data);
    }

    private void showDevicePicker() {
        List<BluetoothDevice> list = btTransport.getBondedDevices();
        if (list.isEmpty()) {
            new AlertDialog.Builder(this)
                .setTitle("Belum Ada Perangkat Paired")
                .setMessage("Pasangkan dulu PC Windows di Pengaturan Bluetooth HP, lalu buka kembali 'Pilih PC'.")
                .setPositiveButton("OK", null)
                .show();
            return;
        }
        String[] labels = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            String name;
            try { name = list.get(i).getName(); } catch (SecurityException e) { name = null; }
            labels[i] = (name != null && !name.isEmpty() ? name : "Device") + " (" + list.get(i).getAddress() + ")";
        }
        new AlertDialog.Builder(this)
            .setTitle("Pilih PC untuk Dikontrol")
            .setItems(labels, (d, which) -> {
                BluetoothDevice chosen = list.get(which);
                getSharedPreferences(PREF, MODE_PRIVATE).edit().putString(KEY_LAST_ADDR, chosen.getAddress()).apply();
                btTransport.connect(chosen);
            })
            .setNegativeButton("Batal", null)
            .show();
    }

    void handleModeState(int srcMode, boolean connected, String detail) {
        if (router.getMode() != srcMode) return;
        applyStatus(connected, detail);
    }

    private void applyStatus(boolean connected, String detail) {
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(Color.parseColor(connected ? "#22C55E" : "#F59E0B"));
        dotView.setBackground(dotBg);
        statusTxt.setText(detail);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyImmersive();
    }

    private void applyImmersive() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        );
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null) {
            if (intent.hasExtra("mode")) {
                switchMode(TransportRouter.parseMode(intent.getStringExtra("mode")), false);
            }
            if (intent.hasExtra("test_text")) {
                String txt = intent.getStringExtra("test_text");
                if (txt != null && router.isConnected()) {
                    router.typeAscii(txt);
                }
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyImmersive();
        int cur = router.getMode();
        if (cur == TransportRouter.MODE_BT) {
            if (Build.VERSION.SDK_INT < 31 ||
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
                SharedPreferences sp = getSharedPreferences(PREF, MODE_PRIVATE);
                btTransport.ensureReady(sp.getString(KEY_LAST_ADDR, null));
            }
        } else if (cur == TransportRouter.MODE_WIFI) {
            wifiTransport.ensureConnected();
        } else {
            usbTransport.ensureConnected();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        wifiTransport.stop();
        usbTransport.stop();
        btTransport.stop();
    }

    private static final class ModeListener implements InputTransport.Listener {
        private final MainActivity owner;
        private final int mode;
        ModeListener(MainActivity owner, int mode) {
            this.owner = owner;
            this.mode = mode;
        }
        @Override
        public void onStateChanged(boolean connected, String deviceName, String detail) {
            owner.handleModeState(mode, connected, detail);
        }
    }
}
