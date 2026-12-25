// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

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
        check("the test card isn't the expected game", false, ok.isExpectedGame());
        check("game title match", true, Game.matches("Soulcalibur VI"));
        check("other title", false, Game.matches("TEKKEN 7"));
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

        check("phone storage", "/storage/emulated/0/Games/T7", StoragePath.of("primary:Games/T7"));
        check("sd card", "/storage/1A2B-3C4D/T7", StoragePath.of("1A2B-3C4D:T7"));
        check("cloud folder", null, StoragePath.of("acc=1;doc=2"));

        check("right", DpadMath.RIGHT, DpadMath.direction(90, 5, 100));
        check("down back", DpadMath.DOWN | DpadMath.LEFT, DpadMath.direction(-70, 70, 100));
        check("up forward", DpadMath.UP | DpadMath.RIGHT, DpadMath.direction(60, -60, 100));
        check("centre", 0, DpadMath.direction(3, 3, 100));

        LogExport.Scrubber s = new LogExport.Scrubber("/storage/emulated/0/My Games/T7");
        check("game path is removed", "open <game>/eboot.bin", s.clean("open /storage/emulated/0/My Games/T7/eboot.bin"));
        check("other storage paths are removed", "x <storage> y", s.clean("x /storage/emulated/0/Pictures/a.jpg y"));

        check("memory kill is named", true, RunReport.describe("stage=STARTING\nstage=RUNNING\nstage=FIRST_FRAME\n", 3).contains("memory"));
        check("no false success", true, RunReport.describe("stage=STARTING\n", 5).startsWith("The core stopped before"));
        check("driver failure", true, RunReport.describe("stage=STARTING\nerror=DRIVER_LOAD_FAILED detail=x.so\n", 5).contains("driver didn't load"));
        System.out.println(failed == 0 ? "ALL PASS" : failed + " FAILED");
        if (failed != 0) System.exit(1);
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
