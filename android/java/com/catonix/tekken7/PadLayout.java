// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Where the buttons on the screen are and how large. Plain numbers, so it can be tested without a phone. */
final class PadLayout {
    /** The d-pad and the buttons, by the names under which they are kept. */
    static final String[] NAMES = {"dpad", "cross", "circle", "square", "triangle", "l1", "r1", "l2", "r2",
            "pad", "options"};
    static final int MIN_OPACITY = 20, MAX_OPACITY = 100, DEFAULT_OPACITY = 70;

    /** Middle as parts of the screen's width and height, radius as a part of its height. */
    static final class Spot {
        float x, y, r;

        Spot(float x, float y, float r) {
            this.x = x;
            this.y = y;
            this.r = r;
        }
    }

    final Map<String, Spot> spots = new LinkedHashMap<>();
    int opacity = DEFAULT_OPACITY;

    private PadLayout() {}

    /** The way it is until the player changes it. Aspect is width by height. */
    static PadLayout standard(float aspect) {
        PadLayout l = new PadLayout();
        float side = 0.30f / aspect, step = 0.135f, stepX = step / aspect, shoulder = 0.19f / aspect,
                middle = 0.13f / aspect;
        l.put("dpad", side, 0.69f, 0.21f);
        l.put("cross", 1 - side, 0.69f + step, 0.082f);
        l.put("circle", 1 - side + stepX, 0.69f, 0.082f);
        l.put("square", 1 - side - stepX, 0.69f, 0.082f);
        l.put("triangle", 1 - side, 0.69f - step, 0.082f);
        l.put("l1", shoulder, 0.37f, 0.07f);
        l.put("r1", 1 - shoulder, 0.37f, 0.07f);
        l.put("l2", shoulder, 0.21f, 0.07f);
        l.put("r2", 1 - shoulder, 0.21f, 0.07f);
        l.put("pad", 0.5f - middle, 0.92f, 0.05f);
        l.put("options", 0.5f + middle, 0.92f, 0.05f);
        return l;
    }

    private void put(String name, float x, float y, float r) {
        spots.put(name, new Spot(x, y, r));
    }

    /** What was kept, on top of the standard. Anything that can't be read stays as it is there. */
    static PadLayout parse(String kept, float aspect) {
        PadLayout l = standard(aspect);
        for (String part : kept.split(";")) {
            String[] pair = part.split("=", 2);
            if (pair.length != 2) continue;
            try {
                if (pair[0].equals("opacity")) {
                    l.opacity = clamp(Integer.parseInt(pair[1]), MIN_OPACITY, MAX_OPACITY);
                    continue;
                }
                Spot spot = l.spots.get(pair[0]);
                String[] n = pair[1].split(",");
                if (spot == null || n.length != 3) continue;
                float x = Float.parseFloat(n[0]), y = Float.parseFloat(n[1]), r = Float.parseFloat(n[2]);
                if (Float.isNaN(x + y + r) || Float.isInfinite(x + y + r)) continue;
                spot.x = x;
                spot.y = y;
                spot.r = r;
                keepOnScreen(spot);
            } catch (NumberFormatException e) {
                // the standard is fine
            }
        }
        return l;
    }

    String text() {
        StringBuilder s = new StringBuilder("opacity=").append(opacity);
        for (Map.Entry<String, Spot> e : spots.entrySet()) {
            Spot spot = e.getValue();
            s.append(String.format(Locale.ROOT, ";%s=%.4f,%.4f,%.4f", e.getKey(), spot.x, spot.y, spot.r));
        }
        return s.toString();
    }

    void move(String name, float x, float y) {
        Spot spot = spots.get(name);
        spot.x = x;
        spot.y = y;
        keepOnScreen(spot);
    }

    void resize(String name, float factor) {
        Spot spot = spots.get(name);
        spot.r *= factor;
        keepOnScreen(spot);
    }

    void fade(int by) {
        opacity = clamp(opacity + by, MIN_OPACITY, MAX_OPACITY);
    }

    /** The one at this place, or the nearest that a finger may have meant. Null when there is none. */
    String at(float x, float y, float aspect) {
        String best = null;
        double least = 1.4;
        for (Map.Entry<String, Spot> e : spots.entrySet()) {
            Spot s = e.getValue();
            double away = Math.hypot((x - s.x) * aspect, y - s.y) / s.r;
            if (away < least) {
                least = away;
                best = e.getKey();
            }
        }
        return best;
    }

    private static void keepOnScreen(Spot s) {
        s.x = Math.max(0.01f, Math.min(0.99f, s.x));
        s.y = Math.max(0.02f, Math.min(0.98f, s.y));
        s.r = Math.max(0.035f, Math.min(0.32f, s.r));
    }

    private static int clamp(int v, int low, int high) {
        return Math.max(low, Math.min(high, v));
    }
}
