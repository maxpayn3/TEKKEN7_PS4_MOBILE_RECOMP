// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

/** Turns the core's status lines and Android's exit reason into one honest sentence or two. */
final class RunReport {
    // Values of android.app.ApplicationExitInfo, repeated so this class can be tested off a phone.
    static final int REASON_SIGNALED = 2, REASON_LOW_MEMORY = 3, REASON_CRASH = 4,
            REASON_CRASH_NATIVE = 5, REASON_ANR = 6, REASON_USER_REQUESTED = 10;

    private RunReport() {}

    /** True when the app itself failed, not the drive and not the player. */
    static boolean crashed(String status, int reason) {
        String s = "\n" + status;
        if (s.contains("\nerror=DRIVE_LOST") || s.contains("\nerror=GAME_READ_FAILED")
                || s.contains("\nerror=GAME_OPEN_FAILED") || s.contains("\nerror=CONTENT_INVALID")) return false;
        return s.contains("\nerror=CRASH") || s.contains("\nerror=CORE_STOPPED") || reason == REASON_CRASH
                || reason == REASON_CRASH_NATIVE || reason == REASON_ANR || reason == REASON_LOW_MEMORY;
    }

    static String describe(String status, int reason) {
        String s = "\n" + status;
        if (s.contains("\nerror=DRIVER_LOAD_FAILED")) return "The chosen driver didn't load. Pick another one.";
        if (s.contains("\nerror=VULKAN_MISSING")) return "This phone's Vulkan driver couldn't be opened.";
        if (s.contains("\nerror=CONTENT_INVALID")) return "The core refused eboot.bin: it isn't a PS4 program it can read.";
        if (s.contains("\nerror=RESTART_REQUESTED")) return "The game asked to restart itself. This build can't do that yet.";
        if (s.lastIndexOf("\nerror=DRIVE_LOST") > s.lastIndexOf("\nstage=DRIVE_BACK")) {
            return "The pendrive disconnected while the game was running."
                    + "\nPlug it in firmly, then press Play again.";
        }
        if (s.contains("\nerror=GAME_READ_FAILED") || s.contains("\nerror=GAME_OPEN_FAILED")) {
            return "A game file couldn't be read. If the game is on a pendrive, it may have come loose."
                    + "\nSave the logs if you want this looked at.";
        }
        boolean running = s.contains("\nstage=RUNNING");
        boolean frames = s.contains("\nstage=FIRST_FRAME");
        String got = frames ? "The game drew its first picture"
                : running ? "The game's code started, but no picture came"
                : "The core stopped before the game's code started";
        String end;
        if (s.contains("\nerror=CRASH") || s.contains("\nerror=CORE_STOPPED")) {
            // The core stops itself after a fault. Android calls that a signal, not a crash.
            end = ". Then the emulator crashed.";
        } else if (reason == REASON_LOW_MEMORY || reason == REASON_SIGNALED) {
            boolean drive = s.contains("\nstage=SOURCE_USB") || s.contains("\nstage=SOURCE_SD");
            end = reason == REASON_SIGNALED && drive ? ". Android closed it: memory ran out, or the drive came loose."
                    : ". Android closed it, most likely because memory ran out.";
        } else if (reason == REASON_CRASH_NATIVE || reason == REASON_CRASH) {
            end = ". Then it crashed.";
        } else if (reason == REASON_ANR) {
            end = ". Then it stopped responding.";
        } else {
            end = ".";
        }
        return got + end + "\nSave the logs if you want this looked at.";
    }
}
