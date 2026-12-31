// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.FrameMetrics;
import android.view.Window;

/**
 * Keeps a moving picture from taking the phone's power away from the game. It reads how long the
 * window's last frames took, and puts the next one further away when they are heavy.
 */
final class Pace implements Window.OnFrameMetricsAvailableListener {
    /** A healthy frame is done within this, its wait for the screen included. */
    private static final float FINE_MS = 16;
    private static final int REST = 4;
    private static final long LONGEST_MS = 1000;

    private final Window window;
    private boolean on;
    private float cost;

    Pace(Context c) {
        window = c instanceof Activity ? ((Activity) c).getWindow() : null;
    }

    void start() {
        if (window == null || on) return;
        on = true;
        window.addOnFrameMetricsAvailableListener(this, new Handler(Looper.getMainLooper()));
    }

    void stop() {
        if (!on) return;
        on = false;
        window.removeOnFrameMetricsAvailableListener(this);
    }

    @Override
    public void onFrameMetricsAvailable(Window w, FrameMetrics m, int dropped) {
        // The first frame of a window also lays everything out.
        if (m.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1) return;
        took(m.getMetric(FrameMetrics.TOTAL_DURATION) / 1e6f);
    }

    void took(float ms) {
        cost += (Math.min(ms, 500) - cost) * 0.25f;
    }

    /** Milliseconds until the next frame, when a phone that has time to spare would take step. */
    long next(long step) {
        return Math.min(LONGEST_MS, step + (long) (Math.max(0, cost - FINE_MS) * REST));
    }
}
