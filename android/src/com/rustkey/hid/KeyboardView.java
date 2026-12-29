package com.rustkey.hid;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Full-screen landscape 60% mechanical keyboard with multi-touch, Shift symbols, and Fn layer. */
public class KeyboardView extends View {
    private static class KeyDef {
        final String label;
        final String shiftLabel;
        final String fnLabel;
        final int usage;
        final int fnUsage;
        final int modBit; // 0 if normal key, >0 if modifier, -1 if Fn
        final float weight;
        final int style; // 0=normal, 1=mod, 2=enter, 3=fn
        final RectF rect = new RectF();
        boolean pressed = false;

        KeyDef(String l, String s, String fl, int u, int fu, int mod, float w, int st) {
            this.label = l;
            this.shiftLabel = s;
            this.fnLabel = fl;
            this.usage = u;
            this.fnUsage = fu;
            this.modBit = mod;
            this.weight = w;
            this.style = st;
        }
    }

    private final InputTransport hid;
    private final List<List<KeyDef>> rows = new ArrayList<>();
    private final Map<Integer, KeyDef> activePointers = new HashMap<>();
    private final Map<Integer, Integer> activeUsages = new HashMap<>();

    private boolean fnActive = false;
    private boolean stickyShift = false;
    private boolean stickyCtrl = false;
    private boolean stickyAlt = false;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mainText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fnText = new Paint(Paint.ANTI_ALIAS_FLAG);

    public KeyboardView(Context ctx, InputTransport hid) {
        super(ctx);
        this.hid = hid;
        setBackgroundColor(Color.parseColor("#0B0D14"));
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(2f);
        mainText.setTextAlign(Paint.Align.CENTER);
        mainText.setFakeBoldText(true);
        subText.setTextAlign(Paint.Align.LEFT);
        subText.setFakeBoldText(true);
        fnText.setTextAlign(Paint.Align.RIGHT);
        fnText.setFakeBoldText(true);
        buildRows();
    }

    private static KeyDef k(String l, String s, String fl, int u, int fu, int mod, float w, int st) {
        return new KeyDef(l, s, fl, u, fu, mod, w, st);
    }

