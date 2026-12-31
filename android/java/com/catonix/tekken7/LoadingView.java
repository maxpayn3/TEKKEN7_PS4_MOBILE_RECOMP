// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Covers the time between Play and the game's first picture, which is about half a minute of black.
 * The app's pictures move slowly and turn into each other. It leaves by itself once the game shows
 * something, and a touch can send it away a little earlier.
 */
@SuppressLint("ViewConstructor")
final class LoadingView extends View {
    private static final long EACH_MS = 7000, FADE_MS = 1100, LEAVE_MS = 600, LOOK_MS = 400;
    /** A game that stays dark after its first picture is shown as it is after this time. */
    private static final long LONGEST_DARK_MS = 25_000;
    /** Before the game's first picture a touch does nothing for this long: there is only black behind. */
    private static final long TOUCH_AFTER_MS = 60_000;
    /** 30 pictures a second are enough for slow movement, and leave more of the phone to the game. */
    private static final long STEP_MS = 33;
    private static final float[][] WAY = {{1, 0.2f}, {-1, 0.3f}, {0.3f, -1}, {0.8f, -0.5f}};

    private final File status;
    private final SurfaceView game;
    private final HandlerThread thread = new HandlerThread("loading");
    private final Handler worker;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint shade = new Paint(), text = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private final Bitmap logo;
    private final Pace pace;
    private final boolean moves = Ui.moves();
    private final long start = SystemClock.uptimeMillis();
    private Pictures now, next;
    private long shownAt;
    private volatile long firstPictureAt;
    private int number;
    private boolean asked, done;
    private volatile boolean leaving;

    LoadingView(Context c, File status, SurfaceView game) {
        super(c);
        this.status = status;
        this.game = game;
        pace = new Pace(c);
        logo = android.graphics.BitmapFactory.decodeResource(getResources(),
                getResources().getIdentifier("logo", "drawable", c.getPackageName()));
        text.setColor(Ui.WHITE);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeCap(Paint.Cap.ROUND);
        setContentDescription("Loading");
        thread.start();
        worker = new Handler(thread.getLooper());
        ask(0);
        worker.postDelayed(this::look, LOOK_MS);
    }

    private void ask(int which) {
        asked = true;
        worker.post(() -> {
            Pictures p = Pictures.load(getContext(), which, false);
            post(() -> {
                asked = false;
                if (p == null || leaving) return;
                if (now == null) {
                    now = p;
                    shownAt = SystemClock.uptimeMillis();
                } else {
                    next = p;
                }
                invalidate();
            });
        });
    }

    // --- when the game is there ------------------------------------------------------------------

