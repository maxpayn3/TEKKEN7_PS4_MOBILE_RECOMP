// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.JSONException;
import org.json.JSONObject;

/** What the player chose, and how it reaches the PS4 core. */
final class Prefs {
    /** The size that the 3D picture is drawn at. Text and bars always have the full one. */
    static final String[] SIZES = {"1080p (original)", "900p (a bit faster, sharpened)", "720p (fastest, sharpened)"};
    /** Tekken 7 draws its 3D picture 864 lines high and stretches it itself, so the others are as much smaller. */
    private static final String[] SCENE_LINES = {"0", "720", "640"};

    private final SharedPreferences p;
    private final Context context;

    Prefs(Context context) {
        this.context = context;
        p = context.getSharedPreferences("launcher", Context.MODE_PRIVATE);
    }

    String gameFolder() { return p.getString("folder", ""); }
    void gameFolder(String v) { p.edit().putString("folder", v).apply(); }
    /** The folder as Android's picker gave it. Empty when only a path was set. */
    String gameTree() { return p.getString("tree", ""); }
    void gameTree(String v) { p.edit().putString("tree", v).apply(); }
    boolean testPicker() { return p.getBoolean("test_picker", false); }
    void testPicker(boolean v) { p.edit().putBoolean("test_picker", v).apply(); }
    /** How the folder was read last time, for the log. */
    String sourceNote() { return p.getString("source_note", ""); }
    void sourceNote(String v) { p.edit().putString("source_note", v).apply(); }
    String driver() { return p.getString("driver", ""); }
    void driver(String v) { p.edit().putString("driver", v).apply(); }
    int size() { return Math.min(p.getInt("picture_size", 0), SIZES.length - 1); }
    void size(int v) { p.edit().putInt("picture_size", v).apply(); }
    String sceneLines() { return SCENE_LINES[size()]; }
    boolean fastCpu() { return p.getBoolean("fast_cpu", false); }
    void fastCpu(boolean v) { p.edit().putBoolean("fast_cpu", v).apply(); }
    /** Plays with the code that ConvertActivity made. */
    boolean convertedCode() { return p.getBoolean("converted_code", false); }
    void convertedCode(boolean v) { p.edit().putBoolean("converted_code", v).apply(); }
    /** Leaves out the shortcuts that make drawing faster. */
    boolean carefulDrawing() { return p.getBoolean("careful_drawing", false); }
    void carefulDrawing(boolean v) { p.edit().putBoolean("careful_drawing", v).apply(); }
    /** Keeps pictures in the graphics chip's own memory where it can. The picture stays the same. */
    boolean saveTraffic() { return p.getBoolean("save_traffic", true); }
    void saveTraffic(boolean v) { p.edit().putBoolean("save_traffic", v).apply(); }
    /** Off by default: the picture should be the same, but no match has shown it yet. */
    boolean quickPrograms() { return p.getBoolean("quick_programs", false); }
    void quickPrograms(boolean v) { p.edit().putBoolean("quick_programs", v).apply(); }
    /** Draws only every second frame of a match, while the game computes all of them. */
    boolean frameSkip() { return p.getBoolean("frame_skip", false); }
    void frameSkip(boolean v) { p.edit().putBoolean("frame_skip", v).apply(); }
    /** Holds a match at 30 frames a second, so that the phone heats up less. */
    boolean lock30() { return p.getBoolean("lock_30", false); }
    void lock30(boolean v) { p.edit().putBoolean("lock_30", v).apply(); }
    /** Keeps the game's busiest threads on the fast cores, also when the phone is hot. */
    boolean bigCores() { return p.getBoolean("big_cores", true); }
    void bigCores(boolean v) { p.edit().putBoolean("big_cores", v).apply(); }
    /** Which of GameSettings.LEVELS the player wants. Older versions kept a faster one under "picture". */
    int picture() { return Math.min(p.getInt("picture_level", GameSettings.DEFAULT_LEVEL), GameSettings.LEVELS.length - 1); }
    void picture(int v) { p.edit().putInt("picture_level", v).apply(); }
    /** Background quality, one of GameSettings.STAGES. 0.1.108 had only the first two and a switch. */
    int stage() {
        int old = p.getBoolean("light_stage", false) ? 1 : 0;
        return Math.max(0, Math.min(p.getInt("stage_level", old), GameSettings.STAGES.length - 1));
    }
    void stage(int v) { p.edit().putInt("stage_level", v).apply(); }
    /** What the last start really used, for the log. */
    String pictureNote() { return p.getString("picture_note", ""); }

