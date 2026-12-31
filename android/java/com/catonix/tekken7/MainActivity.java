// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ApplicationExitInfo;
import android.content.Intent;
import android.content.UriPermission;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.util.Log;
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
    private GameSource source;
    private int search; // the newest look at the game folder; answers to older ones are dropped
    private boolean starting;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new Prefs(this);
        drivers = new DriverStore(getFilesDir());
        setContentView(build());
        // Looks again when a drive is plugged in or pulled out while this screen is open.
        StorageManager storage = getSystemService(StorageManager.class);
        storage.registerStorageVolumeCallback(getMainExecutor(), volumes);
    }

    private final StorageManager.StorageVolumeCallback volumes = new StorageManager.StorageVolumeCallback() {
        @Override
        public void onStateChanged(StorageVolume volume) {
            if (!starting && hasWindowFocus()) refresh();
        }
    };

    @Override
    protected void onDestroy() {
        getSystemService(StorageManager.class).unregisterStorageVolumeCallback(volumes);
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        // Android takes a moment to note how the game's process ended.
        play.postDelayed(() -> {
            if (!isDestroyed() && hasWindowFocus()) offerReport();
        }, 1000);
    }

    private View build() {
        LinearLayout page = column();
        page.setPadding(dp(20), dp(20), dp(20), dp(28));

        TextView head = text("TEKKEN 7  ·  CATONIX", 24, LIME);
        head.setTypeface(null, android.graphics.Typeface.BOLD);
        page.addView(head);
        page.addView(text("Test build " + LogExport.version(this) + ". Uses your own PS4 files, on this phone only.", 13, SOFT));

        page.addView(text("Free from CATONIX. Never pay for this app.", 14, LIME));

        LinearLayout folder = card(page, "Game folder");
        game = text("", 15, Color.WHITE);
        folder.addView(game);
        folder.addView(button("Pick folder", false, v -> pickFolder()));

        LinearLayout graphics = card(page, "Graphics");
        graphics.addView(text("Driver", 13, SOFT));
        driverBox = new Spinner(this);
        graphics.addView(driverBox);
        graphics.addView(button("Add driver zip", false, v -> pickDriver()));
        graphics.addView(text("3D picture", 13, SOFT));
        Spinner picture = new Spinner(this);
        fill(picture, java.util.Arrays.asList(GameSettings.LEVELS), prefs.picture(), prefs::picture);
        graphics.addView(picture);
        graphics.addView(text("Picture size", 13, SOFT));
        Spinner size = new Spinner(this);
        fill(size, java.util.Arrays.asList(Prefs.SIZES), prefs.size(), prefs::size);
        graphics.addView(size);
        graphics.addView(toggle("Fewer drawing breaks (same picture, faster)", prefs.saveTraffic(), prefs::saveTraffic));
        graphics.addView(toggle("Faster graphics programs (new, to be tested)", prefs.quickPrograms(), prefs::quickPrograms));
        graphics.addView(toggle("Frame skip (draws every second frame, so the match runs faster)",
                prefs.frameSkip(), prefs::frameSkip));
        graphics.addView(toggle("Keep the game on the fast cores (steadier when the phone is hot)",
                prefs.bigCores(), prefs::bigCores));

        LinearLayout controls = card(page, "Controls");
        controls.addView(toggle("Touch buttons", prefs.touch(), prefs::touch));
        controls.addView(button("Move and resize the touch buttons", false,
                v -> startActivity(new Intent(this, PadEditActivity.class))));
        controls.addView(text("A Bluetooth or USB controller works as player 1 as soon as it is connected. The touch "
                + "buttons hide while you use it and come back when you touch the screen.", 13, SOFT));

        LinearLayout test = card(page, "Test settings");
        test.addView(toggle("Show FPS", prefs.fps(), prefs::fps));
        test.addView(toggle("Careful drawing (slower, only if the picture looks wrong)",
                prefs.carefulDrawing(), prefs::carefulDrawing));
        test.addView(toggle("Fast CPU mode (quicker, may crash)", prefs.fastCpu(), prefs::fastCpu));

        test.addView(toggle("Test: read the drive through Android's file access (slower)", prefs.testPicker(), on -> {
            prefs.testPicker(on);
            refresh();
        }));

        play = button("PLAY", true, v -> start());
        page.addView(play);

        LinearLayout nativeCode = card(page, "Native code (first test)");
        nativeCode.addView(text("Your game's PS4 code is turned into code for this phone's processor and kept in this app. "
                + "Just switch it on and press PLAY. The first start stays black for up to a minute while it "
                + "converts. Each start then adds what the last one still missed.", 13, SOFT));
        nativeCode.addView(button("Convert PS4 code now and check this processor", false, v -> convert()));
        nativeCode.addView(toggle("Play with the converted code (new, may crash)", prefs.convertedCode(),
                prefs::convertedCode));

        LinearLayout last = card(page, "Last run");
        lastRun = text("", 14, Color.WHITE);
        last.addView(lastRun);
        last.addView(button("Save logs to Download", false, v -> saveLogs()));
        last.addView(button("Send a report", false, v -> sendReport()));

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
        source = null;
        int mine = ++search;
        if (prefs.gameFolder().isEmpty() && prefs.gameTree().isEmpty()) {
            game.setText("Pick the folder that holds eboot.bin. It can be in phone storage, on an SD card or on a "
                    + "USB pendrive.");
        } else if (!Environment.isExternalStorageManager()) {
            game.setText("File access is off. Tap Pick folder and allow it.");
        } else {
            game.setText("Looking at the game folder…");
            new Thread(() -> {
                GameSource found = GameSource.find(this, prefs);
                runOnUiThread(() -> {
                    if (mine == search && !isDestroyed()) show(found);
                });
            }, "look").start();
        }
        play.setAlpha(0.45f);
        refreshDrivers();
        lastRun.setText(describeLastRun());
    }

    private void show(GameSource found) {
        source = found;
        prefs.sourceNote(found.way + (found.tried.isEmpty() ? "" : " (" + found.tried + ")") + ", check "
                + found.check.problem);
        String where = found.label();
        game.setText(found.check.describe() + (where.isEmpty() ? "" : "\n" + where));
        play.setAlpha(found.check.canStart() ? 1f : 0.45f);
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
            pickedFolder(data);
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

    private void pickedFolder(Intent data) {
        Uri tree = data.getData();
        try {
            for (UriPermission old : getContentResolver().getPersistedUriPermissions()) {
                if (!old.getUri().equals(tree)) {
                    getContentResolver().releasePersistableUriPermission(old.getUri(),
                            Intent.FLAG_GRANT_READ_URI_PERMISSION);
                }
            }
            getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException e) {
            // A real path still works without it.
            Log.w("CATONIX", "the folder's permission could not be kept");
        }
        prefs.gameTree(tree.toString());
        prefs.gameFolder("");
        refresh();
    }

    // --- playing ---------------------------------------------------------------------------------

    private void start() {
        if (starting) return;
        GameSource from = source;
        if (from == null || !from.check.canStart()) {
            toast(from == null ? "Pick your game folder first." : from.check.describe());
            // A drive may have been plugged in since the last look.
            if (from != null) refresh();
            return;
        }
        String before = lastStatus();
        File run = Prefs.runDir(this);
        DriverStore.delete(run);
        if (!run.mkdirs()) {
            toast("The app's storage is full.");
            return;
        }
        try {
            prefs.writeCoreConfig();
            prefs.writeGameSettings(before);
        } catch (IOException e) {
            toast("Settings could not be saved: " + e.getMessage());
            return;
        }
        Intent go = new Intent(this, GameActivity.class).putExtra(GameActivity.EXTRA_SOURCE, from.way.name());
        if (from.way != GameSource.Way.USB_PICKER) {
            startActivity(go.putExtra(GameActivity.EXTRA_ROOT, from.check.root.getPath()));
            return;
        }
        String tree = prefs.gameTree();
        File mirror = Prefs.mirrorDir(this);
        starting = true;
        play.setText("Reading the drive…");
        new Thread(() -> {
            String problem = null;
            try {
                new PickedTree(this, Uri.parse(tree)).mirror(from.check.inside, mirror, Prefs.mirrorIndex(this));
            } catch (IOException e) {
                problem = e.getMessage();
            }
            String failed = problem;
            runOnUiThread(() -> {
                starting = false;
                play.setText("PLAY");
                if (isDestroyed()) return;
                if (failed != null) {
                    toast("The drive can't be read: " + failed);
                    return;
                }
                startActivity(go.putExtra(GameActivity.EXTRA_ROOT, mirror.getPath())
                        .putExtra(GameActivity.EXTRA_TREE, tree));
            });
        }, "read drive").start();
    }

    private void convert() {
        if (starting) return;
        if (source == null || !source.check.canStart()) {
            toast(source == null ? "Pick your game folder first." : source.check.describe());
            return;
        }
        startActivity(new Intent(this, ConvertActivity.class));
    }

    private String lastStatus() {
        File f = Prefs.statusFile(this);
        try {
            return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
        } catch (IOException e) {
            return "";
        }
    }

    /** What really happened, from the core's own status lines and Android's record of the process. */
    private String describeLastRun() {
        File f = Prefs.statusFile(this);
        String status = lastStatus();
        if (status.isEmpty()) return "No run yet.";
        ApplicationExitInfo exit = LogExport.lastGameExit(this);
        if (exit != null && exit.getTimestamp() < f.lastModified() - 1000) exit = null;
        return RunReport.describe(status, exit == null ? -1 : exit.getReason());
    }

    private void saveLogs() {
        try {
            toast("Saved to Download: " + LogExport.toDownloads(this).name);
        } catch (IOException e) {
            toast("Logs not saved: " + e.getMessage());
        }
    }

    /** Says what a report holds, and sends it only when the player presses Send. */
    private void sendReport() {
        new AlertDialog.Builder(this)
                .setTitle("Send a report to CATONIX?")
                .setMessage(REPORT_HOLDS + " It is deleted after 30 days.")
                .setPositiveButton("Send", (d, w) -> upload())
                .setNeutralButton("Share it myself", (d, w) -> shareReport())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static final String REPORT_HOLDS = "It holds the log of this run and where it stopped, your phone's model "
            + "and graphics driver, the app's version and your settings. It holds no game files, no name and no "
            + "personal files.";

    private void upload() {
        toast("Sending the report");
        String crash = LogExport.clean(this, ReportUpload.crash(lastStatus()));
        new Thread(() -> {
            String id = null, problem = null;
            try {
                java.util.Map<String, String> facts = new java.util.LinkedHashMap<>();
                facts.put("X-App", LogExport.version(this));
                facts.put("X-Phone", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL);
                facts.put("X-Chip", android.os.Build.SOC_MANUFACTURER + " " + android.os.Build.SOC_MODEL);
                facts.put("X-Crash", crash);
                id = ReportUpload.send(ReportUpload.ADDRESS, LogExport.bytes(this), facts);
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("CATONIX", "report not sent", e);
                problem = e instanceof java.net.UnknownHostException || e instanceof java.net.ConnectException
                        ? "no connection to the server" : String.valueOf(e.getMessage());
            }
            String number = id, why = problem;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (number != null) {
                    new AlertDialog.Builder(this).setTitle("Report sent")
                            .setMessage("Thank you. Its number is " + number + ".")
                            .setPositiveButton("Close", null).show();
                } else {
                    new AlertDialog.Builder(this).setTitle("The report was not sent")
                            .setMessage("The reason: " + why + ". You can share the file yourself instead.")
                            .setPositiveButton("Share it myself", (d, w) -> shareReport())
                            .setNegativeButton("Close", null).show();
                }
            });
        }, "report").start();
    }

    /** Hands the logs to an app that the player picks. */
    private void shareReport() {
        try {
            LogExport.Saved saved = LogExport.toDownloads(this);
            Intent send = new Intent(Intent.ACTION_SEND).setType("application/zip")
                    .putExtra(Intent.EXTRA_STREAM, saved.uri)
                    .putExtra(Intent.EXTRA_SUBJECT, "Tekken 7 CATONIX " + LogExport.version(this) + " report")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "Send the report with"));
        } catch (IOException e) {
            toast("No report was made: " + e.getMessage());
        }
    }

    private boolean isAsking;

    /** Asks once after a crash. Nothing leaves the phone unless the player presses Send. */
    private void offerReport() {
        File f = Prefs.statusFile(this);
        String status = lastStatus();
        long run = f.lastModified();
        if (isAsking || status.isEmpty() || prefs.askedAbout() == run) return;
        ApplicationExitInfo exit = LogExport.lastGameExit(this);
        if (exit != null && exit.getTimestamp() < run - 1000) exit = null;
        if (!RunReport.crashed(status, exit == null ? -1 : exit.getReason())) return;
        isAsking = true;
        new AlertDialog.Builder(this)
                .setTitle("The game crashed")
                .setMessage("Do you want to send a report to CATONIX? " + REPORT_HOLDS + " It is deleted after 30 days.")
                .setPositiveButton("Send a report", (d, w) -> upload())
                .setNegativeButton("Not now", null)
                .setOnDismissListener(d -> {
                    isAsking = false;
                    prefs.askedAbout(run);
                })
                .show();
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
