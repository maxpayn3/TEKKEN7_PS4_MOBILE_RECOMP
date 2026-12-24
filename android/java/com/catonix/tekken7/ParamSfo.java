// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Reads the text and number entries of a PS4 param.sfo. Returns null for anything malformed. */
final class ParamSfo {
    private static final int MAGIC = 0x46535000; // "\0PSF"
    private static final int HEADER = 20;
    private static final int ENTRY = 16;
    private static final int MAX_ENTRIES = 1024;

    private ParamSfo() {}

    static Map<String, String> parse(byte[] data) {
        if (data == null || data.length < HEADER) return null;
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (b.getInt(0) != MAGIC) return null;
        int keys = b.getInt(8);
        int values = b.getInt(12);
        int count = b.getInt(16);
        if (count < 0 || count > MAX_ENTRIES || keys < HEADER || values < keys || values > data.length
                || HEADER + (long) count * ENTRY > data.length) {
            return null;
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            int e = HEADER + i * ENTRY;
            int format = b.getShort(e + 2) & 0xFFFF;
            long length = b.getInt(e + 4) & 0xFFFFFFFFL;
            long keyAt = keys + (long) (b.getShort(e) & 0xFFFF);
            long valueAt = values + (b.getInt(e + 12) & 0xFFFFFFFFL);
            if (keyAt >= data.length || valueAt + length > data.length) return null;
            String key = text(data, (int) keyAt, data.length - (int) keyAt);
            if (format == 0x0404 && length == 4) {
                out.put(key, String.format("0x%08X", b.getInt((int) valueAt)));
            } else {
                out.put(key, text(data, (int) valueAt, (int) length));
            }
        }
        return out;
    }

    private static String text(byte[] data, int at, int max) {
        int end = at;
        while (end < at + max && data[end] != 0) end++;
        return new String(data, at, end - at, StandardCharsets.UTF_8);
    }
}
