// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Puts the text logs of this app into one zip in Download. It holds no game file and no list of the
 * phone's storage: the game folder's path is cut out of every line. This class uploads nothing.
 */
final class LogExport {
    private static final int MAX_TEXT = 24 << 20;

    private LogExport() {}

    static final class Saved {
        final String name;
        final Uri uri;

        Saved(String name, Uri uri) {
            this.name = name;
            this.uri = uri;
        }
    }

    static Saved toDownloads(Context c) throws IOException {
        String name = "Tekken7_CATONIX_logs_"
                + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".zip";
        ContentResolver resolver = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, name);
        v.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
        v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        v.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("Download is not available");
        try (OutputStream out = resolver.openOutputStream(uri)) {
            write(c, out);
        } catch (IOException | RuntimeException e) {
            resolver.delete(uri, null, null);
            throw e instanceof IOException ? (IOException) e : new IOException(e);
        }
        v.clear();
        v.put(MediaStore.Downloads.IS_PENDING, 0);
        resolver.update(uri, v, null, null);
        return new Saved(name, uri);
    }

    /** A text as it may leave the phone: without the game folder's name or any storage path. */
    static String clean(Context c, String text) {
        return new Scrubber(gameNames(new Prefs(c))).clean(text);
    }

    static byte[] bytes(Context c) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        write(c, out);
        return out.toByteArray();
    }

    private static void write(Context c, OutputStream to) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(to)) {
            Scrubber scrub = new Scrubber(gameNames(new Prefs(c)));
            add(zip, "device.txt", device(c));
            add(zip, "how_it_ended.txt", exits(c));
            addFile(zip, scrub, "status.txt", Prefs.statusFile(c));
            addFile(zip, scrub, "loading.txt", new File(Prefs.runDir(c), "loading.txt"));
            addFile(zip, scrub, "stdio.txt", Prefs.stdioFile(c));
            // Counts only. The converted code next to it stays on the phone.
            addFile(zip, scrub, "native.txt", new File(c.getFilesDir(), "native/report.txt"));
            File[] logs = new File(Prefs.coreDir(c), "log").listFiles(File::isFile);
            if (logs != null) for (File f : logs) addFile(zip, scrub, "core/" + f.getName(), f);
            add(zip, "logcat.txt", scrub.clean(logcat()));
        }
    }

    /** Removes the game folder's own path and any other shared-storage path from a text. */
    static final class Scrubber {
        private final List<String> folders;

        Scrubber(List<String> folders) {
            this.folders = folders;
        }

        String clean(String text) {
            String s = text;
            for (String folder : folders) if (folder.length() > 1) s = s.replace(folder, "<game>");
            return s.replaceAll("content://[^\\s\"',)\\]]*", "<document>")
                    .replaceAll("/(?:storage|sdcard|mnt/user|mnt/media_rw)/[^\\s\"',)\\]]*", "<storage>");
        }
    }

    /** Everything the game folder may be called in a log. */
    private static List<String> gameNames(Prefs p) {
        List<String> names = new java.util.ArrayList<>();
        names.add(p.gameFolder());
        if (!p.gameTree().isEmpty()) {
            String id = DocumentsContract.getTreeDocumentId(Uri.parse(p.gameTree()));
            names.addAll(StoragePath.of(id));
            names.add(id);
        }
        return names;
    }

    private static void add(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static void addFile(ZipOutputStream zip, Scrubber scrub, String name, File f) throws IOException {
        if (!f.isFile()) return;
        byte[] data;
        long size = f.length();
        if (size <= MAX_TEXT) {
            data = Files.readAllBytes(f.toPath());
        } else {
            // The end says why it stopped.
            try (java.io.RandomAccessFile in = new java.io.RandomAccessFile(f, "r")) {
                in.seek(size - MAX_TEXT);
                data = new byte[MAX_TEXT];
                in.readFully(data);
            }
        }
        add(zip, name, scrub.clean(new String(data, StandardCharsets.UTF_8)));
    }

    static String device(Context c) {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        c.getSystemService(ActivityManager.class).getMemoryInfo(m);
        Prefs p = new Prefs(c);
        return "app: " + version(c) + "\nphone: " + Build.MANUFACTURER + " " + Build.MODEL
                + "\nchip: " + Build.SOC_MANUFACTURER + " " + Build.SOC_MODEL
                + "\nandroid: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                + "\nram: " + (m.totalMem >> 20) + " MB, free now " + (m.availMem >> 20) + " MB"
                + "\ndriver: " + (p.driver().isEmpty() ? "phone's own" : p.driver())
                + "\npicture size: " + Prefs.SIZES[p.size()]
                + "\n3d picture: " + p.pictureNote()
                + "\ngame folder: " + (p.sourceNote().isEmpty() ? "not picked" : p.sourceNote())
                + "\nfast cpu: " + p.fastCpu() + "\nconverted code: " + p.convertedCode()
                + "\nfewer breaks: " + p.saveTraffic() + "\nfaster programs: " + p.quickPrograms() + "\nframe skip: " + p.frameSkip() + "\n30 lock: " + p.lock30()
                + "\nfast cores: " + p.bigCores()
                + "\ncareful drawing: " + p.carefulDrawing()
                + "\ntouch buttons: " + (p.touch() ? p.padKind() + (p.padLayout(p.padKind()).isEmpty() ? " standard" : " arranged") : "off") + "\n";
    }

    static String version(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    static ApplicationExitInfo lastGameExit(Context c) {
        List<ApplicationExitInfo> all = c.getSystemService(ActivityManager.class)
                .getHistoricalProcessExitReasons(c.getPackageName(), 0, 12);
        for (ApplicationExitInfo i : all) if (i.getProcessName().endsWith(":game")) return i;
        return null;
    }

    private static String exits(Context c) {
        StringBuilder s = new StringBuilder();
        for (ApplicationExitInfo i : c.getSystemService(ActivityManager.class)
                .getHistoricalProcessExitReasons(c.getPackageName(), 0, 12)) {
            if (!i.getProcessName().endsWith(":game")) continue;
            s.append(new Date(i.getTimestamp())).append(" reason=").append(i.getReason())
                    .append(" status=").append(i.getStatus()).append(" rss=").append(i.getRss() >> 10)
                    .append("MB ").append(i.getDescription()).append('\n');
        }
        return s.length() == 0 ? "no game run yet\n" : s.toString();
    }

    /** Android lets an app read only its own lines. */
    private static String logcat() {
        StringBuilder s = new StringBuilder();
        try {
            java.lang.Process p = new ProcessBuilder("logcat", "-d", "-v", "threadtime", "-t", "4000")
                    .redirectErrorStream(true).start();
            try (InputStream in = p.getInputStream();
                 BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) s.append(line).append('\n');
            }
        } catch (IOException e) {
            s.append("logcat not available: ").append(e.getMessage()).append('\n');
        }
        return s.toString();
    }
}
