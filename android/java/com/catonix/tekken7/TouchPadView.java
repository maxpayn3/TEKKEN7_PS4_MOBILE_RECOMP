// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import org.libsdl.app.CatonixVirtualPad;

/**
 * The buttons on the screen, thin and see-through, in one of two layouts, see PadLayout.Kind. The stick
 * gives eight directions, which Tekken needs, and a finger can slide between buttons. The player can
 * arrange them, see PadEditActivity.
 */
@SuppressLint("ViewConstructor")
final class TouchPadView extends View {
    private static final int[] DPAD_KEYS = {KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT};
    /** What a button can press: four keys of the face, four of the shoulders, and two more. */
    private static final int CROSS = 1, CIRCLE = 2, SQUARE = 4, TRIANGLE = 8, L1 = 16, R1 = 32, L2 = 64, R2 = 128,
            PANEL = 256, PAUSE = 512, PARTS = 10;
    private static final int[] KEYS = {KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, 0, 0,
            KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_START};
    /** SDL axis numbers of the two triggers. */
    private static final int AXIS_L2 = 4, AXIS_R2 = 5;
    private static final int GLOW_MS = 150, RED = 0xFFFF7A6E;

    private static final class Button {
        final String name, label;
        final Drawable icon;
        final boolean mirrored;
        final int parts, color;
        float x, y, r;
        boolean down;
        long upAt;

        Button(String name, String label, Drawable icon, boolean mirrored, int parts, int color) {
            this.name = name;
            this.label = label;
            this.icon = icon;
            this.mirrored = mirrored;
            this.parts = parts;
            this.color = color;
        }
    }

    private final List<Button> buttons = new ArrayList<>();
    private final SparseArray<float[]> fingers = new SparseArray<>();
    private int dpadFinger = -1;
    private int dpad, pressed;
    private float dx, dy, dr;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final PadLayout.Kind kind;
    private PadLayout layout;
    private final String kept;
    /** The button that is being moved, when the player arranges them. */
    private final boolean editing;
    private String chosen = "cross";
    private boolean dragging, hidden, haptics;