    /**
     * Writes the game's settings file for the next start. Leaves it out once when the last run read
     * it and showed no picture, so that a bad setting can't lock the player out.
     */
    void writeGameSettings(String lastStatus) throws IOException {
        boolean leaveOut = GameSettings.stoppedLastRun(lastStatus);
        String text = leaveOut ? "" : GameSettings.text(picture(), stage());
        File file = new File(settingsDir(context), "engine.ini");
        Files.createDirectories(settingsDir(context).toPath());
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        p.edit().putString("picture_note", GameSettings.LEVELS[picture()]
                + ", background " + GameSettings.shortStage(stage()).toLowerCase(java.util.Locale.ROOT)
                + (leaveOut ? ", left out: the run before showed no picture" : "")).commit(); // the game runs in a process of its own
    }

    boolean fps() { return p.getBoolean("fps", true); }
    void fps(boolean v) { p.edit().putBoolean("fps", v).apply(); }
    boolean touch() { return p.getBoolean("touch", true); }
    void touch(boolean v) { p.edit().putBoolean("touch", v).apply(); }

    /** The run after which the player was asked for a report, by the time of its status file. */
    long askedAbout() { return p.getLong("asked_about", 0); }
    void askedAbout(long v) { p.edit().putLong("asked_about", v).apply(); }
    /** Which touch layout is in use. */
    PadLayout.Kind padKind() { return PadLayout.Kind.values()[Math.min(p.getInt("pad_kind", PadLayout.Kind.FIGHTER.ordinal()), 1)]; }
    void padKind(PadLayout.Kind v) { p.edit().putInt("pad_kind", v.ordinal()).commit(); } // the game runs in a process of its own
    /** Where the player put the buttons of a layout, see PadLayout. Empty for the standard. */
    String padLayout(PadLayout.Kind kind) { return p.getString(layoutKey(kind), ""); }
    void padLayout(PadLayout.Kind kind, String v) { p.edit().putString(layoutKey(kind), v).commit(); }
    private static String layoutKey(PadLayout.Kind kind) { return "pad_layout_" + kind.name().toLowerCase(java.util.Locale.ROOT); }
    boolean haptics() { return p.getBoolean("haptics", true); }
    void haptics(boolean v) { p.edit().putBoolean("haptics", v).commit(); }

    /** XDG_DATA_HOME of the core; it keeps its own files in shadPS4 below it. */
    static File dataHome(Context c) { return new File(c.getFilesDir(), "core"); }
    static File coreDir(Context c) { return new File(dataHome(c), "shadPS4"); }
    static File settingsDir(Context c) { return new File(c.getFilesDir(), "settings"); }
    static File runDir(Context c) { return new File(c.getFilesDir(), "run"); }
    static File mirrorDir(Context c) { return new File(c.getFilesDir(), "drive/game"); }
    static File mirrorIndex(Context c) { return new File(c.getFilesDir(), "drive/index.txt"); }
    static File statusFile(Context c) { return new File(runDir(c), "status.txt"); }
    static File stdioFile(Context c) { return new File(runDir(c), "stdio.txt"); }

    /** Writes only the keys this app owns; the core keeps its defaults for the rest. */
    void writeCoreConfig() throws IOException {
        File dir = coreDir(context);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
        File file = new File(dir, "config.json");
        JSONObject root = new JSONObject();
        if (file.isFile()) {
            try {
                root = new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            } catch (JSONException e) {
                root = new JSONObject();
            }
        }
        try {
            JSONObject gpu = section(root, "GPU");
            gpu.put("internal_screen_width", 1280);
            gpu.put("internal_screen_height", 720);
            gpu.put("present_mode", "Mailbox");
            JSONObject general = section(root, "General");
            general.put("show_fps_counter", fps());
            general.put("connected_to_network", false);
            general.put("neo_mode", false);
            JSONObject log = section(root, "Log");
            // The core lists every file the game opens. That stays out of logs the player may share.
            log.put("filter", "Kernel.Fs:warning");
            log.put("size_limit", 20L << 20);
        } catch (JSONException e) {
            throw new IOException(e);
        }
        Files.write(file.toPath(), root.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static JSONObject section(JSONObject root, String name) throws JSONException {
        JSONObject o = root.optJSONObject(name);
        if (o == null) {
            o = new JSONObject();
            root.put(name, o);
        }
        return o;
    }
}
