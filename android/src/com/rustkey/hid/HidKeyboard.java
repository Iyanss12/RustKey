package com.rustkey.hid;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;

/** Native Android Bluetooth HID Keyboard engine (zero PC software required). */
public class HidKeyboard implements BluetoothProfile.ServiceListener {
    public interface Listener {
        void onStateChanged(boolean connected, String deviceName, String detail);
    }

    // Standard 8-byte USB Boot Keyboard HID Report Descriptor (Report ID 1)
    private static final byte[] DESCRIPTOR = new byte[] {
        (byte) 0x05, (byte) 0x01,       // Usage Page (Generic Desktop)
        (byte) 0x09, (byte) 0x06,       // Usage (Keyboard)
        (byte) 0xA1, (byte) 0x01,       // Collection (Application)
        (byte) 0x85, (byte) 0x01,       //   Report ID (1)
        (byte) 0x05, (byte) 0x07,       //   Usage Page (Keyboard/Keypad)
        (byte) 0x19, (byte) 0xE0,       //   Usage Minimum (Left Control)
        (byte) 0x29, (byte) 0xE7,       //   Usage Maximum (Right GUI)
        (byte) 0x15, (byte) 0x00,       //   Logical Minimum (0)
        (byte) 0x25, (byte) 0x01,       //   Logical Maximum (1)
        (byte) 0x75, (byte) 0x01,       //   Report Size (1)
        (byte) 0x95, (byte) 0x08,       //   Report Count (8)
        (byte) 0x81, (byte) 0x02,       //   Input (Data, Variable, Absolute) - Modifier byte
        (byte) 0x95, (byte) 0x01,       //   Report Count (1)
        (byte) 0x75, (byte) 0x08,       //   Report Size (8)
        (byte) 0x81, (byte) 0x01,       //   Input (Constant) - Reserved byte
        (byte) 0x95, (byte) 0x06,       //   Report Count (6)
        (byte) 0x75, (byte) 0x08,       //   Report Size (8)
        (byte) 0x15, (byte) 0x00,       //   Logical Minimum (0)
        (byte) 0x25, (byte) 0x65,       //   Logical Maximum (101)
        (byte) 0x05, (byte) 0x07,       //   Usage Page (Keyboard/Keypad)
        (byte) 0x19, (byte) 0x00,       //   Usage Minimum (0)
        (byte) 0x29, (byte) 0x65,       //   Usage Maximum (101)
        (byte) 0x81, (byte) 0x00,       //   Input (Data, Array) - 6 keycodes
        (byte) 0xC0                     // End Collection
    };

    public static final int MOD_LCTRL  = 0x01;
    public static final int MOD_LSHIFT = 0x02;
    public static final int MOD_LALT   = 0x04;
    public static final int MOD_LGUI   = 0x08;
    public static final int MOD_RCTRL  = 0x10;
    public static final int MOD_RSHIFT = 0x20;
    public static final int MOD_RALT   = 0x40;

    private final Context ctx;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final BluetoothAdapter adapter;
    private BluetoothHidDevice hid;
    private BluetoothDevice host;
    private boolean registered = false;
    private boolean registering = false;
    private boolean bindingProxy = false;
    private boolean connected = false;
    private String pendingAddress = null;

    private int modMask = 0;
    private final LinkedHashSet<Byte> pressedKeys = new LinkedHashSet<>();

    public HidKeyboard(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
        this.adapter = BluetoothAdapter.getDefaultAdapter();
    }

    public void start(String autoConnectAddress) {
        if (autoConnectAddress != null) this.pendingAddress = autoConnectAddress;
        if (adapter == null || !adapter.isEnabled()) {
            notifyState(false, "", "Bluetooth HP belum aktif");
            return;
        }
        if (hid != null) {
            if (!registered && !registering) {
                registerHidApp(true);
            } else if (registered && !connected && this.pendingAddress != null) {
                connectByAddress(this.pendingAddress);
            }
            return;
        }
        if (bindingProxy) return;
        bindingProxy = true;
        notifyState(false, "", "Menyiapkan Bluetooth HID...");
        adapter.getProfileProxy(ctx, this, BluetoothProfile.HID_DEVICE);
    }