    private void buildRows() {
        List<KeyDef> r1 = new ArrayList<>();
        r1.add(k("Esc", "~", "`~", 0x29, 0x35, 0, 1f, 1));
        r1.add(k("1", "!", "F1", 0x1E, 0x3A, 0, 1f, 0));
        r1.add(k("2", "@", "F2", 0x1F, 0x3B, 0, 1f, 0));
        r1.add(k("3", "#", "F3", 0x20, 0x3C, 0, 1f, 0));
        r1.add(k("4", "$", "F4", 0x21, 0x3D, 0, 1f, 0));
        r1.add(k("5", "%", "F5", 0x22, 0x3E, 0, 1f, 0));
        r1.add(k("6", "^", "F6", 0x23, 0x3F, 0, 1f, 0));
        r1.add(k("7", "&", "F7", 0x24, 0x40, 0, 1f, 0));
        r1.add(k("8", "*", "F8", 0x25, 0x41, 0, 1f, 0));
        r1.add(k("9", "(", "F9", 0x26, 0x42, 0, 1f, 0));
        r1.add(k("0", ")", "F10", 0x27, 0x43, 0, 1f, 0));
        r1.add(k("-", "_", "F11", 0x2D, 0x44, 0, 1f, 0));
        r1.add(k("=", "+", "F12", 0x2E, 0x45, 0, 1f, 0));
        r1.add(k("⌫", null, "Del", 0x2A, 0x4C, 0, 2f, 1));
        rows.add(r1);

        List<KeyDef> r2 = new ArrayList<>();
        r2.add(k("Tab", null, null, 0x2B, 0, 0, 1.5f, 1));
        r2.add(k("q", "Q", null, 0x14, 0, 0, 1f, 0));
        r2.add(k("w", "W", "↑", 0x1A, 0x52, 0, 1f, 0));
        r2.add(k("e", "E", null, 0x08, 0, 0, 1f, 0));
        r2.add(k("r", "R", null, 0x15, 0, 0, 1f, 0));
        r2.add(k("t", "T", null, 0x17, 0, 0, 1f, 0));
        r2.add(k("y", "Y", null, 0x1C, 0, 0, 1f, 0));
        r2.add(k("u", "U", "PgU", 0x18, 0x4B, 0, 1f, 0));
        r2.add(k("i", "I", "↑", 0x0C, 0x52, 0, 1f, 0));
        r2.add(k("o", "O", "Hom", 0x12, 0x4A, 0, 1f, 0));
        r2.add(k("p", "P", "Prt", 0x13, 0x46, 0, 1f, 0));
        r2.add(k("[", "{", null, 0x2F, 0, 0, 1f, 0));
        r2.add(k("]", "}", null, 0x30, 0, 0, 1f, 0));
        r2.add(k("\\", "|", null, 0x31, 0, 0, 1.5f, 0));
        rows.add(r2);

        List<KeyDef> r3 = new ArrayList<>();
        r3.add(k("Caps", null, null, 0x39, 0, 0, 1.75f, 1));
        r3.add(k("a", "A", "←", 0x04, 0x50, 0, 1f, 0));
        r3.add(k("s", "S", "↓", 0x16, 0x51, 0, 1f, 0));
        r3.add(k("d", "D", "→", 0x07, 0x4F, 0, 1f, 0));
        r3.add(k("f", "F", null, 0x09, 0, 0, 1f, 0));
        r3.add(k("g", "G", null, 0x0A, 0, 0, 1f, 0));
        r3.add(k("h", "H", null, 0x0B, 0, 0, 1f, 0));
        r3.add(k("j", "J", "←", 0x0D, 0x50, 0, 1f, 0));
        r3.add(k("k", "K", "↓", 0x0E, 0x51, 0, 1f, 0));
        r3.add(k("l", "L", "→", 0x0F, 0x4F, 0, 1f, 0));
        r3.add(k(";", ":", "End", 0x33, 0x4D, 0, 1f, 0));
        r3.add(k("'", "\"", "PgD", 0x34, 0x4E, 0, 1f, 0));
        r3.add(k("Enter ↵", null, null, 0x28, 0, 0, 2.25f, 2));
        rows.add(r3);

        List<KeyDef> r4 = new ArrayList<>();
        r4.add(k("⇧ Shift", null, null, 0, 0, HidKeyboard.MOD_LSHIFT, 2.25f, 1));
        r4.add(k("z", "Z", null, 0x1D, 0, 0, 1f, 0));
        r4.add(k("x", "X", null, 0x1B, 0, 0, 1f, 0));
        r4.add(k("c", "C", null, 0x06, 0, 0, 1f, 0));
        r4.add(k("v", "V", null, 0x19, 0, 0, 1f, 0));
        r4.add(k("b", "B", null, 0x05, 0, 0, 1f, 0));
        r4.add(k("n", "N", null, 0x11, 0, 0, 1f, 0));
        r4.add(k("m", "M", null, 0x10, 0, 0, 1f, 0));
        r4.add(k(",", "<", null, 0x36, 0, 0, 1f, 0));
        r4.add(k(".", ">", null, 0x37, 0, 0, 1f, 0));
        r4.add(k("/", "?", null, 0x38, 0, 0, 1f, 0));
        r4.add(k("⇧ Shift", null, null, 0, 0, HidKeyboard.MOD_RSHIFT, 2.75f, 1));
        rows.add(r4);

        List<KeyDef> r5 = new ArrayList<>();
        r5.add(k("Ctrl", null, null, 0, 0, HidKeyboard.MOD_LCTRL, 1.25f, 1));
        r5.add(k("Win", null, null, 0, 0, HidKeyboard.MOD_LGUI, 1.25f, 1));
        r5.add(k("Alt", null, null, 0, 0, HidKeyboard.MOD_LALT, 1.25f, 1));
        r5.add(k("Space", null, null, 0x2C, 0, 0, 6.25f, 0));
        r5.add(k("Alt", null, null, 0, 0, HidKeyboard.MOD_RALT, 1.25f, 1));
        r5.add(k("Fn", null, null, 0, 0, -1, 1.25f, 3));
        r5.add(k("Ctrl", null, null, 0, 0, HidKeyboard.MOD_RCTRL, 1.5f, 1));
        rows.add(r5);
    }

