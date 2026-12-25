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
    static final String[] RESOLUTIONS = {"960x540", "1280x720", "1600x900", "1920x1080"};
    // 960x540 first: the game is heavy and every pixel costs speed on a phone.
    static final int DEFAULT_RESOLUTION = 0;

    private final SharedPreferences p;
    private final Context context;

    Prefs(Context context) {
        this.context = context;
        p = context.getSharedPreferences("launcher", Context.MODE_PRIVATE);
    }

    String gameFolder() { return p.getString("folder", ""); }
    void gameFolder(String v) { p.edit().putString("folder", v).apply(); }
    String driver() { return p.getString("driver", ""); }
    void driver(String v) { p.edit().putString("driver", v).apply(); }
    int resolution() { return Math.min(p.getInt("resolution", DEFAULT_RESOLUTION), RESOLUTIONS.length - 1); }
    void resolution(int v) { p.edit().putInt("resolution", v).apply(); }
    boolean fastCpu() { return p.getBoolean("fast_cpu", false); }
    void fastCpu(boolean v) { p.edit().putBoolean("fast_cpu", v).apply(); }
    boolean fps() { return p.getBoolean("fps", true); }
    void fps(boolean v) { p.edit().putBoolean("fps", v).apply(); }
    boolean touch() { return p.getBoolean("touch", true); }
    void touch(boolean v) { p.edit().putBoolean("touch", v).apply(); }
    boolean testNoDepth() { return p.getBoolean("test_no_depth", false); }
    void testNoDepth(boolean v) { p.edit().putBoolean("test_no_depth", v).apply(); }
    boolean testNormalMemory() { return p.getBoolean("test_normal_memory", false); }
    void testNormalMemory(boolean v) { p.edit().putBoolean("test_normal_memory", v).apply(); }

    /** XDG_DATA_HOME of the core; it keeps its own files in shadPS4 below it. */
    static File dataHome(Context c) { return new File(c.getFilesDir(), "core"); }
    static File coreDir(Context c) { return new File(dataHome(c), "shadPS4"); }
    static File runDir(Context c) { return new File(c.getFilesDir(), "run"); }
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
        String[] size = RESOLUTIONS[resolution()].split("x");
        try {
            JSONObject gpu = section(root, "GPU");
            gpu.put("internal_screen_width", Integer.parseInt(size[0]));
            gpu.put("internal_screen_height", Integer.parseInt(size[1]));
            gpu.put("present_mode", "Mailbox");
            JSONObject general = section(root, "General");
            general.put("show_fps_counter", fps());
            general.put("connected_to_network", false);
            general.put("neo_mode", false);
            JSONObject log = section(root, "Log");
            // The core lists every file the game opens. That stays out of logs the player may share.
            // Memory-map and audio-decoder lines are tens of thousands per load and push the useful
            // part of the log past its size limit, so only their warnings and errors are kept.
            log.put("filter", "Kernel.Fs:warning Kernel.Vmm:warning Lib.Ajm:warning");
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
