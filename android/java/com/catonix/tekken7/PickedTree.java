// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A folder picked in Android's file picker, read through the permission that came with it.
 *
 * The PS4 core works with paths. So before a run, mirror() makes a folder in the app's own storage
 * with the same names, where every file is an empty stand-in of the right size that takes no space.
 * The core lists and measures the stand-ins, and asks GameActivity for the real file when it opens one.
 */
final class PickedTree implements GameSource.Folder {
    private static final int MAX_ENTRIES = 100_000, MAX_DEPTH = 16;
    // Pictures and tables the core copies or loads by path: these stand-ins get their real content.
    private static final long REAL_COPY_MAX = 8 << 20;

    static final class Entry {
        final String id;
        final boolean folder;
        final long size, modified;

        Entry(String id, boolean folder, long size, long modified) {
            this.id = id;
            this.folder = folder;
            this.size = size;
            this.modified = modified;
        }
    }

    private final ContentResolver resolver;
    private final Uri tree;
    private final Map<String, Map<String, Entry>> listed = new HashMap<>();

    PickedTree(Context c, Uri tree) throws IOException {
        resolver = c.getContentResolver();
        this.tree = tree;
        list("", DocumentsContract.getTreeDocumentId(tree));
    }

    private Map<String, Entry> list(String path, String id) throws IOException {
        Map<String, Entry> known = listed.get(path);
        if (known != null) return known;
        Map<String, Entry> found = new java.util.TreeMap<>();
        try (Cursor c = resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id),
                new String[] {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
                        Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED}, null, null, null)) {
            if (c == null) throw new IOException("no answer");
            while (c.moveToNext()) {
                String name = c.getString(1);
                if (name == null || name.isEmpty() || name.contains("/") || name.equals(".") || name.equals("..")) continue;
                found.put(name, new Entry(c.getString(0), Document.MIME_TYPE_DIR.equals(c.getString(2)),
                        c.getLong(3), c.getLong(4)));
            }
        } catch (RuntimeException e) {
            // The provider's own message can hold the folder's name.
            throw new IOException(e.getClass().getSimpleName());
        }
        listed.put(path, found);
        return found;
    }

    private Entry find(String path) {
        int slash = path.lastIndexOf('/');
        String parent = slash < 0 ? "" : path.substring(0, slash);
        try {
            Map<String, Entry> in = listed.get(parent);
            if (in == null) {
                Entry p = find(parent);
                if (p == null || !p.folder) return null;
                in = list(parent, p.id);
            }
            return in.get(path.substring(slash + 1));
        } catch (IOException e) {
            return null;
        }
    }

    private String idOf(String path) {
        if (path.isEmpty()) return DocumentsContract.getTreeDocumentId(tree);
        Entry e = find(path);
        return e == null ? null : e.id;
    }

    @Override
    public boolean exists() {
        return true;
    }

    @Override
    public List<String> folders(String path) {
        List<String> names = new ArrayList<>();
        String id = idOf(path);
        if (id == null) return names;
        try {
            for (Map.Entry<String, Entry> e : list(path, id).entrySet()) if (e.getValue().folder) names.add(e.getKey());
        } catch (IOException e) {
            return names;
        }
        return names;
    }

    @Override
    public boolean isFile(String path) {
        Entry e = find(path);
        return e != null && !e.folder;
    }

    @Override
    public boolean isFolder(String path) {
        Entry e = find(path);
        return e != null && e.folder;
    }

    @Override
    public InputStream open(String path) throws IOException {
        Entry e = find(path);
        if (e == null) throw new FileNotFoundException();
        InputStream in = open(e);
        if (in == null) throw new FileNotFoundException();
        return in;
    }

    private InputStream open(Entry e) throws IOException {
        try {
            return resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, e.id));
        } catch (RuntimeException x) {
            throw new IOException(x.getClass().getSimpleName());
        }
    }

    /** Makes the stand-ins of the game folder `root` in `into`, and the list that openGameFile uses. */
    void mirror(String root, File into, File index) throws IOException {
        DriverStore.delete(into);
        if (!into.mkdirs()) throw new IOException("the app's storage is full");
        String id = idOf(root);
        if (id == null) throw new FileNotFoundException("the folder is gone");
        try (BufferedWriter out = Files.newBufferedWriter(index.toPath(), StandardCharsets.UTF_8)) {
            mirror(root, id, "", into, out, 0, new int[1]);
        }
    }

    private void mirror(String path, String id, String below, File into, BufferedWriter out, int depth, int[] count)
            throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("the folder is nested too deep");
        for (Map.Entry<String, Entry> item : list(path, id).entrySet()) {
            if (++count[0] > MAX_ENTRIES) throw new IOException("the folder holds too many files");
            String name = item.getKey();
            Entry e = item.getValue();
            File f = new File(into, name);
            String inGame = below.isEmpty() ? name : below + "/" + name;
            if (e.folder) {
                if (!f.mkdir()) throw new IOException("a folder could not be made");
                mirror(path.isEmpty() ? name : path + "/" + name, e.id, inGame, f, out, depth + 1, count);
                continue;
            }
            if (inGame.indexOf('\n') >= 0 || e.id.indexOf('\n') >= 0) continue;
            if (wantsRealCopy(inGame, e.size)) {
                try (InputStream in = open(e)) {
                    if (in != null) Files.copy(in, f.toPath());
                }
            } else {
                try (RandomAccessFile r = new RandomAccessFile(f, "rw")) {
                    r.setLength(e.size);
                }
            }
            //noinspection ResultOfMethodCallIgnored
            f.setLastModified(e.modified);
            out.write(inGame + "\n" + e.id + "\n");
        }
    }

    static boolean wantsRealCopy(String inGame, long size) {
        String n = inGame.toLowerCase(Locale.ROOT);
        return size <= REAL_COPY_MAX && (n.startsWith("sce_sys/") || n.endsWith(".ttf") || n.endsWith(".otf")
                || n.endsWith(".ttc"));
    }

    static Map<String, String> readIndex(File index) throws IOException {
        Map<String, String> ids = new LinkedHashMap<>();
        List<String> lines = Files.readAllLines(index.toPath(), StandardCharsets.UTF_8);
        for (int i = 0; i + 1 < lines.size(); i += 2) ids.put(lines.get(i), lines.get(i + 1));
        return ids;
    }
}