    /** Runs on the worker: waits for the game's first picture, then for one that isn't black. */
    private void look() {
        if (leaving) return;
        if (firstPictureAt == 0 && hasFirstPicture()) firstPictureAt = SystemClock.uptimeMillis();
        if (firstPictureAt != 0) {
            if (SystemClock.uptimeMillis() - firstPictureAt > LONGEST_DARK_MS) {
                leave("the game stayed dark");
                return;
            }
            Bitmap small = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888);
            try {
                PixelCopy.request(game, small, result -> {
                    if (result == PixelCopy.SUCCESS && isLit(small)) leave("the game's picture is there");
                }, worker);
            } catch (IllegalArgumentException e) {
                // The surface is away just now. The next look comes.
            }
        }
        worker.postDelayed(this::look, LOOK_MS);
    }

    private boolean hasFirstPicture() {
        try {
            return status.isFile() && new String(Files.readAllBytes(status.toPath()), StandardCharsets.UTF_8)
                    .contains("stage=FIRST_FRAME");
        } catch (IOException e) {
            return false;
        }
    }

    /** The small numbers in a corner, for FPS and time, are no picture of the game. */
    private static boolean isLit(Bitmap b) {
        int lit = 0, all = 0;
        for (int y = b.getHeight() / 5; y < b.getHeight() * 4 / 5; y++) {
            for (int x = b.getWidth() / 5; x < b.getWidth() * 4 / 5; x++) {
                int p = b.getPixel(x, y);
                if (Color.red(p) + Color.green(p) + Color.blue(p) > 60) lit++;
                all++;
            }
        }
        return lit * 50 > all;
    }

    /** From any thread. The reason goes in the log that the player can export. */
    private void leave(String why) {
        long now = SystemClock.uptimeMillis();
        worker.post(() -> {
            String line = "loading screen: " + (now - start) / 1000 + " s, " + why + (firstPictureAt == 0 ? ""
                    : ", first picture after " + (firstPictureAt - start) / 1000 + " s") + "\n";
            try {
                Files.write(new File(status.getParentFile(), "loading.txt").toPath(), line.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                // Only a note for the log.
            }
        });
        post(this::goAway);
    }

    private void goAway() {
        if (leaving) return;
        leaving = true;
        animate().alpha(0).setDuration(moves ? LEAVE_MS : 0).withEndAction(this::end).start();
    }

    private void end() {
        if (done) return;
        done = true;
        thread.quitSafely();
        now = next = null;
        if (getParent() != null) ((ViewGroup) getParent()).removeView(this);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        pace.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        pace.stop();
        leaving = true;
        thread.quitSafely();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        boolean late = SystemClock.uptimeMillis() - start > TOUCH_AFTER_MS;
        if (e.getActionMasked() == MotionEvent.ACTION_UP && (late || firstPictureAt != 0)) leave("a touch");
        return true;
    }

    // --- what it shows ---------------------------------------------------------------------------

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        shade.setShader(new LinearGradient(0, h * 0.58f, 0, h, 0x000B0608, 0xD90B0608, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        long t = SystemClock.uptimeMillis();
        c.drawColor(Ui.NIGHT);
        if (now != null) {
            long age = t - shownAt;
            if (age > EACH_MS && next == null && !asked) ask((number + 1) % Pictures.COUNT);
            boolean turning = age > EACH_MS && next != null;
            if (turning && !fading) {
                fading = true;
                fadeStart = t;
            }
            picture(c, now, number, shownAt, t, number == 0 ? Math.min(1, age / (float) FADE_MS) : 1);
            if (fading) {
                float in = Math.min(1, (t - fadeStart) / (float) FADE_MS);
                picture(c, next, number + 1, fadeStart, t, in);
                if (in >= 1) {
                    now = next;
                    next = null;
                    number++;
                    shownAt = fadeStart;
                    fading = false;
                }
            }
        }
        c.drawRect(0, getHeight() * 0.58f, getWidth(), getHeight(), shade);
        words(c, t);
        if (!leaving || getAlpha() > 0) postInvalidateDelayed(pace.next(moves ? STEP_MS : 250));
    }

    private boolean fading;
    private long fadeStart;

    private void picture(Canvas c, Pictures p, int nth, long since, long t, float alpha) {
        float k = moves ? Math.min(1.2f, (t - since) / (float) (EACH_MS + FADE_MS)) : 0;
        float d = getResources().getDisplayMetrics().density;
        float[] way = WAY[nth % WAY.length];
        p.place(p.sharp, getWidth(), getHeight(), 1.07f + 0.07f * k, way[0] * (k - 0.5f) * 26 * d,
                way[1] * (k - 0.5f) * 18 * d, matrix);
        paint.setAlpha(Math.round(255 * alpha));
        c.drawBitmap(p.sharp, matrix, paint);
    }

    private void words(Canvas c, long t) {
        float d = getResources().getDisplayMetrics().density, side = 44 * d, base = getHeight() - 42 * d;
        paint.setAlpha(255);
        c.drawBitmap(logo, null, new RectF(side, base - 14 * d, side + 28 * d, base + 14 * d), paint);
        text.setTypeface(Ui.font(getContext(), Ui.SEMIBOLD));
        text.setTextSize(15 * d);
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText("Catonix", side + 38 * d, base + 5.3f * d, text);

        float x = getWidth() - side - 11 * d;
        text.setTypeface(Ui.font(getContext(), Ui.BOLD));
        text.setTextSize(22 * d);
        text.setTextAlign(Paint.Align.RIGHT);
        c.drawText("Loading", x - 24 * d, base + 7.8f * d, text);
        ring.setStrokeWidth(3 * d);
        ring.setColor(0x44FFFFFF);
        c.drawCircle(x, base, 9.5f * d, ring);
        ring.setColor(Ui.WHITE);
        float turn = (t - start) % 1100 / 1100f * 360;
        c.drawArc(x - 9.5f * d, base - 9.5f * d, x + 9.5f * d, base + 9.5f * d, turn, 90, false, ring);
    }
}