    TouchPadView(Context context, PadLayout.Kind kind, String kept, boolean editing) {
        super(context);
        this.kind = kind;
        this.kept = kept;
        this.editing = editing;
        line.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Ui.font(context, Ui.SEMIBOLD));
        boolean fighter = kind == PadLayout.Kind.FIGHTER;
        // The game's standard controls: square and triangle punch, cross and circle kick, R1 is the Rage Art.
        add("cross", "A", fighter ? "kick" : null, true, CROSS, Ui.WHITE);
        add("circle", "B", fighter ? "kick" : null, false, CIRCLE, Ui.WHITE);
        add("square", "X", fighter ? "punch" : null, true, SQUARE, Ui.WHITE);
        add("triangle", "Y", fighter ? "punch" : null, false, TRIANGLE, Ui.WHITE);
        add("l1", fighter ? "L1" : "LB", null, false, L1, Ui.WHITE);
        add("r1", "RB", fighter ? "rage" : null, false, R1, fighter ? RED : Ui.WHITE);
        add("l2", fighter ? "L2" : "LT", null, false, L2, Ui.WHITE);
        add("r2", fighter ? "R2" : "RT", null, false, R2, Ui.WHITE);
        // Left punch and left kick together are the left throw of every fighter.
        if (fighter) add("throw", "", "throw", false, SQUARE | CROSS, Ui.WHITE);
        add("pad", "", "panel", false, PANEL, Ui.WHITE);
        add("pause", "", "pause", false, PAUSE, Ui.WHITE);
    }

    private void add(String name, String label, String icon, boolean mirrored, int parts, int color) {
        buttons.add(new Button(name, label, icon == null ? null : Ui.icon(getContext(), icon, color), mirrored, parts, color));
    }

    void haptics(boolean on) {
        haptics = on;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        if (w <= 0 || h <= 0) return;
        layout = PadLayout.parse(kind, layout == null ? kept : layout.text(), (float) w / h);
        place();
    }

    /** Puts everything where the layout says. */
    private void place() {
        int w = getWidth(), h = getHeight();
        PadLayout.Spot d = layout.spots.get("dpad");
        dx = d.x * w;
        dy = d.y * h;
        dr = d.r * h;
        for (Button b : buttons) {
            PadLayout.Spot s = layout.spots.get(b.name);
            b.x = s.x * w;
            b.y = s.y * h;
            b.r = s.r * h;
        }
        invalidate();
    }

    /** What the player has arranged, to be kept. */
    String layoutText() {
        return layout == null ? kept : layout.text();
    }

    void resetLayout() {
        layout = PadLayout.standard(kind, (float) getWidth() / getHeight());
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

    private int faded(int color, float alpha) {
        float a = Math.min(1, alpha * layout.opacity / PadLayout.DEFAULT_OPACITY);
        return Color.argb(Math.round(255 * a), Color.red(color), Color.green(color), Color.blue(color));
    }

    // --- drawing ---------------------------------------------------------------------------------

    @Override
    protected void onDraw(Canvas c) {
        if (hidden || layout == null) return;
        long t = SystemClock.uptimeMillis();
        boolean glowing = false;
        stick(c);
        for (Button b : buttons) {
            float glow = b.down ? 1 : Math.max(0, 1 - (t - b.upAt) / (float) GLOW_MS);
            if (glow > 0 && !b.down) glowing = true;
            disc(c, b.x, b.y, b.r * (1 + 0.06f * glow), b.color, glow, b.name);
            if (b.icon != null) {
                float half = b.r * (b.name.equals("throw") || b.name.equals("pad") || b.name.equals("pause") ? 0.5f : 0.52f);
                b.icon.setBounds(Math.round(-half), Math.round(-half), Math.round(half), Math.round(half));
                b.icon.setAlpha(Color.alpha(faded(b.color, 0.86f + 0.14f * glow)));
                c.save();
                c.translate(b.x, b.y);
                if (b.mirrored) c.scale(-1, 1);
                b.icon.draw(c);
                c.restore();
            } else {
                text.setColor(faded(b.color, 0.9f));
                text.setTextSize(b.r * (b.label.length() > 1 ? 0.62f : 0.86f));
                c.drawText(b.label, b.x, b.y - (text.ascent() + text.descent()) / 2, text);
            }
        }
        if (glowing) postInvalidateOnAnimation();
    }

    /** A thin ring over a breath of dark, so that it is seen on a bright stage as well. */
    private void disc(Canvas c, float x, float y, float r, int color, float glow, String name) {
        boolean picked = editing && name.equals(chosen);
        fill.setColor(faded(0xFF000000, 0.16f));
        c.drawCircle(x, y, r, fill);
        if (glow > 0) {
            fill.setColor(faded(color, 0.34f * glow));
            c.drawCircle(x, y, r, fill);
        }
        line.setStrokeWidth(getHeight() * (picked ? 0.0075f : 0.0042f));
        line.setColor(picked ? Ui.LIME : faded(color, 0.52f + 0.48f * glow));
        c.drawCircle(x, y, r, line);
    }

    private void stick(Canvas c) {
        disc(c, dx, dy, dr, Ui.WHITE, 0, "dpad");
        for (int i = 0; i < 4; i++) {
            boolean on = (dpad & (1 << i)) != 0;
            line.setStrokeWidth(getHeight() * 0.006f);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeJoin(Paint.Join.ROUND);
            line.setColor(faded(Ui.WHITE, on ? 1 : 0.5f));
            c.save();
            c.translate(dx, dy);
            c.rotate(new int[] {0, 180, 270, 90}[i]);
            float tip = -dr * 0.8f, s = dr * 0.1f;
            c.drawLines(new float[] {-s, tip + s, 0, tip, 0, tip, s, tip + s}, line);
            c.restore();
        }
        float sx = ((dpad & 8) != 0 ? 1 : 0) - ((dpad & 4) != 0 ? 1 : 0), sy = ((dpad & 2) != 0 ? 1 : 0) - ((dpad & 1) != 0 ? 1 : 0);
        float far = sx != 0 && sy != 0 ? 0.24f : 0.32f;
        fill.setColor(faded(Ui.WHITE, dpad != 0 ? 0.8f : 0.42f));
        c.drawCircle(dx + sx * far * dr, dy + sy * far * dr, dr * 0.34f, fill);
    }

    // --- touch -----------------------------------------------------------------------------------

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
        boolean redraw = changed != 0, tick = false;
        dpad = next;
        int parts = 0;
        for (Button b : buttons) {
            boolean down = false;
            for (int i = 0; i < fingers.size() && !down; i++) {
                if (fingers.keyAt(i) == dpadFinger) continue;
                float[] f = fingers.valueAt(i);
                down = Math.hypot(f[0] - b.x, f[1] - b.y) <= b.r * 1.15;
            }
            if (down != b.down) {
                b.down = down;
                b.upAt = SystemClock.uptimeMillis();
                redraw = true;
                tick |= down;
            }
            if (down) parts |= b.parts;
        }
        press(parts);
        if (tick && haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (redraw) invalidate();
    }

    /** Two buttons can press the same key, so only what they press together counts. */
    private void press(int parts) {
        int changed = parts ^ pressed;
        pressed = parts;
        for (int i = 0; i < PARTS; i++) {
            if ((changed & (1 << i)) == 0) continue;
            boolean down = (parts & (1 << i)) != 0;
            if (1 << i == L2) CatonixVirtualPad.axis(AXIS_L2, down ? 1f : -1f);
            else if (1 << i == R2) CatonixVirtualPad.axis(AXIS_R2, down ? 1f : -1f);
            else CatonixVirtualPad.button(KEYS[i], down);
        }
    }
}
