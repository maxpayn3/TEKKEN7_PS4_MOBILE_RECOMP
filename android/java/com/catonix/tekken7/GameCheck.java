// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Map;

/**
 * Looks at the few things needed to start the player's own copy. It opens the headers of eboot.bin
 * and sce_sys/param.sfo and nothing else, and nothing it reads leaves the phone.
 */
final class GameCheck {
    enum Problem { NONE, NO_FOLDER, NO_EBOOT, NOT_PS4_PROGRAM, PROTECTED, NO_MODULES, NO_PARAM }

    final File root;
    final Problem problem;
    final String title;
    final String titleId;
    final String version;

    private GameCheck(File root, Problem problem, Map<String, String> sfo) {
        this.root = root;
        this.problem = problem;
        this.title = value(sfo, "TITLE");
        this.titleId = value(sfo, "TITLE_ID");
        String app = value(sfo, "APP_VER");
        this.version = app.isEmpty() ? value(sfo, "VERSION") : app;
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
            case NO_FOLDER: return "Folder not found. Pick it again.";
            case NO_EBOOT: return "No eboot.bin in this folder. Pick the folder that holds eboot.bin.";
            case NOT_PS4_PROGRAM: return "eboot.bin here is not a PS4 program.";
            case PROTECTED: return "This copy is still protected, so this app can't start it.";
            case NO_MODULES: return "The sce_module folder is missing.";
            case NO_PARAM: return "sce_sys/param.sfo is missing or damaged.";
            default: break;
        }
        String s = (title.isEmpty() ? "Unknown title" : title) + "\n" + titleId + "  v" + version;
        return isTekken7() ? s : s + "\nThis isn't Tekken 7. It may not start.";
    }

    static GameCheck inspect(File picked) {
        if (picked == null || !picked.isDirectory()) return new GameCheck(picked, Problem.NO_FOLDER, null);
        File root = findRoot(picked, 2);
        if (root == null) return new GameCheck(picked, Problem.NO_EBOOT, null);
        Problem program = checkProgram(new File(root, "eboot.bin"));
        Map<String, String> sfo = null;
        File param = new File(root, "sce_sys/param.sfo");
        if (param.isFile() && param.length() <= (1 << 20)) {
            try {
                sfo = ParamSfo.parse(Files.readAllBytes(param.toPath()));
            } catch (IOException e) {
                sfo = null;
            }
        }
        if (program != Problem.NONE) return new GameCheck(root, program, sfo);
        if (sfo == null) return new GameCheck(root, Problem.NO_PARAM, null);
        if (!new File(root, "sce_module").isDirectory()) return new GameCheck(root, Problem.NO_MODULES, sfo);
        return new GameCheck(root, Problem.NONE, sfo);
    }

    /** The picked folder, or the first one up to two levels down that holds eboot.bin. */
    private static File findRoot(File dir, int depth) {
        if (new File(dir, "eboot.bin").isFile()) return dir;
        if (depth == 0) return null;
        File[] children = dir.listFiles(File::isDirectory);
        if (children == null) return null;
        java.util.Arrays.sort(children);
        for (File child : children) {
            File found = findRoot(child, depth - 1);
            if (found != null) return found;
        }
        return null;
    }

    private static final int ELF = 0x464C457F;
    private static final int SELF = 0x1D3D154F;

    static Problem checkProgram(File eboot) {
        byte[] head = new byte[64 * 1024];
        int read = 0;
        try (InputStream in = Files.newInputStream(eboot.toPath())) {
            int n;
            while (read < head.length && (n = in.read(head, read, head.length - read)) > 0) read += n;
        } catch (IOException e) {
            return Problem.NOT_PS4_PROGRAM;
        }
        return checkHeader(ByteBuffer.wrap(head, 0, read));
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
