package com.nexus.start;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 浏览历史与下载记录的本地存储（SharedPreferences + JSON），不涉及任何网络。
 */
final class Store {

    static final String PREF = "nexus.browser";
    static final int MAX_HISTORY = 800;

    private Store() {
    }

    static final class Item {
        public String url = "";
        public String title = "";
        public String name = "";
        public String mime = "";
        public String user = "";
        public String pass = "";
        public long time;
        public long id;
        public long size;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    // ---------------- 历史 ----------------

    static void addHistory(Context ctx, String url, String title) {
        if (url == null) return;
        String u = url.trim();
        if (u.isEmpty() || u.startsWith("about:") || u.startsWith("data:") || u.startsWith("javascript:")) {
            return;
        }
        try {
            JSONArray arr = readArray(ctx, "history");
            JSONArray next = new JSONArray();
            JSONObject head = new JSONObject();
            head.put("u", u);
            head.put("t", title == null ? "" : title);
            head.put("ts", System.currentTimeMillis());
            next.put(head);
            for (int i = 0; i < arr.length() && next.length() < MAX_HISTORY; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (u.equals(o.optString("u"))) continue;
                next.put(o);
            }
            prefs(ctx).edit().putString("history", next.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    static void updateHistoryTitle(Context ctx, String url, String title) {
        if (url == null || title == null || title.trim().isEmpty()) return;
        JSONArray arr = readArray(ctx, "history");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null || !url.equals(o.optString("u"))) continue;
            if (title.equals(o.optString("t"))) return;
            try {
                o.put("t", title);
                prefs(ctx).edit().putString("history", arr.toString()).apply();
            } catch (Exception ignored) {}
            return;
        }
    }

    static List<Item> history(Context ctx) {
        List<Item> out = new ArrayList<Item>();
        JSONArray arr = readArray(ctx, "history");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Item it = new Item();
            it.url = o.optString("u");
            it.title = o.optString("t");
            it.time = o.optLong("ts");
            if (it.url.isEmpty()) continue;
            out.add(it);
        }
        return out;
    }

