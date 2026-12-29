package com.rustkey.hid;

/** Routes InputTransport calls to whichever mode (BT / WI-FI / USB) is active. */
public class TransportRouter implements InputTransport {
    public static final int MODE_BT   = 0;
    public static final int MODE_WIFI = 1;
    public static final int MODE_USB  = 2;

    private volatile InputTransport active;
    private int mode = MODE_BT;

    public TransportRouter(InputTransport initial) {
        this.active = initial;
    }

    public void setActive(int mode, InputTransport transport) {
        this.mode = mode;
        this.active = transport;
    }

    public int getMode() {
        return mode;
    }

    public static String modeName(int mode) {
        if (mode == MODE_WIFI) return "WIFI";
        if (mode == MODE_USB) return "USB";
        return "BT";
    }

    public static int parseMode(String name) {
        if ("WIFI".equalsIgnoreCase(name)) return MODE_WIFI;
        if ("USB".equalsIgnoreCase(name)) return MODE_USB;
        return MODE_BT;
    }

    @Override
    public void setModifier(int bit, boolean down) {
        InputTransport t = active;
        if (t != null) t.setModifier(bit, down);
    }

    @Override
    public void keyDown(int usage) {
        InputTransport t = active;
        if (t != null) t.keyDown(usage);
    }

    @Override
    public void keyUp(int usage) {
        InputTransport t = active;
        if (t != null) t.keyUp(usage);
    }

    @Override
    public void releaseAll() {
        InputTransport t = active;
        if (t != null) t.releaseAll();
    }

    @Override
    public boolean isConnected() {
        InputTransport t = active;
        return t != null && t.isConnected();
    }

    @Override
    public void typeAscii(String text) {
        InputTransport t = active;
        if (t != null) t.typeAscii(text);
    }
}
