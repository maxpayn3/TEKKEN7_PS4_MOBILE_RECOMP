// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The look that every screen of the app shares: type, colours, glass, focus and press. */
final class Ui {
    static final int NIGHT = 0xFF0B0608, LIME = 0xFF97D700, WHITE = 0xFFFFFFFF, SOFT = 0xC8FFFFFF, INK = 0xFF140C0E;
    static final int MEDIUM = 0, SEMIBOLD = 1, BOLD = 2;
    private static final String[] FONTS = {"InterDisplay-Medium.otf", "InterDisplay-SemiBold.otf", "InterDisplay-Bold.otf"};
    private static final Typeface[] LOADED = new Typeface[FONTS.length];
    static final Interpolator EASE = new PathInterpolator(0.32f, 0.72f, 0f, 1f);
    static final int MOVE_MS = 320;

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static Typeface font(Context c, int weight) {
        if (LOADED[weight] == null) LOADED[weight] = Typeface.createFromAsset(c.getAssets(), FONTS[weight]);
        return LOADED[weight];
    }

    /** False where the player switched animations off in Android's settings. */
    static boolean moves() {
        return ValueAnimator.areAnimatorsEnabled();
    }

    static TextView text(Context c, String s, float size, int weight, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(font(c, weight));
        t.setIncludeFontPadding(false);
        t.setLetterSpacing(size >= 28 ? -0.03f : -0.005f);
        t.setLineSpacing(0, size < 20 ? 1.18f : 1f);
        return t;
    }

    static Drawable icon(Context c, String name, int color) {
        Drawable d = c.getDrawable(c.getResources().getIdentifier("ic_" + name, "drawable", c.getPackageName()));
        d = d.mutate();
        d.setTint(color);
        return d;
    }

    static ImageView iconView(Context c, String name, int color, float size) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(icon(c, name, color));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, size), dp(c, size)));
        return v;
    }

    static ImageView logo(Context c, float size) {
        ImageView v = new ImageView(c);
        v.setImageResource(c.getResources().getIdentifier("logo", "drawable", c.getPackageName()));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, size), dp(c, size)));
        return v;
    }

    /** The cat and the name, the only credit on the start and loading screens. */
    static LinearLayout brand(Context c, float size) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.addView(logo(c, size));
        TextView t = text(c, "Catonix", size * 0.54f, SEMIBOLD, WHITE);
        t.setPadding(dp(c, 10), 0, 0, 0);
        l.addView(t);
        return l;
    }

    static GradientDrawable fill(Context c, int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radius));
        return d;
    }

    /** Shows a controller's or a keyboard's place, and gives under a finger. */
    static void interactive(View v, float radius, int ring, float inset) {
        Context c = v.getContext();
        v.setFocusable(true);
        v.setClickable(true);
        GradientDrawable on = fill(c, 0, radius);
        on.setStroke(dp(c, 2.5f), ring);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_focused}, new InsetDrawable(on, dp(c, inset)));
        v.setForeground(states);
    }

    static void springy(View v) {
        StateListAnimator a = new StateListAnimator();
        a.addState(new int[] {android.R.attr.state_pressed}, scale(v, 0.95f, 90));
        a.addState(new int[] {android.R.attr.state_focused}, scale(v, 1.05f, 160));
        a.addState(new int[0], scale(v, 1f, 200));
        v.setStateListAnimator(a);
    }

    private static Animator scale(View v, float to, int ms) {
        AnimatorSet s = new AnimatorSet();
        s.playTogether(ObjectAnimator.ofFloat(v, View.SCALE_X, to), ObjectAnimator.ofFloat(v, View.SCALE_Y, to));
        s.setDuration(ms);
        s.setInterpolator(EASE);
        return s;
    }

    /** A rounded button with words. The main one is white. */
    static TextView pill(Context c, String label, boolean main, View.OnClickListener onClick) {
        TextView b = text(c, label, 15, SEMIBOLD, main ? INK : WHITE);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 48));
        b.setMinWidth(dp(c, 72));
        b.setPadding(dp(c, 20), 0, dp(c, 20), 0);
        b.setBackground(fill(c, main ? WHITE : 0x24FFFFFF, 24));
        interactive(b, 24, main ? LIME : WHITE, 0);
        springy(b);
        b.setOnClickListener(onClick);
        return b;
    }

    /** The whole screen, without Android's bars. */
    static void immersive(Activity a) {
        a.getWindow().setDecorFitsSystemWindows(false);
        WindowInsetsController c = a.getWindow().getInsetsController();
        if (c == null) return;
        c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        c.hide(WindowInsets.Type.systemBars());
    }

    /** Frosted glass: the softened picture that is behind the view, a dark tint and a thin edge. */
    static final class Glass extends Drawable {
        private final View host;
        private final Backdrop behind;
        private final float radius;
        private final int tint;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shape = new Path();
        private final int[] here = new int[2], there = new int[2];

        /** Behind may be null, then it is only the tint. */
        Glass(View host, Backdrop behind, float radius, int tint) {
            this.host = host;
            this.behind = behind;
            this.radius = dp(host.getContext(), radius);
            this.tint = tint;
            if (behind != null) behind.over(host);
        }

        @Override
        protected void onBoundsChange(android.graphics.Rect b) {
            shape.reset();
            float half = dp(host.getContext(), 0.5f);
            float r = Math.min(radius, Math.min(b.width(), b.height()) / 2f);
            shape.addRoundRect(b.left + half, b.top + half, b.right - half, b.bottom - half, r, r, Path.Direction.CW);
        }

        @Override
        public void draw(Canvas c) {
            if (behind != null) {
                host.getLocationInWindow(here);
                behind.getLocationInWindow(there);
                c.save();
                c.clipPath(shape);
                c.translate(there[0] - here[0], there[1] - here[1]);
                behind.drawSoft(c);
                c.restore();
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(tint);
            c.drawPath(shape, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(host.getContext(), 1));
            paint.setColor(0x26FFFFFF);
            c.drawPath(shape, paint);
        }

        @Override
        public void setAlpha(int alpha) {}

        @Override
        public void setColorFilter(ColorFilter f) {}

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
