// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

/** Turns the document id of a picked folder ("primary:Games/SC6") into its real path. */
final class StoragePath {
    private StoragePath() {}

    static String of(String documentId) {
        if (documentId == null) return null;
        int colon = documentId.indexOf(':');
        if (colon <= 0) return null;
        String volume = documentId.substring(0, colon);
        String rest = documentId.substring(colon + 1);
        if (volume.equals("raw")) return rest.startsWith("/storage/") ? rest : null;
        String base;
        if (volume.equals("primary")) base = "/storage/emulated/0";
        else if (volume.equals("home")) base = "/storage/emulated/0/Documents";
        else if (volume.matches("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}")) base = "/storage/" + volume;
        else return null;
        return rest.isEmpty() ? base : base + "/" + rest;
    }
}
