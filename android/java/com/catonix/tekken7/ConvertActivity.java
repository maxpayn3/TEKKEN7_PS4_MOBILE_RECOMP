// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.net.Uri;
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
    private Button close;
    private volatile boolean running;
    private NativeConverter converter;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        converter = NativeConverter.of(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        page.setPadding(pad, pad * 2, pad, pad * 2);
        page.addView(text("PS4 code to phone code", 22, 0xFF97D700));
        state = text("Looking at the game folder…", 17, Color.WHITE);
        page.addView(state);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        page.addView(bar);
        close = new Button(this);
        close.setAllCaps(false);
        close.setText("Stop");
        close.setOnClickListener(v -> {
            if (running) converter.stop();
            else finish();
        });
        page.addView(close);
        details = text("", 13, 0xFFB9C2B4);
        details.setTextIsSelectable(true);
        page.addView(details);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF101310);
        scroll.addView(page);
        setContentView(scroll);
        running = true;
        new Thread(this::work, "convert").start();
    }

    @Override
    protected void onDestroy() {
        if (isFinishing() && running) converter.stop();
        super.onDestroy();
    }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.START);
        t.setPadding(0, 16, 0, 16);
        return t;
    }

    private void work() {
        String result, report = "";
        try {
            File folder = NativeConverter.folder(this);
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
                    + "\"Play with the converted code\" on the main page.";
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
                && !name.endsWith(".stops") && !name.equals("report.txt"));
        if (files != null) for (File f : files) DriverStore.delete(f);
    }

    private void say(String s) {
        runOnUiThread(() -> state.setText(s));
    }

    private String convert(IntConsumer progress) throws IOException {
        Prefs prefs = new Prefs(this);
        GameSource source = GameSource.find(this, prefs);
        if (!source.check.canStart()) throw new IOException(source.check.describe());
        File out = NativeConverter.code(this);
        if (source.way != GameSource.Way.USB_PICKER) {
            return converter.convert(new File(source.check.root, "eboot.bin"), out, progress);
        }
        String inside = source.check.inside;
        try (InputStream in = new PickedTree(this, Uri.parse(prefs.gameTree()))
                .open(inside.isEmpty() ? "eboot.bin" : inside + "/eboot.bin")) {
            return converter.convert(in, out, progress);
        }
    }
}
