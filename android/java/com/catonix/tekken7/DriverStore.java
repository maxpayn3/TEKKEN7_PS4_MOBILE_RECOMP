// SPDX-License-Identifier: GPL-2.0-or-later
// The package format and the flat unpacking follow GpuDriverStore from KytyPS5-Android (GPL-2.0).
package com.catonix.tekken7;

import android.os.Build;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONException;
import org.json.JSONObject;

/** AdrenoTools driver zips (meta.json plus one .so), kept in the app's private storage. */
final class DriverStore {
    static final class Driver {
        final String id;
        final String label;
        final String library;
        final File dir;

        Driver(String id, String label, String library, File dir) {
            this.id = id;
            this.label = label;
            this.library = library;
            this.dir = dir;
        }
    }

    private static final long MAX_BYTES = 256L << 20;
    private final File root;

    DriverStore(File filesDir) {
        root = new File(filesDir, "drivers");
    }

    List<Driver> list() {
        List<Driver> out = new ArrayList<>();
        File[] dirs = root.listFiles(f -> f.isDirectory() && !f.getName().startsWith("."));
        if (dirs == null) return out;
        Arrays.sort(dirs);
        for (File dir : dirs) {
            Driver d = load(dir);
            if (d != null) out.add(d);
        }
        return out;
    }

    Driver find(String id) {
        for (Driver d : list()) if (d.id.equals(id)) return d;
        return null;
    }

    Driver install(InputStream zip) throws IOException {
        File staging = new File(root, ".import-" + System.nanoTime());
        if (!staging.mkdirs()) throw new IOException("no space or no access");
        try {
            unzip(zip, staging);
            Driver d = load(staging);
            if (d == null) throw new IOException("no meta.json with a driver library in this zip");
            checkLibrary(new File(staging, d.library));
            String id = d.label.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
            id = id.replaceAll("^-+|-+$", "");
            if (id.isEmpty()) id = "driver";
            if (id.length() > 64) id = id.substring(0, 64);
            File target = new File(root, id);
            delete(target);
            if (!staging.renameTo(target)) throw new IOException("could not save the driver");
            return load(target);
        } finally {
            delete(staging);
        }
    }

    private static void unzip(InputStream zip, File into) throws IOException {
        long total = 0;
        byte[] buffer = new byte[64 * 1024];
        try (ZipInputStream in = new ZipInputStream(new BufferedInputStream(zip))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                // Flat packages: keeping only the last path part also rules out escaping the folder.
                String name = entry.getName().substring(entry.getName().lastIndexOf('/') + 1);
                if (entry.isDirectory() || name.isEmpty() || name.startsWith(".") || name.indexOf('\\') >= 0) continue;
                try (OutputStream out = new FileOutputStream(new File(into, name))) {
                    int n;
                    while ((n = in.read(buffer)) > 0) {
                        total += n;
                        if (total > MAX_BYTES) throw new IOException("the zip is too large for a driver");
                        out.write(buffer, 0, n);
                    }
                }
            }
        }
    }

    private static void checkLibrary(File so) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(so, "r")) {
            byte[] h = new byte[20];
            f.readFully(h);
            boolean arm64 = h[0] == 0x7F && h[1] == 'E' && h[2] == 'L' && h[3] == 'F' && h[4] == 2
                    && (h[18] & 0xFF) == 0xB7;
            if (!arm64) throw new IOException("the driver library is not for 64-bit ARM");
        }
    }

    private static Driver load(File dir) {
        try {
            byte[] raw = Files.readAllBytes(new File(dir, "meta.json").toPath());
            JSONObject o = new JSONObject(new String(raw, StandardCharsets.UTF_8));
            String library = o.optString("libraryName");
            if (!library.endsWith(".so") || library.indexOf('/') >= 0 || library.startsWith(".")) return null;
            if (!new File(dir, library).isFile() || o.optInt("minApi", 0) > Build.VERSION.SDK_INT) return null;
            String label = (o.optString("name", library) + " " + o.optString("driverVersion")).trim();
            return new Driver(dir.getName(), label, library, dir);
        } catch (IOException | JSONException e) {
            return null;
        }
    }

    static void delete(File f) {
        File[] children = f.listFiles();
        if (children != null) for (File c : children) delete(c);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
