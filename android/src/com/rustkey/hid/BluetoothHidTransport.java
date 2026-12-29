package com.rustkey.hid;

import android.bluetooth.BluetoothDevice;
import android.content.Context;

import java.util.List;

/** Bluetooth HID implementation of InputTransport wrapping HidKeyboard. */
public class BluetoothHidTransport implements InputTransport, HidKeyboard.Listener {
    private final HidKeyboard hid;
    private final InputTransport.Listener listener;

    public BluetoothHidTransport(Context ctx, InputTransport.Listener listener) {
        this.listener = listener;
        this.hid = new HidKeyboard(ctx, this);
    }

    public void start(String autoConnectAddress) {
        hid.start(autoConnectAddress);
    }

    public void ensureReady(String lastAddress) {
        hid.ensureReady(lastAddress);
    }

    public void stop() {
        hid.stop();
    }

    public void connect(BluetoothDevice dev) {
        hid.connect(dev);
    }

    public List<BluetoothDevice> getBondedDevices() {
        return hid.getBondedDevices();
    }

    @Override
    public void onStateChanged(boolean connected, String deviceName, String detail) {
        if (listener != null) listener.onStateChanged(connected, deviceName, detail);
    }

    @Override
    public void setModifier(int bit, boolean down) {
        hid.setModifier(bit, down);
    }

    @Override
    public void keyDown(int usage) {
        hid.keyDown(usage);
    }

    @Override
    public void keyUp(int usage) {
        hid.keyUp(usage);
    }

    @Override
    public void releaseAll() {
        hid.releaseAll();
    }

    @Override
    public boolean isConnected() {
        return hid.isConnected();
    }

    @Override
    public void typeAscii(String text) {
        hid.typeAscii(text);
    }
}
