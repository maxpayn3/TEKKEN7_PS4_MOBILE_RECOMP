// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Starts ps4recomp, a separate program that comes with this app, and reads the lines that it prints.
 * It turns the player's own PS4 program into code for this phone's processor. The app gives it a
 * file and gets a file back; the two share no code. The result stays in the app's private folder.
 */
final class NativeConverter {
    static final class Stopped extends IOException {
        Stopped() { super("stopped"); }
    }

    private final File program;
    private Process process;
    private boolean stopped;

    NativeConverter(File program) {
        this.program = program;
    }

    /** Android only starts programs from the folder that the app's libraries were unpacked to. */
    static NativeConverter of(Context c) {
        return new NativeConverter(new File(c.getApplicationInfo().nativeLibraryDir, "libps4convert.so"));
    }

    /** Runs our own small test programs on this phone's processor and compares every result. */
    String check(File pack, File folder) throws IOException {
        return run(null, done -> {}, "check", pack.getPath(), folder.getPath());
    }

    /** Converts a program that has a path. Progress goes from 0 to 1000. Returns the counts. */
    String convert(File in, File out, IntConsumer progress) throws IOException {
        return run(null, progress, "convert", in.getPath(), out.getPath());
    }

    /** Converts a program that Android only hands over as a stream. */
    String convert(InputStream in, File out, IntConsumer progress) throws IOException {
        return run(in, progress, "convert", "-", out.getPath());
    }

    /** The same with the places that earlier runs noted, and the address that the game gave its program. */
    String convert(File in, InputStream stream, File out, Kept kept, IntConsumer progress) throws IOException {
        return run(stream, progress, "convert", stream == null ? in.getPath() : "-", out.getPath(),
                kept.base, kept.notes.getPath(), kept.notes.getPath() + ".stops");
    }

    /** The converted code of the game itself, which the core keeps under its print and its address. */
    static final class Kept {
        final File code, notes;
        final String base;

        private Kept(File code) {
            String name = code.getName(), id = name.substring(0, name.length() - ".native".length());
            this.code = code;
            base = id.substring(id.indexOf('-') + 1);
            notes = new File(code.getParentFile(), id + ".notes");
        }

        /** The biggest one: the others are small libraries of the same game. Null when there is none. */
        static Kept in(File folder) {
            File[] all = folder.listFiles((d, name) -> name.matches("[0-9a-f]{16}-[0-9a-f]+\\.native"));
            if (all == null || all.length == 0) return null;
            return new Kept(java.util.Collections.max(Arrays.asList(all), java.util.Comparator.comparingLong(File::length)));
        }

        /** True when a run met places since that the code lacks, or when this app writes another format. */
        boolean isBehind() { return notes.lastModified() > code.lastModified() || formatOf(code) != FORMAT; }
    }

    /** The form of the files that this app's converter writes and its core reads. */
    static final int FORMAT = 6;

    /** 0 when it is no converted code. */
    static int formatOf(File code) {
        byte[] start = new byte[12];
        try (java.io.DataInputStream in = new java.io.DataInputStream(Files.newInputStream(code.toPath()))) {
            in.readFully(start);
        } catch (IOException e) {
            return 0;
        }
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(start).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        return new String(start, 0, 8, StandardCharsets.US_ASCII).equals("P4RNAT01") ? b.getInt(8) : 0;
    }

    /** Which game the kept code is from: its title and version, as its own files name them. */
    private static File origin(File folder) { return new File(folder, "game.holds"); }

    private static String nameOf(GameSource source) { return source.check.titleId + " " + source.check.version; }

    static void remember(File folder, GameSource source) throws IOException {
        Files.write(origin(folder).toPath(), nameOf(source).getBytes(StandardCharsets.UTF_8));
    }

    /** True when this game's code is there already and nothing has to be made again. */
    static boolean isReady(File folder, GameSource source) {
        File fresh = new File(folder, "eboot.native");
        Kept kept = Kept.in(folder);
        boolean isThere = formatOf(fresh) == FORMAT || kept != null && !kept.isBehind();
        try {
            return isThere && nameOf(source).equals(new String(Files.readAllBytes(origin(folder).toPath()), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return false;
        }
    }

    synchronized void stop() {
        stopped = true;
        if (process != null) process.destroy();
    }

    private String run(InputStream feed, IntConsumer progress, String... what) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(program.getPath());
        command.addAll(Arrays.asList(what));
        Process p;
        synchronized (this) {
            if (stopped) throw new Stopped();
            p = process = new ProcessBuilder(command).redirectErrorStream(true).start();
        }
        StringBuilder report = new StringBuilder();
        String error = null;
        try {
            // The program reads all of its input before it prints anything.
            IOException unread = null;
            try (OutputStream to = p.getOutputStream()) {
                if (feed != null) feed.transferTo(to);
            } catch (IOException e) {
                unread = e; // what the program says about it counts, if it says anything
            }
            try (BufferedReader lines = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = lines.readLine()) != null; ) {
                    if (line.startsWith("progress ")) progress.accept(Integer.parseInt(line.substring(9)));
                    else if (line.startsWith("error ")) error = line.substring(6);
                    else report.append(line).append('\n');
                }
            } catch (IOException e) {
                error = "the converter went away";
            }
            int code = p.waitFor();
            synchronized (this) {
                if (stopped) throw new Stopped();
            }
            if (feed != null && unread != null && error == null) error = "the game's program can't be read";
            if (error == null && code != 0) error = "the converter ended with code " + code;
            if (error != null) throw new IOException(error);
            return report.toString();
        } catch (InterruptedException e) {
            throw new Stopped();
        } finally {
            p.destroy();
            synchronized (this) {
                process = null;
            }
        }
    }

    /** Converts the game's eboot.bin from wherever it is. */
    String convertGame(Context c, GameSource source, Kept kept, File out, IntConsumer progress) throws IOException {
        if (source.way != GameSource.Way.USB_PICKER) {
            File in = new File(source.check.root, "eboot.bin");
            return kept == null ? convert(in, out, progress) : convert(in, null, out, kept, progress);
        }
        String inside = source.check.inside;
        try (InputStream in = new PickedTree(c, android.net.Uri.parse(new Prefs(c).gameTree()))
                .open(inside.isEmpty() ? "eboot.bin" : inside + "/eboot.bin")) {
            return kept == null ? convert(in, out, progress) : convert(null, in, out, kept, progress);
        }
    }

    static File folder(Context c) { return new File(c.getFilesDir(), "native"); }
    static File code(Context c) { return new File(folder(c), "eboot.native"); }
    /** Counts only, for the player and for the log. */
    static File report(Context c) { return new File(folder(c), "report.txt"); }

    static void write(Context c, String text) {
        try {
            Files.write(report(c).toPath(), text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            android.util.Log.w("CATONIX", "the converter's report could not be saved");
        }
    }
}
