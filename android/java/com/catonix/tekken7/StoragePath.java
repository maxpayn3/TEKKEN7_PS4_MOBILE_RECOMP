// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import java.util.List;

/** Turns the document id of a picked folder ("primary:Games/T7") into the real paths it may have. */
final class StoragePath {
    private StoragePath() {}

    /**
     * Best first. Android shows SD cards under /storage. It shows USB drives only under
     * /mnt/media_rw, and only to apps that may manage all files.
     */
    static List<String> of(String documentId) {
        if (documentId == null) return List.of();
        int colon = documentId.indexOf(':');
        if (colon <= 0) return List.of();
        String volume = documentId.substring(0, colon);
        String rest = documentId.substring(colon + 1);
        if (volume.equals("raw")) return rest.startsWith("/storage/") ? List.of(rest) : List.of();
        String tail = rest.isEmpty() ? "" : "/" + rest;
        if (volume.equals("primary")) return List.of("/storage/emulated/0" + tail);
        if (volume.equals("home")) return List.of("/storage/emulated/0/Documents" + tail);
        // The volume's id: 1A2B-3C4D for FAT and exFAT, 16 digits for NTFS, longer for ext4.
        if (volume.matches("[0-9A-Fa-f][0-9A-Fa-f-]{3,40}")) {
            return List.of("/storage/" + volume + tail, "/mnt/media_rw/" + volume + tail);
        }
        return List.of();
    }

    static boolean onPhone(String documentId) {
        return documentId.startsWith("primary:") || documentId.startsWith("home:") || documentId.startsWith("raw:");
    }
}