    private void connectByAddress(String addr) {
        if (addr == null) return;
        for (BluetoothDevice d : getBondedDevices()) {
            if (addr.equalsIgnoreCase(d.getAddress())) {
                connect(d);
                return;
            }
        }
    }

    public void ensureReady(String lastAddress) {
        if (lastAddress != null && pendingAddress == null) pendingAddress = lastAddress;
        if (adapter == null || !adapter.isEnabled()) {
            notifyState(false, "", "Bluetooth HP belum aktif");
            return;
        }
        if (hid == null) {
            start(pendingAddress);
        } else if (!registered && !registering) {
            registerHidApp(true);
        } else if (registered && !connected && pendingAddress != null) {
            connectByAddress(pendingAddress);
        }
    }

    private void registerHidApp(boolean allowRetry) {
        if (hid == null || registered || registering) return;
        registering = true;
        notifyState(false, "", "Mendaftarkan Bluetooth HID...");
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
            "RustKey 60%", "Wireless 60% Keyboard", "RustKey",
            BluetoothHidDevice.SUBCLASS1_KEYBOARD, DESCRIPTOR
        );
        try {
            boolean ok = hid.registerApp(sdp, null, null, Executors.newSingleThreadExecutor(), hidCallback);
            if (!ok) {
                registering = false;
                if (allowRetry) {
                    try { hid.unregisterApp(); } catch (Exception ignored) {}
                    mainHandler.postDelayed(() -> registerHidApp(false), 450);
                } else {
                    notifyState(false, "", "HID sibuk (coba matikan-nyalakan Bluetooth HP)");
                }
            }
        } catch (SecurityException e) {
            registering = false;
            notifyState(false, "", "Izin Bluetooth belum diberikan");
        }
    }

    public void stop() {
        releaseAll();
        try {
            if (hid != null) {
                if (host != null) hid.disconnect(host);
                if (registered) hid.unregisterApp();
                if (adapter != null) adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid);
            }
        } catch (SecurityException ignored) {}
        hid = null;
        host = null;
        registered = false;
        registering = false;
        bindingProxy = false;
        connected = false;
    }

    public List<BluetoothDevice> getBondedDevices() {
        List<BluetoothDevice> list = new ArrayList<>();
        if (adapter == null) return list;
        try {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            if (bonded != null) list.addAll(bonded);
        } catch (SecurityException ignored) {}
        return list;
    }

    public void connect(BluetoothDevice dev) {
        if (dev == null) return;
        pendingAddress = dev.getAddress();
        if (hid == null || !registered) {
            ensureReady(pendingAddress);
            return;
        }
        try {
            if (host != null && !host.getAddress().equals(dev.getAddress())) {
                hid.disconnect(host);
            }
            host = dev;
            hid.connect(dev);
            notifyState(false, safeName(dev), "Menyambungkan ke " + safeName(dev) + "...");
        } catch (SecurityException e) {
            notifyState(false, "", "Izin Bluetooth ditolak");
        }
    }

    public synchronized void setModifier(int bit, boolean down) {
        if (down) modMask |= bit;
        else modMask &= ~bit;
        sendReport();
    }

    public synchronized void keyDown(int usage) {
        if (usage <= 0) return;
        pressedKeys.add((byte) usage);
        sendReport();
    }

    public synchronized void keyUp(int usage) {
        if (usage <= 0) return;
        pressedKeys.remove((byte) usage);
        sendReport();
    }

    public synchronized void releaseAll() {
        modMask = 0;
        pressedKeys.clear();
        sendReport();
    }

    public boolean isConnected() {
        return connected && hid != null && host != null;
    }

    /** Sends a short ASCII string over the active Bluetooth HID connection (for testing / quick macros). */
    public void typeAscii(final String text) {
        if (text == null || text.isEmpty()) return;
        new Thread(() -> {
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                int usage = 0;
                int mod = 0;
                if (c >= 'a' && c <= 'z') {
                    usage = 0x04 + (c - 'a');
                } else if (c >= 'A' && c <= 'Z') {
                    usage = 0x04 + (c - 'A');
                    mod = MOD_LSHIFT;
                } else if (c == ' ') {
                    usage = 0x2C;
                } else if (c == '\n') {
                    usage = 0x28;
                }
                if (usage != 0) {
                    if (mod != 0) setModifier(mod, true);
                    keyDown(usage);
                    try { Thread.sleep(28); } catch (InterruptedException ignored) {}
                    keyUp(usage);
                    if (mod != 0) setModifier(mod, false);
                    try { Thread.sleep(28); } catch (InterruptedException ignored) {}
                }
            }
        }).start();
    }

    private void sendReport() {
        if (hid == null || host == null || !connected) return;
        byte[] report = new byte[8];
        report[0] = (byte) (modMask & 0xFF);
        report[1] = 0;
        int idx = 2;
        for (Byte k : pressedKeys) {
            if (idx >= 8) break;
            report[idx++] = k;
        }
        try {
            hid.sendReport(host, 1, report);
        } catch (SecurityException ignored) {}
    }

    private String safeName(BluetoothDevice d) {
        if (d == null) return "";
        try {
            String n = d.getName();
            return (n != null && !n.isEmpty()) ? n : d.getAddress();
        } catch (SecurityException e) {
            return d.getAddress();
        }
    }

    private void notifyState(boolean conn, String name, String detail) {
        mainHandler.post(() -> listener.onStateChanged(conn, name, detail));
    }

    private final HidCb hidCallback = new HidCb(this);

    @Override
    public void onServiceConnected(int profile, BluetoothProfile proxy) {
        if (profile != BluetoothProfile.HID_DEVICE) return;
        bindingProxy = false;
        hid = (BluetoothHidDevice) proxy;
        registerHidApp(true);
    }

    @Override
    public void onServiceDisconnected(int profile) {
        bindingProxy = false;
        hid = null;
        registered = false;
        registering = false;
        bindingProxy = false;
        connected = false;
        notifyState(false, "", "Layanan HID terputus");
    }

    void handleAppStatus(BluetoothDevice pluggedDevice, boolean reg) {
        registering = false;
        registered = reg;
        if (!reg) {
            connected = false;
            notifyState(false, "", "HID belum terdaftar");
            return;
        }
        if (pluggedDevice != null) {
            connect(pluggedDevice);
            return;
        }
        if (pendingAddress != null) {
            for (BluetoothDevice d : getBondedDevices()) {
                if (pendingAddress.equalsIgnoreCase(d.getAddress())) {
                    connect(d);
                    return;
                }
            }
        }
        notifyState(false, "", "Siap • Ketuk 'Pilih PC' untuk sambung");
    }

    void handleConnState(BluetoothDevice device, int state) {
        if (state == BluetoothProfile.STATE_CONNECTED) {
            host = device;
            connected = true;
            notifyState(true, safeName(device), "Terhubung • " + safeName(device));
        } else if (state == BluetoothProfile.STATE_CONNECTING) {
            notifyState(false, safeName(device), "Menyambungkan • " + safeName(device) + "...");
        } else {
            connected = false;
            notifyState(false, "", "Terputus • Ketuk 'Pilih PC'");
        }
    }

    private static final class HidCb extends BluetoothHidDevice.Callback {
        private final HidKeyboard owner;
        HidCb(HidKeyboard owner) { this.owner = owner; }
        @Override
        public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean reg) {
            owner.handleAppStatus(pluggedDevice, reg);
        }
        @Override
        public void onConnectionStateChanged(BluetoothDevice device, int state) {
            owner.handleConnState(device, state);
        }
    }
}
