// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

final class DpadMath {
    static final int UP = 1, DOWN = 2, LEFT = 4, RIGHT = 8;

    private DpadMath() {}

    /** Eight equal directions of 45 degrees, with a dead zone in the middle. */
    static int direction(float x, float y, float radius) {
        if (Math.hypot(x, y) < radius * 0.22) return 0;
        int sector = (int) Math.round(Math.toDegrees(Math.atan2(y, x)) / 45.0) & 7;
        switch (sector) {
            case 0: return RIGHT;
            case 1: return RIGHT | DOWN;
            case 2: return DOWN;
            case 3: return DOWN | LEFT;
            case 4: return LEFT;
            case 5: return LEFT | UP;
            case 6: return UP;
            default: return UP | RIGHT;
        }
    }
}
