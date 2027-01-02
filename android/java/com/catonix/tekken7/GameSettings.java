// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * How much of the 3D picture's detail the player gives up for speed. Part of it goes through the
 * settings file that the game looks for in its own Saved folder and never finds on a PS4 disc:
 * every Unreal Engine 4 game reads it over its built-in settings. Tekken 7 takes its effects from
 * there but keeps its own picture size.
 */
final class GameSettings {
    static final String[] LEVELS = {"Original (as on the PS4)", "Fewer effects (faster)", "Fewest effects (fastest)"};
    static final int DEFAULT_LEVEL = 0;

    private GameSettings() {}

    /**
     * What the stage gives up with "Background quality: Low". The engine has no switch of its own for
     * the stage, so this holds only what acts on stage models, stage light and the far picture, and
     * nothing that changes a fighter's model, skin, hair or shine, or the sparks and smoke of a hit.
     * Shadows are the exception: the fighters' own shadows get harder edges too.
     */
    private static final String[] LIGHT_STAGE = {
            "r.StaticMeshLODDistanceScale=2", // simpler models further away; fighters are no static models
            "r.ShadowQuality=2",
            "r.Shadow.MaxResolution=1024",
            "r.Shadow.MaxCSMResolution=1024",
            "r.Shadow.RadiusThreshold=0.06", // small things on the stage throw no shadow
            "r.SSR.Quality=0", // what wet and shiny floors mirror from the picture
            "r.LightShaftQuality=0", // rays of the sun and the lava
            "r.LightFunctionQuality=0", // patterns and flicker in stage lights
            "r.LensFlareQuality=0",
            "r.DepthOfFieldQuality=0", // the far picture stays sharp instead of blurred
            "r.TranslucencyVolumeBlur=0"};

    /** What the player can choose for the stage. The fighters keep their quality in all of them. */
    static final String[] STAGES = {"High (as on the PS4)", "Low (faster)", "Potato (fastest)"};

    /**
     * What "Potato" gives up on top of that. The core draws the surfaces of the stage with one
     * colour for two by two pixels as well, see stage_quality.h. Not here, because a fighter would
     * lose it too: sharper or softer shadows, corner shading, shine, and the detail of particles,
     * which hits are made of.
     */
    private static final String[] PLAIN_STAGE = {
            "r.StaticMeshLODDistanceScale=4",
            "r.ViewDistanceScale=0.4", // small things of the stage leave the picture earlier
            "r.Shadow.RadiusThreshold=0.1",
            "r.Shadow.DistanceScale=0.6", // the sun's shadows only near the fighters, and sharper there
            "r.VolumetricFog=0",
            "foliage.DensityScale=0", // grass and leaves
            "grass.DensityScale=0"};

    /** The file's text, or an empty one when the game keeps its own settings. */
    static String text(int level, int stage) {
        if (level <= 0 && stage <= 0) return "";
        Map<String, String> lines = new LinkedHashMap<>();
        if (stage >= 1) for (String line : LIGHT_STAGE) put(lines, line);
        if (stage >= 2) for (String line : PLAIN_STAGE) put(lines, line);
        // The lower of both wins, and that is the level: it only ever gives up more.
        if (level > 0) {
            boolean fast = level >= 2;
            // At this frame rate these only smear the picture.
            put(lines, "r.MotionBlurQuality=0");
            put(lines, "r.DepthOfFieldQuality=0");
            put(lines, "r.SSR.Quality=0");
            put(lines, "r.LightShaftQuality=0");
            put(lines, "r.TranslucencyVolumeBlur=0");
            put(lines, "r.ShadowQuality=" + (fast ? 1 : 2));
            put(lines, "r.Shadow.MaxResolution=" + (fast ? 512 : 1024));
            if (fast) {
                put(lines, "r.AmbientOcclusionLevels=0");
                put(lines, "r.BloomQuality=2");
                put(lines, "r.Shadow.MaxCSMResolution=512");
                if (stage < 2) put(lines, "r.StaticMeshLODDistanceScale=2");
            }
        }
        StringBuilder b = new StringBuilder();
        lines.forEach((name, value) -> b.append(name).append('=').append(value).append('\n'));
        // The engine applies both sections. The second one outranks what a game sets for a console.
        return "[SystemSettings]\n" + b + "\n[ConsoleVariables]\n" + b;
    }

    static String shortStage(int stage) {
        return STAGES[stage].substring(0, STAGES[stage].indexOf(" ("));
    }

    private static void put(Map<String, String> lines, String line) {
        int at = line.indexOf('=');
        lines.put(line.substring(0, at), line.substring(at + 1));
    }

    /** True where the last run read the file and never came to a picture: it may be to blame. */
    static boolean stoppedLastRun(String status) {
        String s = "\n" + status;
        return s.contains("\nstage=SETTINGS_READ") && !s.contains("\nstage=FIRST_FRAME");
    }
}
