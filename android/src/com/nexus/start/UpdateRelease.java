package com.nexus.start;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;

/** Only accept the stable Nexus APK published by this repository. */
final class UpdateRelease {
    private static final String REPO = "chenxxx666666/Nexus";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    final String version, url, digest, notes;
    final long size;

    UpdateRelease(String version, String digest, long size, String notes) throws IOException {
        if (!version.matches("[0-9]{1,6}(\\.[0-9]{1,6}){1,2}") ||
                !digest.matches("sha256:[0-9a-f]{64}") || size <= 0 || size > 64L * 1024 * 1024)
            throw new IOException("Invalid release");
        this.version = version;
        this.digest = digest;
        this.size = size;
        this.notes = notes.length() > 600 ? notes.substring(0, 600) + "…" : notes;
        url = "https://github.com/" + REPO + "/releases/download/v" + version + "/Nexus.apk";
    }

    boolean newerThan(String installed) {
        String[] next = version.split("\\."), current = installed.split("\\.");
        for (int i = 0; i < 3; i++) {
            int a = i < next.length ? Integer.parseInt(next[i]) : 0;
            int b = i < current.length ? Integer.parseInt(current[i]) : 0;
            if (a != b) return a > b;
        }
        return false;
    }

    static UpdateRelease fetch() throws Exception {
        HttpsURLConnection http = (HttpsURLConnection) new URL(API).openConnection();
        http.setConnectTimeout(8000);
        http.setReadTimeout(10000);
        http.setUseCaches(false);
        http.setInstanceFollowRedirects(false);
        http.setRequestProperty("Accept", "application/vnd.github+json");
        http.setRequestProperty("User-Agent", "Nexus-Android-Updater");
        try {
            if (http.getResponseCode() != 200) throw new IOException("Release unavailable");
            try (InputStream input = http.getInputStream()) {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] block = new byte[8192];
                for (int n; (n = input.read(block)) != -1;) {
                    if (buffer.size() + n > 512 * 1024) throw new IOException("Oversized response");
                    buffer.write(block, 0, n);
                }
                return parse(new JSONObject(buffer.toString("UTF-8")));
            }
        } finally {
            http.disconnect();
        }
    }

    static UpdateRelease parse(JSONObject json) throws Exception {
        String tag = json.getString("tag_name");
        if (tag.startsWith("v") && !json.getBoolean("draft") && !json.getBoolean("prerelease")) {
            JSONArray assets = json.getJSONArray("assets");
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.getJSONObject(i);
                if (!"uploaded".equals(asset.optString("state")) || !"Nexus.apk".equals(asset.optString("name"))) continue;
                UpdateRelease release = new UpdateRelease(tag.substring(1), asset.getString("digest"),
                        asset.getLong("size"), json.optString("body", "").trim());
                if (release.url.equals(asset.getString("browser_download_url"))) return release;
            }
        }
        throw new IOException("Missing stable APK");
    }

    void copyVerified(InputStream in, OutputStream out) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        long count = 0;
        byte[] bytes = new byte[32768];
        for (int n; (n = in.read(bytes)) != -1;) {
            if ((count += n) > size) throw new IOException("Oversized download");
            sha.update(bytes, 0, n);
            out.write(bytes, 0, n);
        }
        StringBuilder actual = new StringBuilder("sha256:");
        for (byte b : sha.digest()) actual.append(String.format(Locale.US, "%02x", b & 255));
        if (count != size || !digest.equals(actual.toString())) throw new IOException("Checksum mismatch");
    }
}
