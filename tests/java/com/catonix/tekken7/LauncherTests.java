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

    /** The sender against a small server on this machine. */
    /** Names the buttons that touch each other or the edge. */
    private static String crowded(PadLayout.Kind kind, float aspect) {
        PadLayout l = PadLayout.standard(kind, aspect);
        StringBuilder s = new StringBuilder();
        for (String a : kind.names) {
            PadLayout.Spot p = l.spots.get(a);
            if (p.x * aspect < p.r || (1 - p.x) * aspect < p.r || p.y < p.r || 1 - p.y < p.r) s.append(a).append(" edge; ");
            for (String b : kind.names) {
                PadLayout.Spot q = l.spots.get(b);
                if (a.compareTo(b) < 0 && Math.hypot((p.x - q.x) * aspect, p.y - q.y) < p.r + q.r) {
                    s.append(a).append(' ').append(b).append("; ");
                }
            }
        }
        return s.toString();
    }

    private static void reports() throws Exception {
        java.util.List<String> got = new java.util.ArrayList<>();
        int[] answer = {201};
        com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/report", x -> {
            got.add(x.getRequestMethod() + " " + x.getRequestHeaders().getFirst("X-Phone") + " "
                    + x.getRequestBody().readAllBytes().length);
            byte[] body = "{\"id\":\"0a1b2c3d\"}\n".getBytes();
            x.sendResponseHeaders(answer[0], body.length);
            x.getResponseBody().write(body);
            x.close();
        });
        server.start();
        try {
            String to = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/report";
            java.util.Map<String, String> facts = java.util.Map.of("X-Phone", "Nothing\r\nA059");
            check("a report gets its number", "0a1b2c3d", ReportUpload.send(to, new byte[5000], facts));
            check("what the server got", "[POST Nothing  A059 5000]", got.toString());
            for (int code : new int[] {429, 500}) {
                answer[0] = code;
                String why = "sent";
                try {
                    ReportUpload.send(to, new byte[10], facts);
                } catch (java.io.IOException e) {
                    why = e.getMessage();
                }
                check("refused with " + code, code == 429 ? "the server is busy, try again later"
                        : "the server answered 500", why);
            }
        } finally {
            server.stop(0);
        }
        check("the crash in few words", "CRASH detail=x", ReportUpload.crash("stage=RUNNING\nerror=CRASH detail=x\nstage=END"));
        check("no crash line", "no error line", ReportUpload.crash("stage=RUNNING"));
    }

    private static void check(String what, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        System.out.println((ok ? "PASS " : "FAIL ") + what + (ok ? "" : ": expected " + expected + ", got " + actual));
        if (!ok) failed++;
    }

    public static void main(String[] args) throws Exception {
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

        reports();
        check("a crash is worth a report", true, RunReport.crashed("stage=RUNNING\nerror=CRASH detail=x", -1));
        check("a lost drive is not", false, RunReport.crashed("error=DRIVE_LOST\nerror=CORE_STOPPED", -1));
        check("closing the game is not", false, RunReport.crashed("stage=RUNNING\nstage=FIRST_FRAME", RunReport.REASON_USER_REQUESTED));
        check("running out of memory is", true, RunReport.crashed("stage=RUNNING", RunReport.REASON_LOW_MEMORY));

        Pace pace = new Pace(null);
        for (int i = 0; i < 40; i++) pace.took(9);
        check("a quick phone keeps the pace", 33L, pace.next(33));
        for (int i = 0; i < 40; i++) pace.took(150);
        check("a busy phone draws a quarter of the time at most", true, pace.next(33) >= 450 && pace.next(33) <= 1000);
        for (int i = 0; i < 40; i++) pace.took(9);
        check("and comes back to the pace", 33L, pace.next(33));

        for (PadLayout.Kind kind : PadLayout.Kind.values()) {
            PadLayout pad = PadLayout.standard(kind, 2.2f);
            check(kind + ": the standard has every button", kind.names.length, pad.spots.size());
            check(kind + ": and no other", true, pad.spots.keySet().containsAll(java.util.Arrays.asList(kind.names)));
            check(kind + ": a finger on a button finds it", "circle",
                    pad.at(pad.spots.get("circle").x, pad.spots.get("circle").y, 2.2f));
            check(kind + ": a finger in the middle finds none", null, pad.at(0.5f, 0.4f, 2.2f));
            for (float aspect : new float[] {4 / 3f, 16 / 9f, 20 / 9f, 2.4f}) {
                check(kind + ": nothing touches or leaves the screen at " + aspect, "", crowded(kind, aspect));
            }
            pad.move("l1", 0.4f, 0.5f);
            pad.resize("l1", 1.1f);
            pad.fade(-20);
            check(kind + ": a layout comes back as it was kept", pad.text(), PadLayout.parse(kind, pad.text(), 2.2f).text());
            pad.move("l1", 7f, -3f);
            for (int i = 0; i < 40; i++) pad.resize("dpad", 1.1f);
            check(kind + ": buttons stay on the screen", true, pad.spots.get("l1").x <= 0.99f && pad.spots.get("l1").y >= 0.02f
                    && pad.spots.get("dpad").r <= 0.32f);
            check(kind + ": a layout that can't be read changes nothing", PadLayout.standard(kind, 2.2f).text(), PadLayout.parse(
                    kind, "cross=1,2;l1=a,b,c;r9=0.1,0.1,0.1;opacity=x;dpad=NaN,0.1,0.1;;=", 2.2f).text());
        }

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

        check("the game keeps its own settings", "", GameSettings.text(0, 0));
        for (int level = 1; level < GameSettings.LEVELS.length; level++) {
            String text = GameSettings.text(level, 0);
            check("settings " + level + " are for both sections", true, text.startsWith("[SystemSettings]\nr.MotionBlurQuality=")
                    && text.contains("\n\n[ConsoleVariables]\nr.MotionBlurQuality="));
            check("settings " + level + " have only plain lines", true,
                    text.lines().allMatch(l -> l.matches("|\\[[A-Za-z]+\\]|r(\\.[A-Za-z]+)+=\\d+")));
        }
        check("the original picture is the default", "", GameSettings.text(GameSettings.DEFAULT_LEVEL, 0));
        String stage = GameSettings.text(0, 1);
        check("a light stage has its settings", true, stage.contains("r.StaticMeshLODDistanceScale=2\n") && stage.contains("r.SSR.Quality=0\n"));
        String plain = GameSettings.text(0, 2);
        check("a plain stage goes further", true, plain.contains("r.StaticMeshLODDistanceScale=4\n")
                && !plain.contains("r.StaticMeshLODDistanceScale=2\n") && plain.contains("r.SSR.Quality=0\n")
                && plain.contains("grass.DensityScale=0\n"));
        check("a plain stage keeps the shadows on the fighters", true, plain.contains("r.Shadow.MaxResolution=1024\n")
                && plain.contains("r.ShadowQuality=2\n") && !plain.contains("MaxCascades"));
        check("and with fewer effects too", true, GameSettings.text(2, 2).contains("r.StaticMeshLODDistanceScale=4\n"));
        check("the stages have short names", "High Low Potato", GameSettings.shortStage(0) + " " + GameSettings.shortStage(1)
                + " " + GameSettings.shortStage(2));
        for (String fighter : new String[] {"Skeletal", "SSS", "Bloom", "AmbientOcclusion", "Emitter", "Particle", "Refraction",
                "MotionBlur", "Tonemapper", "PostProcessAA", "Anisotropy", "Streaming", "DetailMode", "MaterialQuality"}) {
            check("a light stage leaves " + fighter + " alone", false, stage.contains(fighter) || plain.contains(fighter));
        }
        String both = GameSettings.text(2, 1);
        check("a lower level wins over the light stage", true, both.contains("r.ShadowQuality=1\n") && !both.contains("r.ShadowQuality=2\n"));
        check("every setting stands once in each section", 2, both.split("r\\.ShadowQuality=", -1).length - 1);
        check("settings are left out after a run without a picture", true,
                GameSettings.stoppedLastRun("stage=STARTING\nstage=RUNNING\nstage=SETTINGS_READ\n"));
        check("settings stay after a run with a picture", false,
                GameSettings.stoppedLastRun("stage=RUNNING\nstage=SETTINGS_READ\nstage=FIRST_FRAME\nerror=CRASH\n"));
        check("settings stay when the game never read them", false, GameSettings.stoppedLastRun("stage=RUNNING\n"));

        converter(new File(args[1]), new File(args[2]), new File(game, "eboot.bin"));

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

    /** The real converter program, on a simulated phone processor. */
    private static void converter(File program, File pack, File eboot) throws IOException {
        File folder = Files.createTempDirectory("convert").toFile(), start = new File(folder, "start");
        Files.writeString(start.toPath(), "#!/bin/sh\nexec qemu-aarch64-static -cpu cortex-a710 " + program + " \"$@\"\n");
        check("the converter can start", true, start.setExecutable(true));
        check("own test programs", "own test programs on this processor: 708 of 708 right",
                new NativeConverter(start).check(pack, folder).lines().findFirst().orElse(""));
        File out = new File(folder, "a.native"), piped = new File(folder, "b.native");
        int[] last = {-1};
        String report = new NativeConverter(start).convert(eboot, out, n -> last[0] = n);
        check("a program with a path is converted", true, report.contains("\nfunctions ") && out.length() > 0);
        check("progress ends at the end", 1000, last[0]);
        try (java.io.InputStream in = Files.newInputStream(eboot.toPath())) {
            new NativeConverter(start).convert(in, piped, n -> {});
        }
        check("a program from a stream gives the same", -1L, Files.mismatch(out.toPath(), piped.toPath()));
        check("the app knows the converter's format", NativeConverter.FORMAT, NativeConverter.formatOf(out));
        check("no format in another file", 0, NativeConverter.formatOf(eboot));
        File kept = Files.createTempDirectory("kept").toFile();
        check("nothing kept yet", null, NativeConverter.Kept.in(kept));
        File code = new File(kept, "0123456789abcdef-800000000.native"), notes = new File(kept, "0123456789abcdef-800000000.notes");
        Files.write(new File(kept, "0123456789abcde0-900000000.native").toPath(), new byte[9]);
        Files.copy(out.toPath(), code.toPath());
        NativeConverter.Kept of = NativeConverter.Kept.in(kept);
        check("the game's code is the biggest", code, of.code);
        check("its address", "800000000", of.base);
        check("it is not behind without notes", false, of.isBehind());
        Files.writeString(notes.toPath(), "10\n14\n");
        check("the times could be set", true, code.setLastModified(1_700_000_000_000L) && notes.setLastModified(1_700_000_100_000L));
        check("it is behind after a run", true, of.isBehind());
        new NativeConverter(start).convert(eboot, null, code, of, n -> {});
        check("and no longer after it learned", false, of.isBehind());
        check("what it made can be read", NativeConverter.FORMAT, NativeConverter.formatOf(code));
        check("a file that is no program", "this is not a PS4 program", failure(new NativeConverter(start), pack, piped));
        check("a missing file", "the game's program can't be opened",
                failure(new NativeConverter(start), new File(folder, "none"), piped));
        NativeConverter stopped = new NativeConverter(start);
        stopped.stop();
        check("stopped before the start", "stopped", failure(stopped, eboot, piped));
        File sleeper = new File(folder, "sleeper");
        Files.writeString(sleeper.toPath(), "#!/bin/sh\necho progress 5\nexec sleep 60\n");
        check("the sleeper can start", true, sleeper.setExecutable(true));
        NativeConverter slow = new NativeConverter(sleeper);
        String why = null;
        try {
            slow.convert(eboot, piped, n -> slow.stop());
        } catch (IOException e) {
            why = e.getMessage();
        }
        check("stopped while it works", "stopped", why);
        try (java.util.stream.Stream<Path> files = Files.list(folder.toPath())) {
            check("nothing half done stays", 4L, files.count());
        }
    }

    private static String failure(NativeConverter converter, File in, File out) {
        try {
            converter.convert(in, out, n -> {});
            return null;
        } catch (IOException e) {
            return e.getMessage();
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
