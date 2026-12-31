// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Where the buttons on the screen are and how large. Plain numbers, so it can be tested without a phone. */
final class PadLayout {
    /** The two layouts that the player can choose from. */
    enum Kind {
        /** As on a controller. */
        CLASSIC("dpad", "cross", "circle", "square", "triangle", "l1", "r1", "l2", "r2", "pad", "pause"),
        /** Punches over kicks, as on an arcade machine, with a throw of its own. */
        FIGHTER("dpad", "cross", "circle", "square", "triangle", "l1", "r1", "l2", "r2", "throw", "pad", "pause");

        /** The d-pad and the buttons, by the names under which they are kept. */
        final String[] names;

        Kind(String... names) {
            this.names = names;
        }
    }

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
    final Kind kind;
    int opacity = DEFAULT_OPACITY;

    private PadLayout(Kind kind) {
        this.kind = kind;
    }

    /** The way it is until the player changes it. Aspect is width by height. */
    static PadLayout standard(Kind kind, float aspect) {
        PadLayout l = new PadLayout(kind);
        l.put("dpad", 0.30f / aspect, 0.69f, 0.20f);
        if (kind == Kind.CLASSIC) {
            l.right("cross", 0.30f, 0.835f, 0.082f, aspect);
            l.right("circle", 0.155f, 0.69f, 0.082f, aspect);
            l.right("square", 0.445f, 0.69f, 0.082f, aspect);
            l.right("triangle", 0.30f, 0.545f, 0.082f, aspect);
            l.put("l1", 0.19f / aspect, 0.40f, 0.066f);
            l.right("r1", 0.19f, 0.36f, 0.066f, aspect);
            l.put("l2", 0.19f / aspect, 0.25f, 0.066f);
            l.right("r2", 0.35f, 0.36f, 0.066f, aspect);
        } else {
            l.right("cross", 0.505f, 0.845f, 0.09f, aspect);
            l.right("circle", 0.29f, 0.78f, 0.09f, aspect);
            l.right("square", 0.56f, 0.625f, 0.09f, aspect);
            l.right("triangle", 0.345f, 0.56f, 0.09f, aspect);
            l.put("l1", 0.19f / aspect, 0.40f, 0.062f);
            l.right("r1", 0.125f, 0.60f, 0.08f, aspect); // the Rage Art, on the game's standard controls
            l.put("l2", 0.19f / aspect, 0.255f, 0.062f);
            l.right("r2", 0.125f, 0.40f, 0.062f, aspect);
            l.right("throw", 0.72f, 0.88f, 0.068f, aspect);
        }
        l.right("pad", 0.25f, 0.105f, 0.05f, aspect); // the other corner holds the FPS and the time
        l.right("pause", 0.11f, 0.105f, 0.05f, aspect);
        return l;
    }

    /** Measured from the right edge, in screen heights like everything here. */
    private void right(String name, float x, float y, float r, float aspect) {
        put(name, 1 - x / aspect, y, r);
    }

    private void put(String name, float x, float y, float r) {
        spots.put(name, new Spot(x, y, r));
    }

    /** What was kept, on top of the standard. Anything that can't be read stays as it is there. */
    static PadLayout parse(Kind kind, String kept, float aspect) {
        PadLayout l = standard(kind, aspect);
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