    public void resetState() {
        fnActive = false;
        stickyShift = false;
        stickyCtrl = false;
        stickyAlt = false;
        activePointers.clear();
        activeUsages.clear();
        for (List<KeyDef> r : rows) for (KeyDef kd : r) kd.pressed = false;
        hid.releaseAll();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float pad = 8f;
        float gap = 7f;
        int rowCount = rows.size();
        float rowH = (h - pad * 2f - gap * (rowCount - 1)) / rowCount;
        for (int r = 0; r < rowCount; r++) {
            List<KeyDef> row = rows.get(r);
            float totalW = 0f;
            for (KeyDef kd : row) totalW += kd.weight;
            float availW = w - pad * 2f - gap * (row.size() - 1);
            float x = pad;
            float y = pad + r * (rowH + gap);
            for (KeyDef kd : row) {
                float kw = availW * (kd.weight / totalW);
                kd.rect.set(x, y, x + kw, y + rowH);
                x += kw + gap;
            }
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float radius = 14f;
        for (List<KeyDef> row : rows) {
            for (KeyDef kd : row) {
                boolean stickyOn = (kd.modBit == HidKeyboard.MOD_LSHIFT || kd.modBit == HidKeyboard.MOD_RSHIFT) && stickyShift
                    || (kd.modBit == HidKeyboard.MOD_LCTRL || kd.modBit == HidKeyboard.MOD_RCTRL) && stickyCtrl
                    || (kd.modBit == HidKeyboard.MOD_LALT || kd.modBit == HidKeyboard.MOD_RALT) && stickyAlt;
                boolean isFnOn = kd.modBit == -1 && fnActive;

                if (kd.pressed) {
                    bgPaint.setColor(Color.parseColor("#3B82F6"));
                    borderPaint.setColor(Color.parseColor("#93C5FD"));
                } else if (isFnOn) {
                    bgPaint.setColor(Color.parseColor("#7C3AED"));
                    borderPaint.setColor(Color.parseColor("#C4B5FD"));
                } else if (stickyOn) {
                    bgPaint.setColor(Color.parseColor("#2563EB"));
                    borderPaint.setColor(Color.parseColor("#93C5FD"));
                } else if (kd.style == 2) {
                    bgPaint.setColor(Color.parseColor("#1A334D"));
                    borderPaint.setColor(Color.parseColor("#2C6699"));
                } else if (kd.style == 3) {
                    bgPaint.setColor(Color.parseColor("#2A1D3D"));
                    borderPaint.setColor(Color.parseColor("#5B3BA1"));
                } else if (kd.style == 1) {
                    bgPaint.setColor(Color.parseColor("#1E2438"));
                    borderPaint.setColor(Color.parseColor("#2F3854"));
                } else {
                    bgPaint.setColor(Color.parseColor("#171C2B"));
                    borderPaint.setColor(Color.parseColor("#2A3148"));
                }

                canvas.drawRoundRect(kd.rect, radius, radius, bgPaint);
                canvas.drawRoundRect(kd.rect, radius, radius, borderPaint);

                float kh = kd.rect.height();
                mainText.setTextSize(Math.min(kh * (kd.style == 0 ? 0.36f : 0.28f), 44f));
                mainText.setColor(kd.pressed || stickyOn || isFnOn ? Color.WHITE : Color.parseColor("#EEF2FF"));

                String mainLbl = (fnActive && kd.fnLabel != null) ? kd.fnLabel
                    : (stickyShift && kd.shiftLabel != null ? kd.shiftLabel : kd.label);
                float cy = kd.rect.centerY() - (mainText.descent() + mainText.ascent()) / 2f;
                canvas.drawText(mainLbl, kd.rect.centerX(), cy, mainText);

                // Shift symbol legend top-left
                if (!fnActive && !stickyShift && kd.shiftLabel != null && !kd.shiftLabel.equalsIgnoreCase(kd.label)) {
                    subText.setTextSize(Math.min(kh * 0.21f, 24f));
                    subText.setColor(Color.parseColor("#93A8D8"));
                    canvas.drawText(kd.shiftLabel, kd.rect.left + 10f, kd.rect.top + subText.getTextSize() + 5f, subText);
                }
                // Fn legend top-right
                if (!fnActive && kd.fnLabel != null) {
                    fnText.setTextSize(Math.min(kh * 0.17f, 19f));
                    fnText.setColor(Color.parseColor("#7D6CA8"));
                    canvas.drawText(kd.fnLabel, kd.rect.right - 9f, kd.rect.top + fnText.getTextSize() + 5f, fnText);
                }
            }
        }
    }

    private KeyDef hitTest(float x, float y) {
        for (List<KeyDef> row : rows) {
            for (KeyDef kd : row) {
                if (kd.rect.contains(x, y)) return kd;
            }
        }
        return null;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        int idx = e.getActionIndex();
        int pid = e.getPointerId(idx);

        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            KeyDef kd = hitTest(e.getX(idx), e.getY(idx));
            if (kd == null) return true;
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);

            if (kd.modBit == -1) {
                fnActive = !fnActive;
                invalidate();
                return true;
            }
            if (kd.modBit == HidKeyboard.MOD_LSHIFT || kd.modBit == HidKeyboard.MOD_RSHIFT) {
                stickyShift = !stickyShift;
                hid.setModifier(HidKeyboard.MOD_LSHIFT, stickyShift);
                invalidate();
                return true;
            }
            if (kd.modBit == HidKeyboard.MOD_LCTRL || kd.modBit == HidKeyboard.MOD_RCTRL) {
                stickyCtrl = !stickyCtrl;
                hid.setModifier(HidKeyboard.MOD_LCTRL, stickyCtrl);
                invalidate();
                return true;
            }
            if (kd.modBit == HidKeyboard.MOD_LALT || kd.modBit == HidKeyboard.MOD_RALT) {
                stickyAlt = !stickyAlt;
                hid.setModifier(HidKeyboard.MOD_LALT, stickyAlt);
                invalidate();
                return true;
            }
            if (kd.modBit == HidKeyboard.MOD_LGUI) {
                kd.pressed = true;
                activePointers.put(pid, kd);
                hid.setModifier(HidKeyboard.MOD_LGUI, true);
                invalidate();
                return true;
            }

            int usage = (fnActive && kd.fnUsage != 0) ? kd.fnUsage : kd.usage;
            kd.pressed = true;
            activePointers.put(pid, kd);
            activeUsages.put(pid, usage);
            hid.keyDown(usage);
            invalidate();
            return true;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_CANCEL) {
            KeyDef kd = activePointers.remove(pid);
            Integer usage = activeUsages.remove(pid);
            if (kd != null) {
                kd.pressed = false;
                if (kd.modBit == HidKeyboard.MOD_LGUI) {
                    hid.setModifier(HidKeyboard.MOD_LGUI, false);
                } else if (usage != null) {
                    hid.keyUp(usage);
                    if (stickyShift || stickyCtrl || stickyAlt) {
                        if (stickyShift) { stickyShift = false; hid.setModifier(HidKeyboard.MOD_LSHIFT, false); }
                        if (stickyCtrl) { stickyCtrl = false; hid.setModifier(HidKeyboard.MOD_LCTRL, false); }
                        if (stickyAlt) { stickyAlt = false; hid.setModifier(HidKeyboard.MOD_LALT, false); }
                    }
                }
                invalidate();
            }
            return true;
        }
        return true;
    }
}
