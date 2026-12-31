// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import java.io.IOException;
import java.io.InputStream;

/** One of the app's four pictures, sharp and softened, and how it lies on a screen. */
final class Pictures {
    static final int MASK = 0, CLASH = 1, DEVIL = 2, LAVA = 3, COUNT = 4;
    private static final String[] FILES = {"art_mask.webp", "art_clash.webp", "art_devil.webp", "art_lava.webp"};
    /** Which part stays in view where the screen has another shape, from 0 (left, top) to 1. */
    private static final float[] X = {1f, 0.5f, 0.5f, 0.5f}, Y = {0.18f, 0.32f, 0.12f, 0.7f};

    final int which;
    final Bitmap sharp, soft;

    private Pictures(int which, Bitmap sharp, Bitmap soft) {
        this.which = which;
        this.sharp = sharp;
        this.soft = soft;
    }

    /** Takes a moment, so not on the UI thread. Null when the file can't be read. */
    static Pictures load(Context c, int which, boolean withSoft) {
        try (InputStream in = c.getAssets().open(FILES[which])) {
            Bitmap b = BitmapFactory.decodeStream(in);
            return b == null ? null : new Pictures(which, b, withSoft ? soften(b) : null);
        } catch (IOException | OutOfMemoryError e) {
            return null;
        }
    }

    /** Covers w by h, larger by zoom and moved by dx and dy pixels, for a bitmap of this picture. */
    void place(Bitmap b, float w, float h, float zoom, float dx, float dy, Matrix out) {
        float s = Math.max(w / sharp.getWidth(), h / sharp.getHeight()) * zoom;
        float pw = sharp.getWidth() * s, ph = sharp.getHeight() * s;
        // Never shows what is beside the picture.
        float left = Math.max(w - pw, Math.min(0, (w - pw) * X[which] + dx));
        float top = Math.max(h - ph, Math.min(0, (h - ph) * Y[which] + dy));
        out.setScale(pw / b.getWidth(), ph / b.getHeight());
        out.postTranslate(left, top);
    }

    /** A small copy, blurred three times. Drawn large again, it looks like frosted glass. */
    private static Bitmap soften(Bitmap b) {
        int w = 96, h = Math.max(1, 96 * b.getHeight() / b.getWidth());
        Bitmap half = Bitmap.createScaledBitmap(b, w * 4, h * 4, true);
        Bitmap small = Bitmap.createScaledBitmap(half, w, h, true).copy(Bitmap.Config.ARGB_8888, true);
        int[] from = new int[w * h], to = new int[w * h];
        small.getPixels(from, 0, w, 0, 0, w, h);
        for (int i = 0; i < 3; i++) {
            blur(from, to, w, h, 1, w);
            blur(to, from, h, w, w, 1);
        }
        small.setPixels(from, 0, w, 0, 0, w, h);
        return small;
    }

    /** Along lines of n pixels that are step apart. The lines themselves are next apart. */
    private static void blur(int[] from, int[] to, int n, int lines, int step, int next) {
        final int radius = 3;
        for (int line = 0; line < lines; line++) {
            for (int i = 0; i < n; i++) {
                int r = 0, g = 0, b = 0;
                for (int k = -radius; k <= radius; k++) {
                    int p = from[line * next + Math.max(0, Math.min(n - 1, i + k)) * step];
                    r += p >> 16 & 255;
                    g += p >> 8 & 255;
                    b += p & 255;
                }
                int all = 2 * radius + 1;
                to[line * next + i * step] = 0xFF000000 | r / all << 16 | g / all << 8 | b / all;
            }
        }
    }
}
