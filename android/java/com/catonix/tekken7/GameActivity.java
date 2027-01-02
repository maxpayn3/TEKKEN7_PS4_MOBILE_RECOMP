// SPDX-License-Identifier: GPL-2.0-or-later
// The hosting pattern (own process, SDLActivity, kill on finish) follows KytyPS5-Android (GPL-2.0).
package com.catonix.tekken7;

import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.provider.DocumentsContract;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.libsdl.app.CatonixVirtualPad;
import org.libsdl.app.SDLActivity;

/** Runs the PS4 core full screen. SDL owns the surface, the input and the native main thread. */
public final class GameActivity extends SDLActivity {
    static final String EXTRA_ROOT = "root", EXTRA_SOURCE = "source", EXTRA_TREE = "tree";

    private Map<String, String> pickedFiles;
    private Uri pickedTree;

    /**
     * Called by the core for a game folder that has no path, with a file's name inside it. Returns a
     * descriptor that the core closes, or a negative errno.
     */
    @SuppressWarnings("unused")
    public int openGameFile(String name) {
        try {
            if (pickedFiles == null) pickedFiles = PickedTree.readIndex(Prefs.mirrorIndex(this));
            String id = pickedFiles.get(name);
            if (id == null) return -OsConstants.ENOENT;
            ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(
                    DocumentsContract.buildDocumentUriUsingTree(pickedTree, id), "r");
            return fd == null ? -OsConstants.EIO : fd.detachFd();
        } catch (IOException | RuntimeException e) {
            // Not the message: it can hold the file's name.
            Log.w("CATONIX", "a game file could not be opened: " + e.getClass().getSimpleName());
            return -OsConstants.EIO;
        }
    }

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
        env("CATONIX_PLAY_PRESSED_MS", String.valueOf(SystemClock.elapsedRealtime()));
        env("CATONIX_NATIVE_LIB_DIR", getApplicationInfo().nativeLibraryDir);
        env("BACHATA_CRASH_REGISTERS", "1");
        env("CATONIX_CAREFUL_DRAWING", prefs.carefulDrawing() ? "1" : "0");
        env("CATONIX_SAVE_TRAFFIC", prefs.saveTraffic() ? "1" : "0");
        env("CATONIX_QUICK_PROGRAMS", prefs.quickPrograms() ? "1" : "0");
        env("CATONIX_FRAME_SKIP", prefs.frameSkip() ? "1" : "0");
        env("CATONIX_LOCK_30", prefs.lock30() ? "1" : "0");
        env("CATONIX_BIG_CORES", prefs.bigCores() ? "1" : "0");
        env("CATONIX_PLAIN_STAGE", prefs.stage() >= 2 ? "1" : "0");
        env("CATONIX_SCENE_LINES", prefs.sceneLines());
        env("CATONIX_GAME_SETTINGS", Prefs.settingsDir(this).getPath());
        File converted = NativeConverter.folder(this);
        // The core has the converter make what is missing there, before the game's first picture.
        env("CATONIX_CONVERTED_DIR", prefs.convertedCode() && (converted.isDirectory() || converted.mkdirs())
                ? converted.getPath() : "");
        env("CATONIX_FEX_TSO", prefs.fastCpu() ? "0" : "1");
        env("CATONIX_GAME_SOURCE", String.valueOf(getIntent().getStringExtra(EXTRA_SOURCE)));
        env("CATONIX_GAME_ROOT", String.valueOf(getIntent().getStringExtra(EXTRA_ROOT)));
        String tree = getIntent().getStringExtra(EXTRA_TREE);
        if (tree != null) {
            pickedTree = Uri.parse(tree);
            env("CATONIX_GAME_MIRROR", getIntent().getStringExtra(EXTRA_ROOT));
        }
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
        ViewGroup.LayoutParams whole = new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        if (prefs.touch()) {
            touchPad = new TouchPadView(this, prefs.padKind(), prefs.padLayout(prefs.padKind()), false);
            touchPad.haptics(prefs.haptics());
            addContentView(touchPad, whole);
        }
        loading = new LoadingView(this, Prefs.statusFile(this), mSurface);
        addContentView(loading, whole);
    }

    /** The manifest already fixes landscape. SDL would let its resizable window turn to portrait. */
    @Override
    public void setOrientationBis(int w, int h, boolean resizable, String hint) {
    }

    private TouchPadView touchPad;
    private LoadingView loading;

    private static boolean isFromController(android.view.InputEvent event) {
        return event.isFromSource(android.view.InputDevice.SOURCE_GAMEPAD)
                || event.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK);
    }

    @Override
    public boolean dispatchGenericMotionEvent(android.view.MotionEvent event) {
        if (touchPad != null && isFromController(event)) touchPad.hideForController();
        return super.dispatchGenericMotionEvent(event);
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
        if (touchPad != null && isFromController(event)) touchPad.hideForController();
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        askQuit();
    }

    private void askQuit() {
        new Popup(this, "Close the game?")
                .button("Close", false, this::finish)
                .button("Keep playing", true, null)
                .onClosed(this::immersive)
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
