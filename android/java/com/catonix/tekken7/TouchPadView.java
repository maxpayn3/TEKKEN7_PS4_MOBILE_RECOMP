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
 * The d-pad gives diagonals, which Tekken needs, and a finger can slide between buttons. The player can
 * arrange them, see PadEditActivity.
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
    private final Button[] buttons = {cross, circle, square, triangle, l1, r1, l2, r2, touch, options}; // as in PadLayout.NAMES

    private final SparseArray<float[]> fingers = new SparseArray<>();
    private int dpadFinger = -1;
    private int dpad;
    private float dx, dy, dr;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    private PadLayout layout;
    private final String kept;
    /** The button that is being moved, when the player arranges them. */
    private final boolean editing;
    private String chosen = "cross";
    private boolean dragging;
    private boolean hidden;

    TouchPadView(Context context, String kept, boolean editing) {
        super(context);
        this.kept = kept;
        this.editing = editing;
        line.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        if (w <= 0 || h <= 0) return;
        line.setStrokeWidth(h * 0.0035f);
        layout = PadLayout.parse(layout == null ? kept : layout.text(), (float) w / h);
        place();
    }

    /** Puts everything where the layout says. */
    private void place() {
        int w = getWidth(), h = getHeight();
        PadLayout.Spot d = layout.spots.get("dpad");
        dx = d.x * w;
        dy = d.y * h;
        dr = d.r * h;
        for (int i = 0; i < buttons.length; i++) {
            PadLayout.Spot s = layout.spots.get(PadLayout.NAMES[i + 1]);
            place(buttons[i], s.x * w, s.y * h, s.r * h);
        }
        invalidate();
    }

    /** What the player has arranged, to be kept. */
    String layoutText() {
        return layout == null ? kept : layout.text();
    }

    void resetLayout() {
        layout = PadLayout.standard((float) getWidth() / getHeight());
        place();
    }

    void resizeChosen(float factor) {
        layout.resize(chosen, factor);
        place();
    }

    void fade(int by) {
        layout.fade(by);
        invalidate();
    }

    /** A real controller is in use, so the buttons leave the picture until the screen is touched. */
    void hideForController() {
        if (!hidden) {
            hidden = true;
            invalidate();
        }
    }

    private int faded(int color) {
        return Color.argb(Math.min(255, Color.alpha(color) * layout.opacity / PadLayout.DEFAULT_OPACITY),
                Color.red(color), Color.green(color), Color.blue(color));
    }

    private int ring(String name) {
        return editing && name.equals(chosen) ? 0xFF97D700 : faded(0x99FFFFFF);
    }

    private static void place(Button b, float x, float y, float r) {
        b.x = x;
        b.y = y;
        b.r = r;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (hidden || layout == null) return;
        fill.setColor(faded(0x33000000));
        line.setColor(ring("dpad"));
        c.drawCircle(dx, dy, dr, fill);
        c.drawCircle(dx, dy, dr, line);
        String[] arrows = {"▲", "▼", "◀", "▶"};
        float[][] at = {{0, -0.66f}, {0, 0.66f}, {-0.66f, 0}, {0.66f, 0}};
        text.setTextSize(dr * 0.42f);
        for (int i = 0; i < 4; i++) {
            text.setColor((dpad & (1 << i)) != 0 ? 0xFF97D700 : faded(0xCCFFFFFF));
            label(c, arrows[i], dx + at[i][0] * dr, dy + at[i][1] * dr);
        }
        for (int i = 0; i < buttons.length; i++) {
            Button b = buttons[i];
            fill.setColor(b.down ? 0x8897D700 : faded(0x33000000));
            line.setColor(ring(PadLayout.NAMES[i + 1]));
            c.drawCircle(b.x, b.y, b.r, fill);
            c.drawCircle(b.x, b.y, b.r, line);
            text.setColor(faded(0xCCFFFFFF));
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
        if (editing) {
            arrange(e);
            return true;
        }
        if (hidden) {
            // The touch that brings them back is no button.
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                hidden = false;
                invalidate();
            }
            return true;
        }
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

    private void arrange(MotionEvent e) {
        float w = getWidth(), h = getHeight();
        if (layout == null) return;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            String name = layout.at(e.getX() / w, e.getY() / h, w / h);
            dragging = name != null;
            if (dragging) chosen = name;
            invalidate();
        } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE && dragging) {
            layout.move(chosen, e.getX() / w, e.getY() / h);
            place();
        }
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
