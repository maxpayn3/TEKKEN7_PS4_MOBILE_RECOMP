// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ApplicationExitInfo;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** The test launcher: one screen with what a test run needs. */
public final class MainActivity extends Activity {
    private static final int PICK_FOLDER = 1, PICK_DRIVER = 2;
    private static final int LIME = 0xFF97D700, BACK = 0xFF101310, CARD = 0xFF1C211B, SOFT = 0xFFB9C2B4;

    private Prefs prefs;
    private DriverStore drivers;
    private TextView game, lastRun;
    private Button play;
    private Spinner driverBox;
    private GameCheck check;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new Prefs(this);
        drivers = new DriverStore(getFilesDir());
        setContentView(build());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private View build() {
        LinearLayout page = column();
        page.setPadding(dp(20), dp(20), dp(20), dp(28));

        TextView head = text(Game.NAME.toUpperCase(java.util.Locale.ROOT) + "  ·  CATONIX", 24, LIME);
        head.setTypeface(null, android.graphics.Typeface.BOLD);
        page.addView(head);
        page.addView(text("Test build " + LogExport.version(this) + ". Uses your own PS4 files, on this phone only.", 13, SOFT));

        LinearLayout folder = card(page, "Game folder");
        game = text("", 15, Color.WHITE);
        folder.addView(game);
        folder.addView(button("Pick folder", false, v -> pickFolder()));

        LinearLayout graphics = card(page, "Graphics");
        graphics.addView(text("Driver", 13, SOFT));
        driverBox = new Spinner(this);
        graphics.addView(driverBox);
        graphics.addView(button("Add driver zip", false, v -> pickDriver()));
        graphics.addView(text("Resolution the game is told to use", 13, SOFT));
        Spinner res = new Spinner(this);
        fill(res, java.util.Arrays.asList(Prefs.RESOLUTIONS), prefs.resolution(), prefs::resolution);
        graphics.addView(res);

        LinearLayout test = card(page, "Test settings");
        test.addView(toggle("Show FPS", prefs.fps(), prefs::fps));
        test.addView(toggle("Touch controls", prefs.touch(), prefs::touch));
        test.addView(toggle("Fast CPU mode (quicker, may crash)", prefs.fastCpu(), prefs::fastCpu));
        test.addView(toggle("Test: draw without depth check (wrong overlaps)", prefs.testNoDepth(),
                prefs::testNoDepth));
        test.addView(toggle("Test: old memory limits (uses more memory)", prefs.testNormalMemory(),
                prefs::testNormalMemory));

        play = button("PLAY", true, v -> start());
        page.addView(play);

        LinearLayout last = card(page, "Last run");
        lastRun = text("", 14, Color.WHITE);
        last.addView(lastRun);
        last.addView(button("Save logs to Download", false, v -> saveLogs()));

        page.addView(button("Credits and licences", false, v -> credits()));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BACK);
        scroll.setFillViewport(true);
        scroll.addView(page);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return WindowInsets.CONSUMED;
        });
        return scroll;
    }

    private void refresh() {
        String path = prefs.gameFolder();
        if (path.isEmpty()) {
            check = null;
            game.setText("Pick the folder that holds eboot.bin.");
        } else if (!Environment.isExternalStorageManager()) {
            check = null;
            game.setText("File access is off. Tap Pick folder and allow it.");
        } else {
            check = GameCheck.inspect(new File(path));
            game.setText(check.describe());
        }
        play.setAlpha(check != null && check.canStart() ? 1f : 0.45f);
        refreshDrivers();
        lastRun.setText(describeLastRun());
    }

    private void refreshDrivers() {
        List<DriverStore.Driver> list = drivers.list();
        List<String> names = new ArrayList<>();
        names.add("Phone's own driver");
        int selected = 0;
        for (DriverStore.Driver d : list) {
            names.add(d.label);
            if (d.id.equals(prefs.driver())) selected = names.size() - 1;
        }
        fill(driverBox, names, selected, i -> prefs.driver(i == 0 ? "" : list.get(i - 1).id));
    }

    // --- picking ---------------------------------------------------------------------------------

    private void pickFolder() {
        if (!Environment.isExternalStorageManager()) {
            new AlertDialog.Builder(this)
                    .setTitle("Allow file access")
                    .setMessage("The PS4 core opens your game folder directly, so Android needs you to turn on "
                            + "\"Allow access to manage all files\" for this app. Then tap Pick folder again.\n\n"
                            + "The app has no internet permission and only reads the folder you pick.")
                    .setPositiveButton("Open settings", (d, w) -> startActivity(new Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + getPackageName()))))
                    .setNegativeButton("Not now", null)
                    .show();
            return;
        }
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_FOLDER);
    }

    private void pickDriver() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, PICK_DRIVER);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request == PICK_FOLDER) {
            String path = StoragePath.of(DocumentsContract.getTreeDocumentId(data.getData()));
            if (path == null) {
                toast("Pick a folder in the phone's storage or on an SD card.");
                return;
            }
            prefs.gameFolder(path);
            refresh();
        } else if (request == PICK_DRIVER) {
            try (InputStream in = getContentResolver().openInputStream(data.getData())) {
                if (in == null) throw new IOException("the file could not be opened");
                DriverStore.Driver d = drivers.install(in);
                prefs.driver(d.id);
                refreshDrivers();
                toast("Driver added: " + d.label);
            } catch (IOException e) {
                toast("Driver not added: " + e.getMessage());
            }
        }
    }

    // --- playing ---------------------------------------------------------------------------------

    private void start() {
        if (check == null || !check.canStart()) {
            toast(check == null ? "Pick your game folder first." : check.describe());
            return;
        }
        File run = Prefs.runDir(this);
        DriverStore.delete(run);
        if (!run.mkdirs()) {
            toast("The app's storage is full.");
            return;
        }
        try {
            prefs.writeCoreConfig();
        } catch (IOException e) {
            toast("Settings could not be saved: " + e.getMessage());
            return;
        }
        prefs.gameFolder(check.root.getPath());
        startActivity(new Intent(this, GameActivity.class).putExtra(GameActivity.EXTRA_ROOT, check.root.getPath()));
    }

    /** What really happened, from the core's own status lines and Android's record of the process. */
    private String describeLastRun() {
        String status = "";
        File f = Prefs.statusFile(this);
        try {
            if (f.isFile()) status = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            status = "";
        }
        if (status.isEmpty()) return "No run yet.";
        ApplicationExitInfo exit = LogExport.lastGameExit(this);
        if (exit != null && exit.getTimestamp() < f.lastModified() - 1000) exit = null;
        return RunReport.describe(status, exit == null ? -1 : exit.getReason());
    }

    private void saveLogs() {
        try {
            toast("Saved to Download: " + LogExport.toDownloads(this));
        } catch (IOException e) {
            toast("Logs not saved: " + e.getMessage());
        }
    }

    private void credits() {
        String body;
        try (InputStream in = getAssets().open("credits.txt")) {
            body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            body = "The credits file is missing from this build.";
        }
        TextView t = text(body, 13, Color.WHITE);
        t.setPadding(dp(20), dp(12), dp(20), dp(12));
        t.setTextIsSelectable(true);
        ScrollView s = new ScrollView(this);
        s.addView(t);
        new AlertDialog.Builder(this).setTitle("Credits and licences").setView(s)
                .setPositiveButton("Close", null).show();
    }

    // --- small view helpers ----------------------------------------------------------------------

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout card(LinearLayout page, String title) {
        LinearLayout c = column();
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setBackground(shape(CARD));
        TextView t = text(title, 16, LIME);
        t.setPadding(0, 0, 0, dp(6));
        c.addView(t);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(14);
        page.addView(c, p);
        return c;
    }

    private GradientDrawable shape(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(14));
        return d;
    }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(0, dp(3), 0, dp(3));
        return t;
    }

    private Button button(String label, boolean main, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(main ? 20 : 15);
        b.setTextColor(main ? Color.BLACK : Color.WHITE);
        b.setBackground(shape(main ? LIME : 0xFF2C332A));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(main ? 60 : 48));
        b.setOnClickListener(onClick);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(main ? 18 : 10);
        b.setLayoutParams(p);
        return b;
    }

    private Switch toggle(String label, boolean on, Consumer<Boolean> save) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTextSize(15);
        s.setTextColor(Color.WHITE);
        s.setMinHeight(dp(48));
        s.setChecked(on);
        s.setOnCheckedChangeListener((v, checked) -> save.accept(checked));
        return s;
    }

    private void fill(Spinner box, List<String> items, int selected, IntConsumer save) {
        ArrayAdapter<String> a = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        box.setOnItemSelectedListener(null);
        box.setAdapter(a);
        box.setSelection(selected);
        box.setMinimumHeight(dp(48));
        box.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                save.accept(position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
