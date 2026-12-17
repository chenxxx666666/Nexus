package com.nexus.start;

import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Paths;

/** Run with a GitHub release JSON response and the matching downloaded Nexus.apk. */
public class UpdateReleaseTest {
    interface Check { void run() throws Exception; }

    static void reject(Check check) {
        try {
            check.run();
        } catch (Exception expected) {
            return;
        }
        throw new AssertionError("Expected rejection");
    }

    public static void main(String[] args) throws Exception {
        String json = new String(Files.readAllBytes(Paths.get(args[0])), "UTF-8");
        UpdateRelease release = UpdateRelease.parse(new JSONObject(json));
        byte[] apk = Files.readAllBytes(Paths.get(args[1]));
        if (release.newerThan(release.version)) throw new AssertionError();
        UpdateRelease sample = new UpdateRelease("1.10", release.digest, release.size, "");
        if (!sample.newerThan("1.9") || sample.newerThan("1.10.0") || sample.newerThan("2.0"))
            throw new AssertionError("Numeric version comparison");
        reject(() -> UpdateRelease.parse(new JSONObject(json).put("draft",true)));
        reject(() -> UpdateRelease.parse(new JSONObject(json).put("prerelease",true)));
        reject(() -> UpdateRelease.parse(new JSONObject(json).put("tag_name","v1.23-beta")));
        for (String key : new String[]{"name","state","browser_download_url","digest","size"}) {
            JSONObject altered = new JSONObject(json);
            altered.getJSONArray("assets").getJSONObject(0).put(key, "invalid");
            reject(() -> UpdateRelease.parse(altered));
        }
        release.copyVerified(new ByteArrayInputStream(apk), new ByteArrayOutputStream());
        reject(() -> release.copyVerified(new ByteArrayInputStream(apk,0,apk.length-1),new ByteArrayOutputStream()));
        apk[0] ^= 1;
        reject(() -> release.copyVerified(new ByteArrayInputStream(apk), new ByteArrayOutputStream()));
        System.out.println("PASS Nexus " + release.version + " release, versions, metadata, SHA-256 and damaged APK rejection");
    }
}
