// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.content.Context;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.List;

/**
 * Where the picked game folder is and how it can be read. A real path is best: the core then reads the
 * drive with nothing in between. When Android gives this app no path to a drive, the folder is read
 * through the file picker's permission instead, see PickedTree.
 */
final class GameSource {
    enum Way { NONE, PHONE, SD_CARD, USB_DIRECT, USB_PICKER }

    final Way way;
    final GameCheck check;
    /** What was tried and why it failed, without the folder's name. For the log. */
    final String tried;

    private GameSource(Way way, GameCheck check, String tried) {
        this.way = way;
        this.check = check;
        this.tried = tried;
    }

    /** Reads the drive, so it must not run on the UI thread. */
    static GameSource find(Context c, Prefs prefs) {
        StringBuilder tried = new StringBuilder();
        String tree = prefs.gameTree();
        if (tree.isEmpty()) {
            GameCheck check = GameCheck.inspect(new File(prefs.gameFolder()));
            return new GameSource(check.problem == GameCheck.Problem.NO_FOLDER ? Way.NONE : Way.PHONE, check, "");
        }
        Uri uri = Uri.parse(tree);
        String id = DocumentsContract.getTreeDocumentId(uri);
        boolean pickerOnly = prefs.testPicker();
        if (!pickerOnly) {
            for (String path : StoragePath.of(id)) {
                String door = path.startsWith("/mnt/") ? "drive path" : "storage path";
                File dir = new File(path);
                try (java.nio.file.DirectoryStream<java.nio.file.Path> s = Files.newDirectoryStream(dir.toPath())) {
                    s.iterator().hasNext();
                } catch (IOException | java.nio.file.DirectoryIteratorException | SecurityException e) {
                    tried.append(door).append(": ").append(e.getClass().getSimpleName()).append("; ");
                    continue;
                }
                tried.append(door).append(": ok");
                Way way = StoragePath.onPhone(id) ? Way.PHONE : path.startsWith("/mnt/") ? Way.USB_DIRECT : Way.SD_CARD;
                return new GameSource(way, GameCheck.inspect(dir), tried.toString());
            }
        }
        try {
            PickedTree picked = new PickedTree(c, uri);
            GameCheck check = GameCheck.inspect(picked);
            tried.append("file picker: ok");
            return new GameSource(Way.USB_PICKER, check, tried.toString());
        } catch (IOException e) {
            tried.append("file picker: ").append(e.getMessage());
            return new GameSource(Way.NONE, GameCheck.inspect(new File("")), tried.toString());
        }
    }

    String label() {
        switch (way) {
            case SD_CARD: return "On an SD card or USB drive";
            case USB_DIRECT: return "On a USB drive";
            case USB_PICKER: return "On a drive, through Android's file access (slower)";
            case PHONE: return "In phone storage";
            default: return "";
        }
    }

    boolean onDrive() {
        return way == Way.SD_CARD || way == Way.USB_DIRECT || way == Way.USB_PICKER;
    }

    /** The files GameCheck looks at, wherever they are. Paths are relative to the picked folder. */
    interface Folder {
        boolean exists();
        /** Names of the folders in a folder, sorted. */
        List<String> folders(String path);
        boolean isFile(String path);
        boolean isFolder(String path);
        InputStream open(String path) throws IOException;
    }
}
