package com.rustkey.hid;

/** Thin transport abstraction decoupling KeyboardView from Bluetooth HID / Wi-Fi / USB. */
public interface InputTransport {
    interface Listener {
        void onStateChanged(boolean connected, String deviceName, String detail);
    }

    void setModifier(int bit, boolean down);
    void keyDown(int usage);
    void keyUp(int usage);
    void releaseAll();
    boolean isConnected();
    void typeAscii(String text);
}
