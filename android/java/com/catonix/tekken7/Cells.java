// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** A sheet of glass with rows on it: switches, choices, actions and notes. */
@SuppressLint("ViewConstructor")
final class Cells extends LinearLayout {
    private final Paint line = new Paint();

    Cells(Context c, Backdrop behind) {
        super(c);
        setOrientation(VERTICAL);
        setBackground(new Ui.Glass(this, behind, 18, 0x8A1C1416));
        line.setColor(0x1AFFFFFF);
    }

    /** Thin lines between the rows. */
    @Override
    protected void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);
        for (int i = 1; i < getChildCount(); i++) {
            float y = getChildAt(i).getTop();
            c.drawRect(Ui.dp(getContext(), 18), y, getWidth() - Ui.dp(getContext(), 18), y + Ui.dp(getContext(), 1), line);
        }
    }

    private LinearLayout row(String label, String hint) {
        Context c = getContext();
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(c, 52));
        row.setPadding(Ui.dp(c, 18), Ui.dp(c, 9), Ui.dp(c, 16), Ui.dp(c, 9));
        LinearLayout words = new LinearLayout(c);
        words.setOrientation(VERTICAL);
        words.addView(Ui.text(c, label, 16, Ui.MEDIUM, Ui.WHITE));
        if (!hint.isEmpty()) {
            TextView h = Ui.text(c, hint, 13, Ui.MEDIUM, 0xB4FFFFFF);
            h.setPadding(0, Ui.dp(c, 3), 0, 0);
            words.addView(h);
        }
        row.addView(words, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        addView(row, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    void toggle(String label, String hint, boolean on, Consumer<Boolean> save) {
        LinearLayout row = row(label, hint);
        Knob knob = new Knob(getContext(), on);
        LayoutParams p = new LayoutParams(Ui.dp(getContext(), 50), Ui.dp(getContext(), 30));
        p.leftMargin = Ui.dp(getContext(), 14);
        row.addView(knob, p);
        Ui.interactive(row, 15, Ui.WHITE, 3);
        row.setOnClickListener(v -> {
            knob.set(!knob.on);
            save.accept(knob.on);
        });
        row.setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Switch.class.getName());
                info.setCheckable(true);
                info.setChecked(knob.on);
            }
        });
    }

    /** A row that opens a list. Answers with the text that shows what is chosen. */
    TextView choice(String label, String hint, String value, Runnable open) {
        LinearLayout row = row(label, hint);
        TextView v = Ui.text(getContext(), value, 15, Ui.MEDIUM, Ui.SOFT);
        v.setMaxWidth(Ui.dp(getContext(), 190));
        v.setGravity(Gravity.END);
        v.setPadding(Ui.dp(getContext(), 12), 0, Ui.dp(getContext(), 6), 0);
        row.addView(v, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        arrow(row, open);
        return v;
    }

    void action(String label, String hint, Runnable act) {
        arrow(row(label, hint), act);
    }

    private void arrow(LinearLayout row, Runnable act) {
        ImageView next = Ui.iconView(getContext(), "next", 0xA0FFFFFF, 18);
        row.addView(next);
        Ui.interactive(row, 15, Ui.WHITE, 3);
        row.setOnClickListener(v -> act.run());
    }

    TextView note(String s) {
        TextView t = Ui.text(getContext(), s, 15, Ui.MEDIUM, Ui.SOFT);
        t.setLineSpacing(0, 1.28f);
        t.setPadding(Ui.dp(getContext(), 18), Ui.dp(getContext(), 14), Ui.dp(getContext(), 18), Ui.dp(getContext(), 14));
        addView(t);
        return t;
    }

    /** A few choices side by side, one of them white. */
    static View segments(Context c, Backdrop behind, String[] names, int chosen, IntConsumer pick) {
        LinearLayout all = new LinearLayout(c);
        int pad = Ui.dp(c, 5);
        all.setPadding(pad, pad, pad, pad);
        all.setBackground(new Ui.Glass(all, behind, 18, 0x8A1C1416));
        TextView[] parts = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            int index = i;
            parts[i] = Ui.text(c, names[i], 16, Ui.SEMIBOLD, Ui.WHITE);
            parts[i].setGravity(Gravity.CENTER);
            Ui.interactive(parts[i], 13, Ui.WHITE, 0);
            parts[i].setOnClickListener(v -> {
                choose(parts, index);
                pick.accept(index);
            });
            all.addView(parts[i], new LayoutParams(0, Ui.dp(c, 46), 1));
        }
        choose(parts, chosen);
        return all;
    }

    private static void choose(TextView[] parts, int chosen) {
        for (int i = 0; i < parts.length; i++) {
            boolean on = i == chosen;
            parts[i].setSelected(on);
            parts[i].setBackground(on ? Ui.fill(parts[i].getContext(), Ui.WHITE, 13) : null);
            parts[i].setTextColor(on ? Ui.INK : Ui.WHITE);
            parts[i].setStateDescription(on ? "chosen" : null);
        }
    }

    /** The switch itself. The row around it takes the press. */
    @SuppressLint("ViewConstructor")
    private static final class Knob extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final ValueAnimator slide = new ValueAnimator();
        boolean on;
        private float at;

        Knob(Context c, boolean on) {
            super(c);
            this.on = on;
            at = on ? 1 : 0;
            slide.setDuration(220);
            slide.setInterpolator(Ui.EASE);
            slide.addUpdateListener(a -> {
                at = (float) a.getAnimatedValue();
                invalidate();
            });
        }

        void set(boolean now) {
            on = now;
            slide.cancel();
            slide.setFloatValues(at, now ? 1 : 0);
            slide.start();
        }

        @Override
        protected void onDraw(Canvas c) {
            float h = getHeight(), r = h / 2, gap = Ui.dp(getContext(), 2);
            int mix = android.graphics.Color.argb(Math.round(0x38 + (0xFF - 0x38) * at), Math.round(255 - (255 - 0x86) * at),
                    Math.round(255 - (255 - 0xC2) * at), Math.round(255 * (1 - at)));
            paint.setColor(mix);
            c.drawRoundRect(0, 0, getWidth(), h, r, r, paint);
            paint.setColor(Ui.WHITE);
            c.drawCircle(r + (getWidth() - h) * at, r, r - gap, paint);
        }
    }
}
