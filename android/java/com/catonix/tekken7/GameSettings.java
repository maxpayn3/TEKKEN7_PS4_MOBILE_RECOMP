// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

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

    /** The file's text, or an empty one when the game keeps its own settings. */
    static String text(int level) {
        if (level <= 0) return "";
        boolean fast = level >= 2;
        // At this frame rate these only smear the picture.
        String lines = "r.MotionBlurQuality=0\n"
                + "r.DepthOfFieldQuality=0\n"
                + "r.SSR.Quality=0\n"
                + "r.LightShaftQuality=0\n"
                + "r.TranslucencyVolumeBlur=0\n"
                + "r.ShadowQuality=" + (fast ? 1 : 2) + "\n"
                + "r.Shadow.MaxResolution=" + (fast ? 512 : 1024) + "\n";
        if (fast) {
            lines += "r.AmbientOcclusionLevels=0\n"
                    + "r.BloomQuality=2\n"
                    + "r.Shadow.MaxCSMResolution=512\n"
                    + "r.StaticMeshLODDistanceScale=2\n";
        }
        // The engine applies both sections. The second one outranks what a game sets for a console.
        return "[SystemSettings]\n" + lines + "\n[ConsoleVariables]\n" + lines;
    }

    /** True where the last run read the file and never came to a picture: it may be to blame. */
    static boolean stoppedLastRun(String status) {
        String s = "\n" + status;
        return s.contains("\nstage=SETTINGS_READ") && !s.contains("\nstage=FIRST_FRAME");
    }
}
