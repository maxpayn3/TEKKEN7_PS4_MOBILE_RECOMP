// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import org.libsdl.app.CatonixVirtualPad;

/**
 * A plain PS4 pad for testing: d-pad, four face buttons, L1 L2 R1 R2, Touchpad and Options.
 * The d-pad gives diagonals, which Tekken needs, and a finger can slide between buttons.
 */
@SuppressLint("ViewConstructor")
final class TouchPadView extends View {
    private static final int[] DPAD_KEYS = {KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT};
    /** SDL axis numbers of the two triggers. */
    private static final int AXIS_L2 = 4, AXIS_R2 = 5;

    private static final class Button {
        final String label;
        final int key;
        final int axis;
        float x, y, r;
        boolean down;

        Button(String label, int key, int axis) {
            this.label = label;
            this.key = key;
            this.axis = axis;
        }
    }

    private final Button cross = new Button("✕", KeyEvent.KEYCODE_BUTTON_A, -1);
    private final Button circle = new Button("○", KeyEvent.KEYCODE_BUTTON_B, -1);
    private final Button square = new Button("□", KeyEvent.KEYCODE_BUTTON_X, -1);
    private final Button triangle = new Button("△", KeyEvent.KEYCODE_BUTTON_Y, -1);
    private final Button l1 = new Button("L1", KeyEvent.KEYCODE_BUTTON_L1, -1);
    private final Button r1 = new Button("R1", KeyEvent.KEYCODE_BUTTON_R1, -1);
    private final Button l2 = new Button("L2", 0, AXIS_L2);
    private final Button r2 = new Button("R2", 0, AXIS_R2);
    private final Button touch = new Button("PAD", KeyEvent.KEYCODE_BUTTON_SELECT, -1);
    private final Button options = new Button("OPT", KeyEvent.KEYCODE_BUTTON_START, -1);
    private final Button[] buttons = {cross, circle, square, triangle, l1, r1, l2, r2, touch, options};

    private final SparseArray<float[]> fingers = new SparseArray<>();
    private int dpadFinger = -1;
    private int dpad;
    private float dx, dy, dr;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    TouchPadView(Context context) {
        super(context);
        line.setStyle(Paint.Style.STROKE);
        line.setColor(0x99FFFFFF);
        text.setColor(0xCCFFFFFF);
        text.setTextAlign(Paint.Align.CENTER);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        float u = h / 100f; // one percent of the height
        line.setStrokeWidth(u * 0.35f);
        dr = u * 21;
        dx = u * 30;
        dy = h - u * 31;
        float fx = w - u * 30, fy = h - u * 31, step = u * 13.5f, r = u * 8.2f;
        place(cross, fx, fy + step, r);
        place(circle, fx + step, fy, r);
        place(square, fx - step, fy, r);
        place(triangle, fx, fy - step, r);
        place(l1, u * 19, u * 34, u * 7);
        place(l2, u * 19, u * 16, u * 7);
        place(r1, w - u * 19, u * 34, u * 7);
        place(r2, w - u * 19, u * 16, u * 7);
        place(touch, w / 2f - u * 13, h - u * 8, u * 5);
        place(options, w / 2f + u * 13, h - u * 8, u * 5);
    }

    private static void place(Button b, float x, float y, float r) {
        b.x = x;
        b.y = y;
        b.r = r;
    }

    @Override
    protected void onDraw(Canvas c) {
        fill.setColor(0x33000000);
        c.drawCircle(dx, dy, dr, fill);
        c.drawCircle(dx, dy, dr, line);
        String[] arrows = {"▲", "▼", "◀", "▶"};
        float[][] at = {{0, -0.66f}, {0, 0.66f}, {-0.66f, 0}, {0.66f, 0}};
        text.setTextSize(dr * 0.42f);
        for (int i = 0; i < 4; i++) {
            text.setColor((dpad & (1 << i)) != 0 ? 0xFF97D700 : 0xCCFFFFFF);
            label(c, arrows[i], dx + at[i][0] * dr, dy + at[i][1] * dr);
        }
        for (Button b : buttons) {
            fill.setColor(b.down ? 0x8897D700 : 0x33000000);
            c.drawCircle(b.x, b.y, b.r, fill);
            c.drawCircle(b.x, b.y, b.r, line);
            text.setColor(Color.WHITE);
            text.setTextSize(b.r * (b.label.length() > 1 ? 0.7f : 1.1f));
            label(c, b.label, b.x, b.y);
        }
    }

    private void label(Canvas c, String s, float x, float y) {
        c.drawText(s, x, y - (text.ascent() + text.descent()) / 2, text);
    }

    /** Every touch is taken, so SDL never turns one into a mouse click. */
    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int index = e.getActionIndex();
        int id = e.getPointerId(index);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                float x = e.getX(index), y = e.getY(index);
                if (dpadFinger < 0 && Math.hypot(x - dx, y - dy) <= dr * 1.35) dpadFinger = id;
                fingers.put(id, new float[] {x, y});
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) {
                    float[] f = fingers.get(e.getPointerId(i));
                    if (f != null) {
                        f[0] = e.getX(i);
                        f[1] = e.getY(i);
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                fingers.clear();
                dpadFinger = -1;
                break;
            case MotionEvent.ACTION_POINTER_UP:
                fingers.remove(id);
                if (id == dpadFinger) dpadFinger = -1;
                break;
            default:
                break;
        }
        update();
        return true;
    }

    private void update() {
        float[] d = dpadFinger < 0 ? null : fingers.get(dpadFinger);
        int next = d == null ? 0 : DpadMath.direction(d[0] - dx, d[1] - dy, dr);
        int changed = next ^ dpad;
        for (int i = 0; i < 4; i++) {
            if ((changed & (1 << i)) != 0) CatonixVirtualPad.button(DPAD_KEYS[i], (next & (1 << i)) != 0);
        }
        dpad = next;
        for (Button b : buttons) {
            boolean down = false;
            for (int i = 0; i < fingers.size() && !down; i++) {
                if (fingers.keyAt(i) == dpadFinger) continue;
                float[] f = fingers.valueAt(i);
                down = Math.hypot(f[0] - b.x, f[1] - b.y) <= b.r * 1.15;
            }
            if (down == b.down) continue;
            b.down = down;
            if (b.axis >= 0) CatonixVirtualPad.axis(b.axis, down ? 1f : -1f);
            else CatonixVirtualPad.button(b.key, down);
        }
        invalidate();
    }
}
