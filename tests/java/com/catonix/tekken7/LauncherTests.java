// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Checks of the launcher's own logic, run on a plain JVM. Argument: a folder from make_game.py. */
public final class LauncherTests {
    private static int failed;

    private static void check(String what, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        System.out.println((ok ? "PASS " : "FAIL ") + what + (ok ? "" : ": expected " + expected + ", got " + actual));
        if (!ok) failed++;
    }

    public static void main(String[] args) throws IOException {
        File game = new File(args[0]);
        GameCheck ok = GameCheck.inspect(game);
        check("a complete folder can start", GameCheck.Problem.NONE, ok.problem);
        check("title id", "CATX00001", ok.titleId);
        check("version", "01.00", ok.version);
        check("the test card isn't Tekken 7", false, ok.isTekken7());
        check("parent folder finds the game inside", game, GameCheck.inspect(game.getParentFile()).root);

        Path empty = Files.createTempDirectory("empty");
        check("empty folder", GameCheck.Problem.NO_EBOOT, GameCheck.inspect(empty.toFile()).problem);
        check("missing folder", GameCheck.Problem.NO_FOLDER, GameCheck.inspect(new File("/nowhere")).problem);
        Files.write(empty.resolve("eboot.bin"), "hello".getBytes());
        check("a text file named eboot.bin", GameCheck.Problem.NOT_PS4_PROGRAM, GameCheck.inspect(empty.toFile()).problem);
        Files.copy(new File(game, "eboot.bin").toPath(), empty.resolve("eboot.bin"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        check("no param.sfo", GameCheck.Problem.NO_PARAM, GameCheck.inspect(empty.toFile()).problem);

        byte[] elf = Files.readAllBytes(new File(game, "eboot.bin").toPath());
        check("container without protection", GameCheck.Problem.NONE, GameCheck.checkHeader(container(elf, 0x800)));
        check("protected container", GameCheck.Problem.PROTECTED, GameCheck.checkHeader(container(elf, 0x802)));

        byte[] sfo = Files.readAllBytes(new File(game, "sce_sys/param.sfo").toPath());
        check("sfo number", "0x05050001", ParamSfo.parse(sfo).get("SYSTEM_VER"));
        for (int cut = 0; cut < sfo.length; cut++) ParamSfo.parse(java.util.Arrays.copyOf(sfo, cut));
        for (int i = 0; i < sfo.length; i++) {
            byte[] bad = sfo.clone();
            bad[i] = (byte) 0xFF;
            ParamSfo.parse(bad);
        }
        check("damaged sfo files never throw", true, true);

        check("phone storage", List.of("/storage/emulated/0/Games/T7"), StoragePath.of("primary:Games/T7"));
        check("sd card or exFAT pendrive", List.of("/storage/1A2B-3C4D/T7", "/mnt/media_rw/1A2B-3C4D/T7"),
                StoragePath.of("1A2B-3C4D:T7"));
        check("NTFS pendrive, whole drive", List.of("/storage/7C08A5B508A56F0E", "/mnt/media_rw/7C08A5B508A56F0E"),
                StoragePath.of("7C08A5B508A56F0E:"));
        check("cloud folder", List.of(), StoragePath.of("acc=1;doc=2"));

        // The same game as Android's file picker shows it: names and streams, no paths.
        MemoryFolder drive = new MemoryFolder(game.toPath(), "PS4/My game/");
        GameCheck onDrive = GameCheck.inspect(drive);
        check("a pendrive folder can start", GameCheck.Problem.NONE, onDrive.problem);
        check("the game is found two levels down", "PS4/My game", onDrive.inside);
        check("title id from the pendrive", "CATX00001", onDrive.titleId);
        drive.files.put("PS4/My game/param.sfo", drive.files.remove("PS4/My game/sce_sys/param.sfo"));
        check("param.sfo next to eboot.bin", GameCheck.Problem.NONE, GameCheck.inspect(drive).problem);
        drive.broken = true;
        check("a drive that stops answering", GameCheck.Problem.UNREADABLE, GameCheck.inspect(drive).problem);

        check("small system files are copied", true, PickedTree.wantsRealCopy("sce_sys/icon0.png", 90000));
        check("game data is never copied", false, PickedTree.wantsRealCopy("eboot.bin", 1000));

        check("right", DpadMath.RIGHT, DpadMath.direction(90, 5, 100));
        check("down back", DpadMath.DOWN | DpadMath.LEFT, DpadMath.direction(-70, 70, 100));
        check("up forward", DpadMath.UP | DpadMath.RIGHT, DpadMath.direction(60, -60, 100));
        check("centre", 0, DpadMath.direction(3, 3, 100));

        LogExport.Scrubber s = new LogExport.Scrubber(List.of(
                "/storage/emulated/0/My Games/T7", "/mnt/media_rw/1A2B-3C4D/My Games/T7", "1A2B-3C4D:My Games/T7"));
        check("game path is removed", "open <game>/eboot.bin", s.clean("open /storage/emulated/0/My Games/T7/eboot.bin"));
        check("other storage paths are removed", "x <storage> y", s.clean("x /storage/emulated/0/Pictures/a.jpg y"));

        check("pendrive path is removed", "open <game>/eboot.bin", s.clean("open /mnt/media_rw/1A2B-3C4D/My Games/T7/eboot.bin"));
        check("picker address is removed", "no <document> now", s.clean("no content://com.android.externalstorage.documents/tree/1A2B-3C4D%3AMy%20Games now"));

        check("a drive that came back is not blamed", false, RunReport.describe("stage=RUNNING\nstage=FIRST_FRAME\nerror=DRIVE_LOST detail=I/O error\nstage=DRIVE_BACK\n", 1).contains("pendrive disconnected"));
        check("lost drive is named", true, RunReport.describe("stage=RUNNING\nstage=FIRST_FRAME\nerror=DRIVE_LOST detail=I/O error\n", 1).contains("pendrive disconnected"));
        check("read error is named", true, RunReport.describe("stage=STARTING\nstage=RUNNING\nerror=GAME_READ_FAILED detail=I/O error\n", 5).contains("pendrive"));
        check("a pulled pendrive is named", true, RunReport.describe("stage=STARTING\nstage=SOURCE_USB_DIRECT\nstage=RUNNING\n", 2).contains("came loose"));
        check("a crash is not called a memory kill", true, RunReport.describe("stage=STARTING\nstage=SOURCE_USB_PICKER\nstage=RUNNING\nerror=CRASH detail=SIGSEGV in a.so+0x1\nerror=CORE_STOPPED detail=see the end of the core log\n", 2).contains("the emulator crashed"));
        check("memory kill is named", true, RunReport.describe("stage=STARTING\nstage=RUNNING\nstage=FIRST_FRAME\n", 3).contains("memory"));
        check("no false success", true, RunReport.describe("stage=STARTING\n", 5).startsWith("The core stopped before"));
        check("driver failure", true, RunReport.describe("stage=STARTING\nerror=DRIVER_LOAD_FAILED detail=x.so\n", 5).contains("driver didn't load"));
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed != 0) System.exit(1);
    }

    /** A folder that only has names and streams. */
    private static final class MemoryFolder implements GameSource.Folder {
        final java.util.TreeMap<String, byte[]> files = new java.util.TreeMap<>();
        boolean broken;

        MemoryFolder(Path from, String at) throws IOException {
            try (java.util.stream.Stream<Path> all = Files.walk(from)) {
                for (Path p : (Iterable<Path>) all.filter(Files::isRegularFile)::iterator) {
                    files.put(at + from.relativize(p), Files.readAllBytes(p));
                }
            }
        }

        @Override
        public boolean exists() { return true; }

        @Override
        public List<String> folders(String path) {
            String start = path.isEmpty() ? "" : path + "/";
            java.util.TreeSet<String> names = new java.util.TreeSet<>();
            for (String f : files.keySet()) {
                int slash = f.startsWith(start) ? f.indexOf('/', start.length()) : -1;
                if (slash > 0) names.add(f.substring(start.length(), slash));
            }
            return List.copyOf(names);
        }

        @Override
        public boolean isFile(String path) { return files.containsKey(path); }

        @Override
        public boolean isFolder(String path) { return files.keySet().stream().anyMatch(f -> f.startsWith(path + "/")); }

        @Override
        public java.io.InputStream open(String path) throws IOException {
            if (broken) throw new IOException();
            return new java.io.ByteArrayInputStream(files.get(path));
        }
    }

    private static ByteBuffer container(byte[] elf, long flags) {
        ByteBuffer b = ByteBuffer.allocate(0x40 + elf.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.putInt(0, 0x1D3D154F).putShort(0x18, (short) 1).putLong(0x20, flags);
        b.position(0x40);
        b.put(elf);
        b.position(0);
        return b;
    }
}
