// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.app.Activity;
import android.app.ApplicationExitInfo;
import android.content.Intent;
import android.content.UriPermission;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The launcher: a home screen with Play, and a page each for the settings. */
public final class MainActivity extends Activity {
    private static final int PICK_FOLDER = 1, PICK_DRIVER = 2;
    /** The pages. A controller's L1 and R1 turn them in this order; the game folder has its own way in. */
    private static final int HOME = 0, GRAPHICS = 1, CONTROLS = 2, SUPPORT = 3, GAME = 4, TURNING = 4;
    private static final int[] PICTURES = {Pictures.CLASH, Pictures.CLASH, Pictures.MASK, Pictures.LAVA, Pictures.DEVIL};

    private Prefs prefs;
    private DriverStore drivers;
    private Backdrop backdrop;
    private final View[] pages = new View[5];
    private final View[] firstOf = new View[5];
    private int page;
    private TextView state, playLabel, badgeLabel, folderNote, lastRun, driverName;
    private ImageView badgeIcon, playIcon;
    private View play;
    private GameSource source;
    private int search; // the newest look at the game folder; answers to older ones are dropped
    private boolean starting;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = new Prefs(this);
        drivers = new DriverStore(getFilesDir());
        setContentView(build());
        Ui.immersive(this);
        page = saved == null ? HOME : saved.getInt("page", HOME);
        for (int i = 0; i < pages.length; i++) pages[i].setVisibility(i == page ? View.VISIBLE : View.GONE);
        backdrop.show(PICTURES[page], page != HOME);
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
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("page", page);
    }

    @Override
    protected void onDestroy() {
        getSystemService(StorageManager.class).unregisterStorageVolumeCallback(volumes);
        backdrop.close();
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (!has) return;
        Ui.immersive(this);
        play.postDelayed(this::learnQuietly, 4000);
        // Android takes a moment to note how the game's process ended.
        play.postDelayed(() -> {
            if (!isDestroyed() && hasWindowFocus()) offerReport();
        }, 1000);
    }

    // --- the pages -------------------------------------------------------------------------------

    private View build() {
        FrameLayout all = new FrameLayout(this);
        backdrop = new Backdrop(this);
        all.addView(backdrop, whole());
        FrameLayout front = new FrameLayout(this);
        front.setClipToPadding(false);
        front.setClipChildren(false);
        all.addView(front, whole());
        pages[HOME] = home();
        pages[GRAPHICS] = graphics();
        pages[CONTROLS] = controls();
        pages[SUPPORT] = support();
        pages[GAME] = game();
        for (View p : pages) front.addView(p, whole());
        front.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets i = insets.getInsets(WindowInsets.Type.displayCutout() | WindowInsets.Type.systemBars());
            int side = Math.max(dp(44), Math.max(i.left, i.right) + dp(12));
            v.setPadding(side, Math.max(0, i.top), side, i.bottom);
            return WindowInsets.CONSUMED;
        });
        return all;
    }

    private void open(int next) {
        if (next == page) return;
        View old = pages[page], now = pages[next];
        int way = next == HOME || next < page ? -1 : 1;
        page = next;
        backdrop.show(PICTURES[next], next != HOME);
        now.setVisibility(View.VISIBLE);
        if (Ui.moves()) {
            now.setAlpha(0);
            now.setTranslationX(way * dp(28));
            now.animate().alpha(1).translationX(0).setDuration(Ui.MOVE_MS).setInterpolator(Ui.EASE).start();
            old.animate().alpha(0).translationX(-way * dp(28)).setDuration(Ui.MOVE_MS / 2).setInterpolator(Ui.EASE)
                    .withEndAction(() -> {
                        if (pages[page] != old) old.setVisibility(View.GONE);
                    }).start();
        } else {
            now.animate().cancel();
            now.setAlpha(1);
            old.setVisibility(View.GONE);
        }
        // Only a controller or a keyboard has a place on the screen; a finger has none.
        if (!now.isInTouchMode()) firstOf[next].requestFocus();
        if (next == SUPPORT) lastRun.setText(describeLastRun());
    }

    private View home() {
        FrameLayout f = new FrameLayout(this);
        f.setClipChildren(false); // the chosen button grows a little
        f.addView(Ui.brand(this, 30), at(Gravity.TOP | Gravity.START, 0, 24));

        LinearLayout badge = new LinearLayout(this);
        badge.setGravity(Gravity.CENTER_VERTICAL);
        badge.setMinimumHeight(dp(48));
        badge.setClipChildren(false);
        LinearLayout inner = new LinearLayout(this);
        inner.setGravity(Gravity.CENTER_VERTICAL);
        inner.setPadding(dp(12), 0, dp(16), 0);
        inner.setMinimumHeight(dp(36));
        inner.setBackground(new Ui.Glass(inner, backdrop, 18, 0xA81C1416));
        badgeIcon = Ui.iconView(this, "check", Ui.LIME, 18);
        inner.addView(badgeIcon);
        badgeLabel = Ui.text(this, "", 14, Ui.MEDIUM, Ui.WHITE);
        badgeLabel.setPadding(dp(7), 0, 0, 0);
        inner.addView(badgeLabel);
        badge.addView(inner);
        Ui.interactive(badge, 18, Ui.WHITE, 6);
        Ui.springy(badge);
        badge.setOnClickListener(v -> open(GAME));
        f.addView(badge, at(Gravity.TOP | Gravity.END, 0, 15));

        LinearLayout name = column();
        TextView title = Ui.text(this, "Tekken 7", 68, Ui.BOLD, Ui.WHITE);
        name.addView(title);
        state = Ui.text(this, "", 16, Ui.MEDIUM, 0xE0FFFFFF);
        state.setPadding(dp(2), dp(8), 0, 0);
        state.setMaxWidth(dp(360));
        name.addView(state);
        f.addView(name, at(Gravity.BOTTOM | Gravity.START, 0, 36));

        LinearLayout dock = new LinearLayout(this);
        dock.setGravity(Gravity.TOP);
        dock.setClipChildren(false);
        dock.addView(round("graphics", "Graphics", GRAPHICS));
        dock.addView(round("controls", "Controls", CONTROLS));
        dock.addView(round("support", "Support", SUPPORT));
        LinearLayout go = new LinearLayout(this);
        go.setGravity(Gravity.CENTER);
        go.setMinimumWidth(dp(168));
        go.setPadding(dp(24), 0, dp(26), 0);
        go.setBackground(Ui.fill(this, Ui.WHITE, 30));
        playIcon = Ui.iconView(this, "play", Ui.INK, 24);
        go.addView(playIcon);
        playLabel = Ui.text(this, "Play", 22, Ui.BOLD, Ui.INK);
        playLabel.setPadding(dp(9), 0, 0, 0);
        go.addView(playLabel);
        Ui.interactive(go, 30, Ui.LIME, 0);
        Ui.springy(go);
        go.setOnClickListener(v -> {
            if (hasFolder()) start();
            else pickFolder();
        });
        go.setFocusedByDefault(true);
        play = go;
        firstOf[HOME] = go;
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(60));
        p.leftMargin = dp(18);
        dock.addView(go, p);
        f.addView(dock, at(Gravity.BOTTOM | Gravity.END, 0, 32));
        return f;
    }

    /** A round glass button with its name below. */
    private View round(String icon, String name, int to) {
        LinearLayout l = column();
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.setClipChildren(false);
        FrameLayout disc = new FrameLayout(this);
        disc.setBackground(new Ui.Glass(disc, backdrop, 30, 0x9A1C1416));
        disc.addView(Ui.iconView(this, icon, Ui.WHITE, 25), new FrameLayout.LayoutParams(dp(25), dp(25), Gravity.CENTER));
        Ui.interactive(disc, 30, Ui.WHITE, 0);
        Ui.springy(disc);
        disc.setContentDescription(name);
        disc.setOnClickListener(v -> open(to));
        l.addView(disc, new LinearLayout.LayoutParams(dp(60), dp(60)));
        TextView t = Ui.text(this, name, 13, Ui.MEDIUM, Ui.WHITE);
        t.setPadding(0, dp(8), 0, 0);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setOnClickListener(v -> open(to));
        t.setFocusable(false);
        l.addView(t);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(76), ViewGroup.LayoutParams.WRAP_CONTENT);
        l.setLayoutParams(p);
        return l;
    }

    private View graphics() {
        LinearLayout left = column(), right = column();
        left.addView(label("Picture size"));
        left.addView(Cells.segments(this, backdrop, new String[] {"1080p", "900p", "720p"}, prefs.size(), prefs::size));
        TextView why = Ui.text(this, "720p runs fastest. 1080p looks sharpest.", 14, Ui.MEDIUM, Ui.SOFT);
        why.setPadding(dp(18), dp(10), dp(18), 0);
        left.addView(why);
        Cells more = new Cells(this, backdrop);
        driverName = more.choice("Graphics driver", "", "", this::chooseDriver);
        TextView[] detail = new TextView[1];
        detail[0] = more.choice("3D picture", "", shortLevel(), () ->
                new Popup(this, "3D picture").choices(Arrays.asList(GameSettings.LEVELS), prefs.picture(), i -> {
                    prefs.picture(i);
                    detail[0].setText(shortLevel());
                }).show());
        TextView[] stageNow = new TextView[1];
        stageNow[0] = more.choice("Background quality", "Fighters stay the same", GameSettings.shortStage(prefs.stage()), () ->
                new Popup(this, "Background quality").message("Low makes shadows, light rays, floor mirrors and far stage "
                        + "models simpler. Potato also makes the whole stage softer. Fighters and hit effects keep their quality.")
                        .choices(Arrays.asList(GameSettings.STAGES), prefs.stage(), i -> {
                            prefs.stage(i);
                            stageNow[0].setText(GameSettings.shortStage(i));
                        }).show());
        left.addView(more, below(20));

        right.addView(label("Speed"));
        Cells speed = new Cells(this, backdrop);
        speed.toggle("Frame skip", "Draws every second frame, runs faster", prefs.frameSkip(), prefs::frameSkip);
        speed.toggle("30 FPS lock", "Holds a match at 30, so the phone heats up less", prefs.lock30(), prefs::lock30);
        speed.toggle("Keep on the fast cores", "Steadier when the phone is hot", prefs.bigCores(), prefs::bigCores);
        speed.toggle("Faster graphics programs", "New, still being tested", prefs.quickPrograms(), prefs::quickPrograms);
        speed.toggle("Fewer drawing breaks", "Same picture, less work", prefs.saveTraffic(), prefs::saveTraffic);
        speed.toggle("Show FPS and time", "", prefs.fps(), prefs::fps);
        right.addView(speed);
        return page(GRAPHICS, "Graphics", left, right);
    }

    private String shortLevel() {
        String s = GameSettings.LEVELS[prefs.picture()];
        return s.substring(0, s.indexOf(" ("));
    }

    private View controls() {
        LinearLayout left = column(), right = column();
        left.addView(label("Touch layout"));
        left.addView(Cells.segments(this, backdrop, new String[] {"Classic", "Fighter"}, prefs.padKind().ordinal(),
                i -> prefs.padKind(PadLayout.Kind.values()[i])));
        TextView why = Ui.text(this, "Classic has X, Y, A and B. Fighter shows punch, kick, Rage and throw.",
                14, Ui.MEDIUM, Ui.SOFT);
        why.setPadding(dp(18), dp(10), dp(18), 0);
        left.addView(why);
        Cells touch = new Cells(this, backdrop);
        touch.toggle("Touch buttons", "", prefs.touch(), prefs::touch);
        touch.toggle("Vibrate on touch", "", prefs.haptics(), prefs::haptics);
        touch.action("Move and resize the buttons", "", () -> startActivity(new Intent(this, PadEditActivity.class)));
        left.addView(touch, below(20));

        right.addView(label("Controller"));
        Cells pad = new Cells(this, backdrop);
        pad.note("A Bluetooth or USB controller plays as player 1 as soon as you connect it.\n\nThe touch buttons hide "
                + "while you use it, and come back when you touch the screen.");
        right.addView(pad);
        return page(CONTROLS, "Controls", left, right);
    }

    private View support() {
        LinearLayout left = column(), right = column();
        left.addView(label("Last run"));
        Cells last = new Cells(this, backdrop);
        lastRun = last.note("");
        last.action("Save logs to Download", "", this::saveLogs);
        last.action("Send a report", "", this::sendReport);
        left.addView(last);
        left.addView(label("About"), below(20));
        Cells about = new Cells(this, backdrop);
        about.note("Free from CATONIX. Never pay for this app.\nVersion " + LogExport.version(this));
        about.action("Credits and licences", "", this::credits);
        left.addView(about);

        right.addView(label("Test options"));
        Cells test = new Cells(this, backdrop);
        test.toggle("Play with the converted code", "New, may crash. The first start takes longer.", prefs.convertedCode(),
                prefs::convertedCode);
        test.action("Convert PS4 code now", "Also checks this phone's processor", this::convert);
        test.toggle("Fast CPU mode", "Quicker, may crash", prefs.fastCpu(), prefs::fastCpu);
        test.toggle("Careful drawing", "Slower, only if the picture looks wrong", prefs.carefulDrawing(), prefs::carefulDrawing);
        test.toggle("Test: read the drive through Android", "Slower", prefs.testPicker(), on -> {
            prefs.testPicker(on);
            refresh();
        });
        right.addView(test);
        return page(SUPPORT, "Support", left, right);
    }

    private View game() {
        LinearLayout left = column(), right = column();
        left.addView(label("Your game"));
        Cells folder = new Cells(this, backdrop);
        folderNote = folder.note("");
        folder.action("Pick folder", "", this::pickFolder);
        left.addView(folder);
        right.addView(label("Which folder"));
        Cells which = new Cells(this, backdrop);
        which.note("Pick the folder that holds eboot.bin. It can be in phone storage, on an SD card or on a USB pendrive."
                + "\n\nThis app uses your own PS4 files, and they stay on your phone.");
        right.addView(which);
        return page(GAME, "Game folder", left, right);
    }

    private View page(int which, String title, LinearLayout left, LinearLayout right) {
        LinearLayout all = column();
        LinearLayout head = new LinearLayout(this);
        all.setClipChildren(false);
        head.setClipChildren(false);
        head.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout back = new FrameLayout(this);
        back.setBackground(new Ui.Glass(back, backdrop, 24, 0x8A1C1416));
        back.addView(Ui.iconView(this, "back", Ui.WHITE, 22), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        Ui.interactive(back, 24, Ui.WHITE, 0);
        Ui.springy(back);
        back.setContentDescription("Back");
        back.setOnClickListener(v -> open(HOME));
        firstOf[which] = back;
        head.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView t = Ui.text(this, title, 32, Ui.BOLD, Ui.WHITE);
        t.setAccessibilityHeading(true);
        t.setPadding(dp(14), 0, 0, dp(2));
        head.addView(t);
        LinearLayout.LayoutParams h = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        h.topMargin = dp(18);
        all.addView(head, h);

        LinearLayout columns = new LinearLayout(this);
        columns.setPadding(0, dp(18), 0, dp(24));
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        l.rightMargin = dp(18);
        columns.addView(left, l);
        LinearLayout.LayoutParams r = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        r.leftMargin = dp(18);
        columns.addView(right, r);
        ScrollView scroll = new ScrollView(this);
        scroll.setFocusable(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(18));
        scroll.addView(columns);
        all.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return all;
    }

    /** A controller's L1 and R1 turn the pages, Options plays. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int key = e.getKeyCode();
        if (key == KeyEvent.KEYCODE_BUTTON_L1 || key == KeyEvent.KEYCODE_BUTTON_R1 || key == KeyEvent.KEYCODE_BUTTON_START) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                if (key == KeyEvent.KEYCODE_BUTTON_START) play.performClick();
                else open(((page >= TURNING ? HOME : page) + (key == KeyEvent.KEYCODE_BUTTON_R1 ? 1 : TURNING - 1)) % TURNING);
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @SuppressWarnings("deprecation") // the newer way comes with target 36
    @Override
    public void onBackPressed() {
        if (page != HOME) open(HOME);
        else super.onBackPressed();
    }

    // --- the state of the game folder ------------------------------------------------------------

    private boolean hasFolder() {
        return !prefs.gameFolder().isEmpty() || !prefs.gameTree().isEmpty();
    }

    private void refresh() {
        source = null;
        int mine = ++search;
        if (!hasFolder()) {
            say("Pick your game folder to start", "No game yet", false, "No folder picked yet.");
        } else if (!Environment.isExternalStorageManager()) {
            say("File access is off", "File access is off", false, "File access is off. Tap Pick folder and allow it.");
        } else {
            say("Looking at your game folder…", "Looking…", false, "Looking at the game folder…");
            new Thread(() -> {
                GameSource found = GameSource.find(this, prefs);
                runOnUiThread(() -> {
                    if (mine == search && !isDestroyed()) show(found);
                });
            }, "look").start();
        }
        playIcon.setVisibility(hasFolder() ? View.VISIBLE : View.GONE);
        if (!starting) playLabel.setText(hasFolder() ? "Play" : "Pick folder");
        play.setAlpha(hasFolder() ? 0.5f : 1f);
        refreshDrivers();
        lastRun.setText(describeLastRun());
    }

    private void say(String line, String badge, boolean good, String details) {
        state.setText(line);
        badgeLabel.setText(badge);
        badgeIcon.setImageDrawable(Ui.icon(this, good ? "check" : "folder", good ? Ui.LIME : Ui.WHITE));
        folderNote.setText(details);
    }

    private void show(GameSource found) {
        source = found;
        prefs.sourceNote(found.way + (found.tried.isEmpty() ? "" : " (" + found.tried + ")") + ", check "
                + found.check.problem);
        String where = found.label(), details = found.check.describe() + (where.isEmpty() ? "" : "\n" + where);
        boolean ready = found.check.canStart();
        if (ready) say(where(found.way) + ", ready to play", "Game found", true, details);
        else say(found.check.describe(), "Check the folder", false, details);
        play.setAlpha(ready ? 1f : 0.5f);
    }

    private static String where(GameSource.Way way) {
        switch (way) {
            case PHONE: return "In phone storage";
            case SD_CARD: return "On your SD card or pendrive";
            default: return "On your pendrive";
        }
    }

    private void refreshDrivers() {
        String name = "Phone's own";
        for (DriverStore.Driver d : drivers.list()) if (d.id.equals(prefs.driver())) name = d.label;
        driverName.setText(name);
    }

    private void chooseDriver() {
        List<DriverStore.Driver> list = drivers.list();
        List<String> names = new ArrayList<>();
        names.add("Phone's own driver");
        int chosen = 0;
        for (DriverStore.Driver d : list) {
            names.add(d.label);
            if (d.id.equals(prefs.driver())) chosen = names.size() - 1;
        }
        new Popup(this, "Graphics driver").choices(names, chosen, i -> {
            prefs.driver(i == 0 ? "" : list.get(i - 1).id);
            refreshDrivers();
        }).button("Add driver zip", false, this::pickDriver).button("Close", false, null).show();
    }

    // --- picking ---------------------------------------------------------------------------------

    private void pickFolder() {
        if (!Environment.isExternalStorageManager()) {
            new Popup(this, "Allow file access")
                    .message("The game is read directly from your folder, so Android needs you to turn on "
                            + "\"Allow access to manage all files\" for this app. Then tap Pick folder again.\n\n"
                            + "The app only reads the folder you pick.")
                    .button("Not now", false, null)
                    .button("Open settings", true, () -> startActivity(new Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + getPackageName()))))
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
        if (quiet != null) quiet.stop();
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
        playLabel.setText("Reading…");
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
                playLabel.setText("Play");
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

    private NativeConverter quiet;

    /**
     * Adds the few places that the last run met to the converted code, while nobody waits for it. The
     * next start then finds it ready. Play stops this, and the code stays as it was.
     */
    private void learnQuietly() {
        GameSource from = source;
        if (quiet != null || starting || isDestroyed() || !hasWindowFocus() || !prefs.convertedCode() || from == null
                || !from.check.canStart()) return;
        NativeConverter.Kept kept = NativeConverter.Kept.in(NativeConverter.folder(this));
        if (kept == null || !kept.isBehind()) return;
        NativeConverter work = quiet = NativeConverter.of(this);
        new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            File made = new File(NativeConverter.folder(this), "quiet.part");
            try {
                work.convertGame(this, from, kept, made, n -> {});
                // The core checks the file and puts it in place at the next start.
                if (!made.renameTo(NativeConverter.code(this))) Log.w("CATONIX", "the new code could not be kept");
                else if (!kept.code.setLastModified(System.currentTimeMillis())) Log.w("CATONIX", "no new time");
                NativeConverter.remember(NativeConverter.folder(this), from);
                Log.i("CATONIX", "converted code: learned what the last run met");
            } catch (IOException | RuntimeException e) {
                Log.i("CATONIX", "converted code stays as it was: " + e.getMessage());
            } finally {
                made.delete();
                runOnUiThread(() -> quiet = null);
            }
        }, "learn").start();
    }

    private void convert() {
        if (starting) return;
        if (quiet != null) quiet.stop();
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
        new Popup(this, "Send a report to CATONIX?")
                .message(REPORT_HOLDS + " It is deleted after 30 days.")
                .button("Cancel", false, null)
                .button("Share it myself", false, this::shareReport)
                .button("Send", true, this::upload)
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
                    new Popup(this, "Report sent").message("Thank you. Its number is " + number + ".")
                            .button("Close", true, null).show();
                } else {
                    new Popup(this, "The report was not sent")
                            .message("The reason: " + why + ". You can share the file yourself instead.")
                            .button("Close", false, null).button("Share it myself", true, this::shareReport).show();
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
        new Popup(this, "The game crashed")
                .message("Do you want to send a report to CATONIX? " + REPORT_HOLDS + " It is deleted after 30 days.")
                .button("Not now", false, null)
                .button("Send a report", true, this::upload)
                .onClosed(() -> {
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
        new Popup(this, "Credits and licences").message(body).button("Close", true, null).show();
    }

    // --- small view helpers ----------------------------------------------------------------------

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView label(String s) {
        TextView t = Ui.text(this, s, 14, Ui.MEDIUM, Ui.SOFT);
        t.setPadding(dp(18), 0, 0, dp(8));
        return t;
    }

    private static FrameLayout.LayoutParams whole() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    /** In a corner, with a space to the upper or lower edge. */
    private FrameLayout.LayoutParams at(int gravity, float side, float edge) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, gravity);
        p.setMargins(dp(side), dp(edge), dp(side), dp(edge));
        return p;
    }

    private LinearLayout.LayoutParams below(float space) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(space);
        return p;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
