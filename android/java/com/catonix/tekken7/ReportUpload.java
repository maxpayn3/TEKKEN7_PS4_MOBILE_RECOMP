// SPDX-License-Identifier: GPL-2.0-or-later
package com.catonix.tekken7;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Sends one report to CATONIX. Called only after the player pressed the button for it. */
final class ReportUpload {
    static final String ADDRESS = "https://reports.catonix.in/v1/report";
    static final int MAX_BYTES = 4 << 20;

    private ReportUpload() {}

    /** Returns the short number that the server gave the report. */
    static String send(String address, byte[] zip, Map<String, String> facts) throws IOException {
        if (zip.length > MAX_BYTES) throw new IOException("the report is too large");
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        try {
            c.setConnectTimeout(15_000);
            c.setReadTimeout(30_000);
            c.setInstanceFollowRedirects(false);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(zip.length);
            c.setRequestProperty("Content-Type", "application/zip");
            c.setRequestProperty("User-Agent", "Tekken7-CATONIX");
            for (Map.Entry<String, String> f : facts.entrySet()) c.setRequestProperty(f.getKey(), plain(f.getValue()));
            try (OutputStream out = c.getOutputStream()) {
                out.write(zip);
            }
            int code = c.getResponseCode();
            if (code == 429 || code == 503) throw new IOException("the server is busy, try again later");
            if (code != 201) throw new IOException("the server answered " + code);
            try (InputStream in = c.getInputStream()) {
                Matcher id = Pattern.compile("\"id\":\"([0-9a-f]{8})\"")
                        .matcher(new String(in.readNBytes(1000), StandardCharsets.UTF_8));
                if (!id.find()) throw new IOException("the server's answer made no sense");
                return id.group(1);
            }
        } finally {
            c.disconnect();
        }
    }

    /** What went wrong, from the status lines, in a few words and without any path. */
    static String crash(String status) {
        String last = "";
        for (String line : status.split("\n")) {
            if (line.startsWith("error=")) last = line.substring(6);
        }
        return last.isEmpty() ? "no error line" : last;
    }

    private static String plain(String s) {
        String t = s.replaceAll("[^A-Za-z0-9 _.,:()+/-]", " ").trim();
        return t.length() > 80 ? t.substring(0, 80) : t;
    }
}
