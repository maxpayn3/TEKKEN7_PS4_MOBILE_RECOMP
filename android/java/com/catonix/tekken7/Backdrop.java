// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The picture behind the launcher. It drifts slowly, and is soft and darker behind the settings. */
final class Backdrop extends View {
    private static final int FADE_MS = 450;
    private static final double TURN = 2 * Math.PI / 1000;

    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint shade = new Paint();
    private final Matrix matrix = new Matrix();
    private final List<View> glass = new ArrayList<>();
    private final boolean moves = Ui.moves();
    private final long start = SystemClock.uptimeMillis();
    private Pictures now, before;
    private long fadeStart, softStart;
    private float softFrom, softTo;
    private int wanted = -1;

    Backdrop(Context c) {
        super(c);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** The view shows this picture through itself, so it is drawn again whenever the picture moves. */
    void over(View v) {
        glass.add(v);
    }

    void show(int picture, boolean soft) {
        long t = SystemClock.uptimeMillis();
        float to = soft ? 1 : 0;
        if (to != softTo) {
            softFrom = softness(t);
            softTo = to;
            softStart = t;
        }
        if (picture != wanted) {
            wanted = picture;
            loader.execute(() -> {
                Pictures p = Pictures.load(getContext(), picture, true);
                post(() -> {
                    if (p == null || picture != wanted) return;
                    before = now;
                    now = p;
                    fadeStart = SystemClock.uptimeMillis();
                    changed();
                });
            });
        }
        changed();
    }

    void close() {
        loader.shutdownNow();
    }

    /** The movement is too slow for more pictures a second than this to be seen. */
    private static final long STEP_MS = 16;
    private final Pace pace = new Pace(getContext());
    private final Runnable step = this::changed;

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        pace.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        pace.stop();
    }

    private void changed() {
        invalidate();
        for (View v : glass) if (v.isShown()) v.invalidate();
    }

    private float ease(long since, long t) {
        return moves ? Ui.EASE.getInterpolation(Math.min(1f, (t - since) / (float) FADE_MS)) : 1;
    }

    private float softness(long t) {
        return softFrom + (softTo - softFrom) * ease(softStart, t);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        shade.setShader(new LinearGradient(0, 0, 0, h,
                new int[] {0x66000000, 0x00000000, 0x000B0608, 0xEB0B0608}, new float[] {0, 0.24f, 0.4f, 0.97f},
                Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        long t = SystemClock.uptimeMillis();
        c.drawColor(Ui.NIGHT);
        float soft = softness(t), in = ease(fadeStart, t);
        if (before != null && in < 1) picture(c, before, 1, soft, t);
        else before = null;
        if (now != null) picture(c, now, in, soft, t);
        shade.setAlpha(Math.round(255 * (1 - soft)));
        c.drawRect(0, 0, getWidth(), getHeight(), shade);
        c.drawColor(Math.round(0x82 * soft) << 24);
        if (moves && hasWindowFocus()) {
            removeCallbacks(step);
            postDelayed(step, pace.next(STEP_MS));
        }
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) changed();
    }

    private void picture(Canvas c, Pictures p, float alpha, float soft, long t) {
        if (soft < 1) {
            lay(p, p.sharp, t);
            paint.setAlpha(Math.round(255 * alpha));
            c.drawBitmap(p.sharp, matrix, paint);
        }
        if (soft > 0) {
            lay(p, p.soft, t);
            paint.setAlpha(Math.round(255 * alpha * soft));
            c.drawBitmap(p.soft, matrix, paint);
        }
    }

    private void lay(Pictures p, android.graphics.Bitmap b, long t) {
        double s = moves ? (t - start) * TURN : 0;
        float d = getResources().getDisplayMetrics().density;
        p.place(b, getWidth(), getHeight(), 1.06f + 0.02f * (float) Math.sin(s / 41),
                (float) (14 * Math.sin(s / 53)) * d, (float) (7 * Math.sin(s / 37)) * d, matrix);
    }

    /** What glass over this view shows. The canvas must start at this view's corner. */
    void drawSoft(Canvas c) {
        long t = SystemClock.uptimeMillis();
        float in = ease(fadeStart, t);
        if (before != null && in < 1) picture(c, before, 1, 1, t);
        if (now != null) picture(c, now, in, 1, t);
    }
}
