// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.app.Activity;
import android.os.Bundle;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.function.IntConsumer;

/**
 * Converts the game's own code and shows how it went. It runs in a process of its own, so that a
 * failure takes nothing else down.
 */
public final class ConvertActivity extends Activity {
    private TextView state, details;
    private ProgressBar bar;
    private TextView close;
    private volatile boolean running;
    private NativeConverter converter;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        converter = NativeConverter.of(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dp(this, 64);
        page.setPadding(side, Ui.dp(this, 32), side, Ui.dp(this, 32));
        page.addView(Ui.text(this, "PS4 code to phone code", 32, Ui.BOLD, Ui.WHITE));
        state = Ui.text(this, "Looking at the game folder…", 17, Ui.MEDIUM, Ui.SOFT);
        state.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 18));
        page.addView(state);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.LIME));
        page.addView(bar);
        close = Ui.pill(this, "Stop", true, v -> {
            if (running) converter.stop();
            else finish();
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, Ui.dp(this, 18), 0, Ui.dp(this, 18));
        page.addView(close, p);
        details = Ui.text(this, "", 13, Ui.MEDIUM, Ui.SOFT);
        details.setTextIsSelectable(true);
        page.addView(details);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.NIGHT);
        scroll.addView(page);
        setContentView(scroll);
        Ui.immersive(this);
        running = true;
        new Thread(this::work, "convert").start();
    }

    @Override
    protected void onDestroy() {
        if (isFinishing() && running) converter.stop();
        super.onDestroy();
    }

    private void work() {
        String result, report = "";
        try {
            File folder = NativeConverter.folder(this);
            GameSource source = GameSource.find(this, new Prefs(this));
            if (source.check.canStart() && NativeConverter.isReady(folder, source)) {
                File old = NativeConverter.report(this);
                String counts = old.isFile() ? new String(Files.readAllBytes(old.toPath()), java.nio.charset.StandardCharsets.UTF_8) : "";
                running = false;
                runOnUiThread(() -> {
                    bar.setProgress(1000);
                    state.setText("Already converted. There's nothing to do again.");
                    details.setText(counts);
                    close.setText("Close");
                });
                return;
            }
            clear(folder);
            if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("the app's storage is full");
            // Written first, so that a log says where it stopped if this process dies.
            report = "app " + LogExport.version(this) + "\n";
            NativeConverter.write(this, report + "checking the processor\n");
            say("Checking this phone's processor…");
            File pack = new File(folder, "check.bin");
            try (InputStream in = getAssets().open("native_check.bin")) {
                Files.copy(in, pack.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            try {
                report += converter.check(pack, folder);
            } catch (NativeConverter.Stopped e) {
                throw e;
            } catch (IOException e) {
                // Converting only writes a file, so it can still go on.
                report += "processor check: " + e.getMessage() + "\n";
            }
            NativeConverter.write(this, report + "converting\n");
            say("Converting your game's code…");
            report += convert(done -> runOnUiThread(() -> bar.setProgress(done)));
            result = "Done. The converted code is saved in this app. To use it, switch on "
                    + "\"Play with the converted code\" in Support.";
        } catch (NativeConverter.Stopped e) {
            result = "Stopped. Nothing was saved.";
            report += "stopped\n";
        } catch (IOException | RuntimeException e) {
            result = "Not converted: " + e.getMessage();
            report += "not converted: " + e.getMessage() + "\n";
        }
        clear(NativeConverter.folder(this));
        NativeConverter.write(this, report);
        String last = result, counts = report;
        running = false;
        runOnUiThread(() -> {
            state.setText(last);
            details.setText(counts);
            close.setText("Close");
        });
    }

    /** Removes what a stopped run left half done. */
    private static void clear(File folder) {
        File[] files = folder.listFiles((d, name) -> !name.endsWith(".native") && !name.endsWith(".notes")
                && !name.endsWith(".stops") && !name.endsWith(".holds") && !name.equals("report.txt"));
        if (files != null) for (File f : files) DriverStore.delete(f);
    }

    private void say(String s) {
        runOnUiThread(() -> state.setText(s));
    }

    private String convert(IntConsumer progress) throws IOException {
        Prefs prefs = new Prefs(this);
        GameSource source = GameSource.find(this, prefs);
        if (!source.check.canStart()) throw new IOException(source.check.describe());
        // With the places that earlier runs noted, so that nothing they taught is lost.
        File folder = NativeConverter.folder(this);
        String counts = converter.convertGame(this, source, NativeConverter.Kept.in(folder),
                NativeConverter.code(this), progress);
        NativeConverter.remember(folder, source);
        return counts;
    }
}
