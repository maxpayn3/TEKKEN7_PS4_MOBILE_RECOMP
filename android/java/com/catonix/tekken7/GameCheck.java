// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Looks at the few things needed to start the player's own copy. It opens the headers of eboot.bin
 * and sce_sys/param.sfo and nothing else, and nothing it reads leaves the phone.
 */
final class GameCheck {
    enum Problem { NONE, NO_FOLDER, NO_EBOOT, UNREADABLE, NOT_PS4_PROGRAM, PROTECTED, NO_MODULES, NO_PARAM }

    /** The game's own folder. Null for a folder without a real path. */
    final File root;
    /** Where the game is below the picked folder; empty for the folder itself. */
    final String inside;
    final Problem problem;
    final String title;
    final String titleId;
    final String version;

    private GameCheck(String inside, Problem problem, Map<String, String> sfo) {
        this.root = null;
        this.inside = inside;
        this.problem = problem;
        this.title = value(sfo, "TITLE");
        this.titleId = value(sfo, "TITLE_ID");
        String app = value(sfo, "APP_VER");
        this.version = app.isEmpty() ? value(sfo, "VERSION") : app;
    }

    private GameCheck(File root, GameCheck c) {
        this.root = root;
        this.inside = c.inside;
        this.problem = c.problem;
        this.title = c.title;
        this.titleId = c.titleId;
        this.version = c.version;
    }

    private static String value(Map<String, String> sfo, String key) {
        String v = sfo == null ? null : sfo.get(key);
        return v == null ? "" : v.trim();
    }

    boolean canStart() {
        return problem == Problem.NONE;
    }

    boolean isTekken7() {
        String t = title.toUpperCase(java.util.Locale.ROOT).replace(" ", "");
        return t.contains("TEKKEN7");
    }

    String describe() {
        switch (problem) {
            case NO_FOLDER: return "Folder not found. If it's on a pendrive, plug it in. Or pick the folder again.";
            case NO_EBOOT: return "No eboot.bin in this folder. Pick the folder that holds eboot.bin.";
            case UNREADABLE: return "eboot.bin can't be read. Check that the drive opens in your Files app.";
            case NOT_PS4_PROGRAM: return "eboot.bin here is not a PS4 program.";
            case PROTECTED: return "This copy is still protected, so this app can't start it.";
            case NO_MODULES: return "The sce_module folder is missing.";
            case NO_PARAM: return "sce_sys/param.sfo is missing or damaged.";
            default: break;
        }
        String s = (title.isEmpty() ? "Unknown title" : title) + "\n" + titleId + "  v" + version;
        return isTekken7() ? s : s + "\nThis isn't Tekken 7. It may not start.";
    }

    /** A folder with a real path. */
    private static final class Dir implements GameSource.Folder {
        private final File dir;

        Dir(File dir) {
            this.dir = dir;
        }

        @Override
        public boolean exists() { return dir.isDirectory(); }

        @Override
        public List<String> folders(String path) {
            List<String> names = new ArrayList<>();
            File[] children = new File(dir, path).listFiles(File::isDirectory);
            if (children != null) for (File f : children) names.add(f.getName());
            java.util.Collections.sort(names);
            return names;
        }

        @Override
        public boolean isFile(String path) { return new File(dir, path).isFile(); }

        @Override
        public boolean isFolder(String path) { return new File(dir, path).isDirectory(); }

        @Override
        public InputStream open(String path) throws IOException {
            return Files.newInputStream(new File(dir, path).toPath());
        }
    }

    static GameCheck inspect(File picked) {
        GameCheck c = inspect(new Dir(picked));
        return new GameCheck(c.inside.isEmpty() ? picked : new File(picked, c.inside), c);
    }

    static GameCheck inspect(GameSource.Folder picked) {
        if (!picked.exists()) return new GameCheck("", Problem.NO_FOLDER, null);
        String at = findRoot(picked, "", 2);
        if (at == null) return new GameCheck("", Problem.NO_EBOOT, null);
        Problem program = checkProgram(picked, below(at, "eboot.bin"));
        Map<String, String> sfo = readParam(picked, below(at, "sce_sys/param.sfo"));
        // Some copies keep it next to eboot.bin.
        if (sfo == null) sfo = readParam(picked, below(at, "param.sfo"));
        if (program != Problem.NONE) return new GameCheck(at, program, sfo);
        if (sfo == null) return new GameCheck(at, Problem.NO_PARAM, null);
        if (!picked.isFolder(below(at, "sce_module"))) return new GameCheck(at, Problem.NO_MODULES, sfo);
        return new GameCheck(at, Problem.NONE, sfo);
    }

    private static String below(String folder, String name) {
        return folder.isEmpty() ? name : folder + "/" + name;
    }

    /** The picked folder, or the first one up to two levels down that holds eboot.bin. */
    private static String findRoot(GameSource.Folder picked, String at, int depth) {
        if (picked.isFile(below(at, "eboot.bin"))) return at;
        if (depth == 0) return null;
        for (String child : picked.folders(at)) {
            String found = findRoot(picked, below(at, child), depth - 1);
            if (found != null) return found;
        }
        return null;
    }

    private static Map<String, String> readParam(GameSource.Folder picked, String path) {
        if (!picked.isFile(path)) return null;
        try (InputStream in = picked.open(path)) {
            byte[] data = in.readNBytes((1 << 20) + 1);
            return data.length > 1 << 20 ? null : ParamSfo.parse(data);
        } catch (IOException e) {
            return null;
        }
    }

    private static final int ELF = 0x464C457F;
    private static final int SELF = 0x1D3D154F;

    private static Problem checkProgram(GameSource.Folder picked, String eboot) {
        try (InputStream in = picked.open(eboot)) {
            return checkHeader(ByteBuffer.wrap(in.readNBytes(64 * 1024)));
        } catch (IOException e) {
            return Problem.UNREADABLE;
        }
    }

    static Problem checkHeader(ByteBuffer data) {
        ByteBuffer b = data.slice().order(ByteOrder.LITTLE_ENDIAN);
        if (b.limit() < 64) return Problem.NOT_PS4_PROGRAM;
        if (b.getInt(0) == ELF) return checkElf(b, 0);
        if (b.getInt(0) != SELF) return Problem.NOT_PS4_PROGRAM;
        int segments = b.getShort(0x18) & 0xFFFF;
        int elfAt = 0x20 + segments * 0x20;
        if (elfAt + 64 > b.limit()) return Problem.NOT_PS4_PROGRAM;
        for (int i = 0; i < segments; i++) {
            if ((b.getLong(0x20 + i * 0x20) & 2) != 0) return Problem.PROTECTED;
        }
        return checkElf(b, elfAt);
    }

    private static Problem checkElf(ByteBuffer b, int at) {
        boolean ok = b.getInt(at) == ELF && b.get(at + 4) == 2 && b.get(at + 5) == 1
                && (b.getShort(at + 18) & 0xFFFF) == 62;
        return ok ? Problem.NONE : Problem.NOT_PS4_PROGRAM;
    }
}
