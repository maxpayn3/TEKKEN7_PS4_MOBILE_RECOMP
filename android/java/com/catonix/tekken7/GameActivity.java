// SPDX-License-Identifier: GPL-2.0-or-later
// The hosting pattern (own process, SDLActivity, kill on finish) follows KytyPS5-Android (GPL-2.0).
package com.catonix.tekken7;

import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Process;
import android.system.ErrnoException;
import android.system.Os;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import java.io.File;
import java.util.HashMap;
import java.util.Map;
import org.libsdl.app.CatonixVirtualPad;
import org.libsdl.app.SDLActivity;

/** Runs the PS4 core full screen. SDL owns the surface, the input and the native main thread. */
public final class GameActivity extends SDLActivity {
    static final String EXTRA_ROOT = "root";

    @Override
    protected String[] getLibraries() {
        return new String[] {"SDL3", "main"};
    }

    /**
     * Under an x86 emulator's arm64 translator the core has a C library of its own, with its own
     * environment. So the values are set from the native side too, after SDL and before the core,
     * which reads them while it loads.
     */
    @Override
    public void loadLibraries() {
        System.loadLibrary("SDL3");
        for (Map.Entry<String, String> e : env.entrySet()) nativeSetenv(e.getKey(), e.getValue());
        super.loadLibraries();
    }

    @Override
    protected String[] getArguments() {
        String root = getIntent().getStringExtra(EXTRA_ROOT);
        return new String[] {"--game", root + "/eboot.bin"};
    }

    @Override
    protected void onCreate(Bundle state) {
        // The core reads these while its library loads, so they must be set before super.onCreate.
        Prefs prefs = new Prefs(this);
        env("XDG_DATA_HOME", Prefs.dataHome(this).getPath());
        env("HOME", getFilesDir().getPath());
        env("TMPDIR", getCacheDir().getPath());
        env("CATONIX_STATUS_FILE", Prefs.statusFile(this).getPath());
        env("CATONIX_STDIO_FILE", Prefs.stdioFile(this).getPath());
        env("CATONIX_NATIVE_LIB_DIR", getApplicationInfo().nativeLibraryDir);
        env("BACHATA_CRASH_REGISTERS", "1");
        env("CATONIX_FEX_TSO", prefs.fastCpu() ? "0" : "1");
        env("CATONIX_TEST_NO_DEPTH", prefs.testNoDepth() ? "1" : "0");
        env("CATONIX_NORMAL_MEMORY", prefs.testNormalMemory() ? "1" : "0");
        DriverStore.Driver driver = new DriverStore(getFilesDir()).find(prefs.driver());
        if (driver != null) {
            env("CATONIX_DRIVER_DIR", driver.dir.getPath());
            env("CATONIX_DRIVER_NAME", driver.library);
        }
        // SDL opens a data path of its own; the core changes nothing there.
        File home = Prefs.coreDir(this);
        //noinspection ResultOfMethodCallIgnored
        home.mkdirs();

        super.onCreate(state);
        immersive();
        if (mBrokenLibraries) return;
        CatonixVirtualPad.install();
        if (prefs.touch()) {
            addContentView(new TouchPadView(this), new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
    }

    /** The manifest already fixes landscape. SDL would let its resizable window turn to portrait. */
    @Override
    public void setOrientationBis(int w, int h, boolean resizable, String hint) {
    }

    private final Map<String, String> env = new HashMap<>();

    private void env(String name, String value) {
        env.put(name, value);
        try {
            Os.setenv(name, value, true);
        } catch (ErrnoException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        boolean systemBack = event.getKeyCode() == KeyEvent.KEYCODE_BACK
                && !event.isFromSource(android.view.InputDevice.SOURCE_GAMEPAD);
        if (systemBack) {
            if (event.getAction() == KeyEvent.ACTION_UP) askQuit();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        askQuit();
    }

    private void askQuit() {
        new AlertDialog.Builder(this)
                .setTitle("Close the game?")
                .setPositiveButton("Close", (d, w) -> finish())
                .setNegativeButton("Keep playing", (d, w) -> immersive())
                .show();
    }

    @Override
    protected void onDestroy() {
        boolean leaving = isFinishing();
        super.onDestroy();
        // The core can't be started twice in one process.
        if (leaving) Process.killProcess(Process.myPid());
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) immersive();
    }

    private void immersive() {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowManager.LayoutParams a = getWindow().getAttributes();
        a.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        getWindow().setAttributes(a);
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) {
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            c.hide(WindowInsets.Type.systemBars());
        }
    }
}