    static void removeHistory(Context ctx, String url) {
        try {
            JSONArray arr = readArray(ctx, "history");
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (url != null && url.equals(o.optString("u"))) continue;
                next.put(o);
            }
            prefs(ctx).edit().putString("history", next.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    static void clearHistory(Context ctx) {
        prefs(ctx).edit().remove("history").apply();
    }

    static void migrateHomeHistory(Context ctx, String raw) {
        SharedPreferences prefs = prefs(ctx);
        if (prefs.getBoolean("home_history_migrated", false) || raw == null || raw.length() > 1500000) return;
        try {
            JSONArray imported = new JSONArray(raw);
            java.util.HashMap<String, JSONObject> visits = new java.util.HashMap<>();
            JSONArray existing = readArray(ctx, "history");
            for (int i = 0; i < existing.length(); i++) {
                JSONObject item = existing.optJSONObject(i);
                if (item != null) visits.put(item.optString("u"), item);
            }
            long now = System.currentTimeMillis();
            for (int i = 0; i < Math.min(imported.length(), 500); i++) {
                JSONObject old = imported.optJSONObject(i);
                if (old == null) continue;
                String url = old.optString("url");
                long timestamp = old.optLong("timestamp");
                if (!BrowserActivity.isWebUrl(url) || url.length() > 4096 || timestamp <= 0 || timestamp > now) continue;
                JSONObject prior = visits.get(url);
                if (prior != null && prior.optLong("ts") >= timestamp) continue;
                JSONObject row = new JSONObject();
                row.put("u", url);
                row.put("t", old.optString("title"));
                row.put("ts", timestamp);
                visits.put(url, row);
            }
            ArrayList<JSONObject> rows = new ArrayList<>(visits.values());
            java.util.Collections.sort(rows, (a, b) -> Long.compare(b.optLong("ts"), a.optLong("ts")));
            JSONArray joined = new JSONArray();
            for (int i = 0; i < Math.min(rows.size(), MAX_HISTORY); i++) joined.put(rows.get(i));
            prefs.edit().putString("history", joined.toString()).putBoolean("home_history_migrated", true).apply();
        } catch (Exception ignored) {}
    }

    // ---------------- 下载 ----------------

    static void addDownload(Context ctx, Item item) {
        try {
            JSONArray arr = readArray(ctx, "downloads");
            JSONArray next = new JSONArray();
            JSONObject head = new JSONObject();
            head.put("u", item.url == null ? "" : item.url);
            head.put("n", item.name == null ? "" : item.name);
            head.put("m", item.mime == null ? "" : item.mime);
            head.put("ts", System.currentTimeMillis());
            head.put("id", item.id);
            head.put("sz", item.size);
            next.put(head);
            for (int i = 0; i < arr.length() && next.length() < 200; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (o.optLong("id") == item.id) continue;
                next.put(o);
            }
            prefs(ctx).edit().putString("downloads", next.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    static List<Item> downloads(Context ctx) {
        List<Item> out = new ArrayList<Item>();
        JSONArray arr = readArray(ctx, "downloads");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Item it = new Item();
            it.url = o.optString("u");
            it.name = o.optString("n");
            it.mime = o.optString("m");
            it.time = o.optLong("ts");
            it.id = o.optLong("id");
            it.size = o.optLong("sz");
            out.add(it);
        }
        return out;
    }

    static void removeDownload(Context ctx, long id) {
        try {
            JSONArray arr = readArray(ctx, "downloads");
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (o.optLong("id") == id) continue;
                next.put(o);
            }
            prefs(ctx).edit().putString("downloads", next.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    static void clearDownloads(Context ctx) {
        prefs(ctx).edit().remove("downloads").apply();
    }

    // ---------------- 书签 ----------------

    static void addBookmark(Context ctx, String url, String title) {
        if (url == null || url.isEmpty()) return;
        try {
            JSONArray arr = readArray(ctx, "bookmarks");
            JSONArray next = new JSONArray();
            JSONObject head = new JSONObject();
            head.put("u", url);
            head.put("t", title == null ? "" : title);
            head.put("ts", System.currentTimeMillis());
            next.put(head);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (url.equals(o.optString("u"))) continue;
                next.put(o);
            }
            prefs(ctx).edit().putString("bookmarks", next.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    static boolean isBookmarked(Context ctx, String url) {
        JSONArray arr = readArray(ctx, "bookmarks");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && url != null && url.equals(o.optString("u"))) return true;
        }
        return false;
    }

    static void removeBookmark(Context ctx, String url) {
        try {
            JSONArray arr = readArray(ctx, "bookmarks");
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (url != null && url.equals(o.optString("u"))) continue;
                next.put(o);
            }
            prefs(ctx).edit().putString("bookmarks", next.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    static List<Item> bookmarks(Context ctx) {
        List<Item> out = new ArrayList<Item>();
        JSONArray arr = readArray(ctx, "bookmarks");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Item it = new Item();
            it.url = o.optString("u");
            it.title = o.optString("t");
            it.time = o.optLong("ts");
            if (it.url.isEmpty()) continue;
            out.add(it);
        }
        return out;
    }

    // ---------------- 用户脚本 ----------------

    static void addScript(Context ctx, String name, String code) {
        try {
            JSONArray arr = readArray(ctx, "scripts");
            JSONArray next = new JSONArray();
            JSONObject head = new JSONObject();
            head.put("n", name == null ? "" : name);
            head.put("c", code == null ? "" : code);
            head.put("ts", System.currentTimeMillis());
            next.put(head);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (name != null && name.equals(o.optString("n"))) continue;
                next.put(o);
            }
            prefs(ctx).edit().putString("scripts", next.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    static List<Item> scripts(Context ctx) {
        List<Item> out = new ArrayList<Item>();
        JSONArray arr = readArray(ctx, "scripts");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Item it = new Item();
            it.name = o.optString("n");
            it.url = o.optString("c");
            it.time = o.optLong("ts");
            out.add(it);
        }
        return out;
    }

    static void removeScript(Context ctx, String name) {
        try {
            JSONArray arr = readArray(ctx, "scripts");
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (name != null && name.equals(o.optString("n"))) continue;
                next.put(o);
            }
            prefs(ctx).edit().putString("scripts", next.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    // ---------------- 密码 ----------------

    static void addPassword(Context ctx, String site, String user, String pass) {
        try {
            JSONArray arr = readArray(ctx, "passwords");
            JSONArray next = new JSONArray();
            JSONObject head = new JSONObject();
            head.put("s", site == null ? "" : site);
            head.put("u", user == null ? "" : user);
            head.put("p", pass == null ? "" : pass);
            head.put("ts", System.currentTimeMillis());
            next.put(head);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (site != null && site.equals(o.optString("s"))
                        && user != null && user.equals(o.optString("u"))) continue;
                next.put(o);
            }
            prefs(ctx).edit().putString("passwords", next.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    static List<Item> passwords(Context ctx) {
        List<Item> out = new ArrayList<Item>();
        JSONArray arr = readArray(ctx, "passwords");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Item it = new Item();
            it.name = o.optString("s");
            it.user = o.optString("u");
            it.pass = o.optString("p");
            it.time = o.optLong("ts");
            out.add(it);
        }
        return out;
    }

    static void removePassword(Context ctx, String site, String user) {
        try {
            JSONArray arr = readArray(ctx, "passwords");
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (site != null && site.equals(o.optString("s"))
                        && user != null && user.equals(o.optString("u"))) continue;
                next.put(o);
            }
            prefs(ctx).edit().putString("passwords", next.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private static JSONArray readArray(Context ctx, String key) {
        try {
            String raw = prefs(ctx).getString(key, "");
            if (raw == null || raw.isEmpty()) return new JSONArray();
            return new JSONArray(raw);
        } catch (Exception e) {
            return new JSONArray();
        }
    }
}