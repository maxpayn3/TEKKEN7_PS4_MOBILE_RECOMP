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
