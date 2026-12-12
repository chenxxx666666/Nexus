package com.nexus.start;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.PersistableBundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Library shortcuts and a versioned, bookmarks-only JSON transfer. */
final class LibraryPanel {
    private static final String FORMAT = "nexus.bookmarks";
    private static final int VERSION = 1;
    private static final int MAX_BOOKMARKS = 3000;
    // Limit in UTF-16 code units; also stays comfortably below practical clipboard IPC limits.
    private static final int MAX_INPUT = 300000;
    private static final int MAX_URL = 8192;
    private static final int MAX_TITLE = 1024;

    private LibraryPanel() {}

    static void show(BrowserActivity a) {
        if (a.incognito) {
            a.toast("无痕窗口不会打开常规资料库");
            return;
        }
        String[] rows = {
                "收藏与文件夹（" + Store.bookmarks(a).size() + "）",
                "最近历史记录",
                "搜索浏览历史",
                "离线页面（" + PageTools.offlineCount(a) + "）",
                "导出书签备份",
                "导入书签备份",
                "导出加密备份",
                "导入加密备份"
        };
        dialog(a, "书签与历史\n本地保存 · 由你选择是否导出")
                .setItems(rows, (d, w) -> {
                    switch (w) {
                        case 0: BookmarkFolders.show(a); break;
                        case 1:
                        case 2: a.showHistory(); break;
                        case 3: PageTools.showOffline(a); break;
                        case 4: exportBookmarks(a); break;
                        case 5: importBookmarks(a); break;
                        case 6: EncryptedBackup.showExport(a); break;
                        case 7: EncryptedBackup.showImport(a); break;
                        default: break;
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private static void exportBookmarks(BrowserActivity a) {
        List<Store.Item> bookmarks = Store.bookmarks(a);
        if (bookmarks.isEmpty()) {
            a.toast("暂无书签可以导出");
            show(a);
            return;
        }
        final String json;
        try {
            json = encode(bookmarks);
        } catch (JSONException e) {
            dialog(a, "无法导出全部书签")
                    .setMessage("此格式支持最多 " + MAX_BOOKMARKS + " 条、总长度 " + MAX_INPUT
                            + " 字符的 HTTP(S) 书签；含用户名或密码的 URL 不会被导出。可先移除不受支持的书签再试。")
                    .setPositiveButton("返回", (d, w) -> show(a)).show();
            return;
        }
        TextView preview = new TextView(a);
        preview.setText(json);
        preview.setTextColor(a.textMain);
        preview.setTypeface(android.graphics.Typeface.MONOSPACE);
        android.widget.ScrollView scroll = new android.widget.ScrollView(a);
        scroll.setPadding(a.dp(20), a.dp(8), a.dp(20), a.dp(8));
        scroll.addView(preview);
        LinearLayout wrapper = new LinearLayout(a);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        TextView explanation = new TextView(a);
        explanation.setPadding(a.dp(20), a.dp(8), a.dp(20), a.dp(4));
        explanation.setText("这是明文 JSON，只包含书签标题和网址。网址本身可能含有私人信息，请按需复制并妥善保管。");
        explanation.setTextColor(a.textMuted);
        wrapper.addView(explanation);
        int cap = Math.min(a.dp(220), a.getResources().getDisplayMetrics().heightPixels / 3);
        wrapper.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cap));
        AlertDialog d = dialog(a, "导出书签备份（" + bookmarks.size() + "）")
                .setView(wrapper)
                .setNegativeButton("返回", (unused, w) -> show(a))
                .setPositiveButton("复制 JSON", null)
                .show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                ClipboardManager clipboard = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard == null) {
                    a.toast("剪贴板不可用");
                    return;
                }
                ClipData clip = ClipData.newPlainText("Nexus 书签", json);
                if (Build.VERSION.SDK_INT >= 24) {
                    ClipDescription description = clip.getDescription();
                    PersistableBundle extras = new PersistableBundle();
                    // String also works when the named constant is absent on older platforms.
                    extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                    description.setExtras(extras);
                }
                clipboard.setPrimaryClip(clip);
                a.toast("书签 JSON 已复制");
            } catch (RuntimeException e) {
                a.toast("复制失败");
            }
        });
    }

    private static void importBookmarks(BrowserActivity a) {
        EditText field = new EditText(a);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        if (Build.VERSION.SDK_INT >= 26) {
            field.setImeOptions(field.getImeOptions() | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        }
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setMinLines(4);
        field.setMaxLines(7);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_INPUT + 1)});
        field.setHint("长按粘贴 Nexus 书签备份 JSON");
        FrameLayout holder = new FrameLayout(a);
        holder.setPadding(a.dp(20), a.dp(4), a.dp(20), a.dp(4));
        holder.addView(field, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog d = dialog(a, "导入书签备份")
                .setMessage("只接受本浏览器导出的书签 JSON，不会自动打开导入的网址。已有相同网址的书签会保留。")
                .setView(holder)
                .setNegativeButton("返回", (unused, w) -> show(a))
                .setPositiveButton("检查备份", null)
                .show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                List<Store.Item> imported = decode(field.getText().toString());
                List<Store.Item> additions = additions(a, imported);
                if (additions.isEmpty()) {
                    a.toast("没有新书签；已保留现有条目");
                    return;
                }
                dialog(a, "合并 " + additions.size() + " 条新书签？")
                        .setMessage("导入会追加新网址，不覆盖本地书签。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("合并", (confirm, w) -> {
                            try {
                                int count = merge(a, additions);
                                d.dismiss();
                                a.toast("已导入 " + count + " 条书签");
                                MenuPanel.showBookmarks(a);
                            } catch (JSONException e) {
                                a.toast("书签未保存，请重试");
                            }
                        }).show();
            } catch (JSONException e) {
                field.setError(e.getMessage());
            }
        });
    }

    static String encode(List<Store.Item> bookmarks) throws JSONException {
        if (bookmarks.size() > MAX_BOOKMARKS) throw new JSONException("书签数量超过上限");
        JSONArray items = new JSONArray();
        int budget = 0;
        for (Store.Item item : bookmarks) {
            String url = item.url;
            String title = item.title == null ? "" : item.title;
            if (!validUrl(url) || title.length() > MAX_TITLE) throw new JSONException("含不受支持的书签");
            JSONObject entry = new JSONObject();
            entry.put("url", url);
            entry.put("title", title);
            budget += entry.toString().length() + 1;
            if (budget > MAX_INPUT) throw new JSONException("书签备份超过长度上限");
            items.put(entry);
        }
        JSONObject root = new JSONObject();
        root.put("format", FORMAT);
        root.put("version", VERSION);
        root.put("bookmarks", items);
        String out = root.toString();
        if (out.length() > MAX_INPUT) throw new JSONException("书签备份超过长度上限");
        return out;
    }

    static List<Store.Item> decode(String raw) throws JSONException {
        if (raw == null || raw.length() > MAX_INPUT) throw new JSONException("书签备份超过长度上限");
        // A bookmark file has nesting at most three. Reject abusive nesting before Android's JSON parser recurses.
        if (!boundedNesting(raw)) throw new JSONException("书签 JSON 结构无效");
        JSONTokener tokener = new JSONTokener(raw);
        Object value = tokener.nextValue();
        if (!(value instanceof JSONObject) || tokener.nextClean() != '\0') throw new JSONException("书签 JSON 格式无效");
        JSONObject root = (JSONObject) value;
        if (!FORMAT.equals(root.opt("format")) || !Integer.valueOf(VERSION).equals(root.opt("version"))) {
            throw new JSONException("不识别此书签格式或版本");
        }
        JSONArray entries = root.optJSONArray("bookmarks");
        if (entries == null || entries.length() > MAX_BOOKMARKS) throw new JSONException("书签数量或结构无效");
        List<Store.Item> result = new ArrayList<>();
        Set<String> urls = new HashSet<>();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry == null || !(entry.opt("url") instanceof String) || !(entry.opt("title") instanceof String)) {
                throw new JSONException("第 " + (i + 1) + " 条书签结构无效");
            }
            String url = entry.getString("url");
            String title = entry.getString("title");
            if (!validUrl(url) || title.length() > MAX_TITLE) {
                throw new JSONException("第 " + (i + 1) + " 条书签的网址或标题无效");
            }
            if (urls.add(url)) {
                Store.Item it = new Store.Item();
                it.url = url;
                it.title = title;
                result.add(it);
            }
        }
        return result;
    }

    private static boolean boundedNesting(String raw) {
        char[] stack = new char[3];
        int depth = 0;
        char quote = 0;
        boolean escaped = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (quote != 0) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                if (c == '\'') return false;
                quote = c;
            } else if (c == '{' || c == '[') {
                if (depth == stack.length) return false;
                stack[depth++] = c;
            } else if (c == '}' || c == ']') {
                if (depth == 0 || stack[--depth] != (c == '}' ? '{' : '[')) return false;
            } else if (c == '/' || c == '#') {
                return false; // Disallow the comments accepted by Android's lenient JSONTokener.
            }
        }
        return quote == 0 && depth == 0;
    }

    private static boolean validUrl(String url) {
        if (url == null || url.length() > MAX_URL || SitePanel.hostFor(url) == null) return false;
        try {
            URI parsed = new URI(url);
            String authority = parsed.getRawAuthority();
            if (authority == null || authority.indexOf('@') >= 0) return false;
            // URI#getHost() is null for some syntactically valid Unicode names; SitePanel normalizes them.
            String host = SitePanel.hostFor(url);
            if (host.startsWith("[")) return parsed.getHost() != null && parsed.getPort() <= 65535;
            int colon = authority.lastIndexOf(':');
            if (colon >= 0) {
                String port = authority.substring(colon + 1);
                if (!port.matches("[0-9]{1,5}") || Integer.parseInt(port) > 65535) return false;
            }
            return true;
        } catch (URISyntaxException | IllegalArgumentException e) {
            return false;
        }
    }

    private static List<Store.Item> additions(BrowserActivity a, List<Store.Item> imported) {
        return additions(Store.bookmarks(a), imported);
    }

    private static List<Store.Item> additions(List<Store.Item> bookmarks, List<Store.Item> imported) {
        Set<String> urls = new HashSet<>();
        for (Store.Item item : bookmarks) urls.add(item.url);
        List<Store.Item> result = new ArrayList<>();
        for (Store.Item item : imported) if (urls.add(item.url)) result.add(item);
        return result;
    }

    private static int merge(BrowserActivity a, List<Store.Item> imported) throws JSONException {
        // Match Store's existing on-disk schema. One atomic preference edit, preserving title/time/order of existing entries.
        List<Store.Item> bookmarks = Store.bookmarks(a);
        List<Store.Item> fresh = additions(bookmarks, imported);
        if (fresh.isEmpty()) return 0;
        JSONArray merged = new JSONArray();
        for (Store.Item item : bookmarks) merged.put(storeEntry(item, item.time));
        long now = System.currentTimeMillis();
        for (Store.Item item : fresh) merged.put(storeEntry(item, now));
        a.getSharedPreferences(Store.PREF, Context.MODE_PRIVATE).edit().putString("bookmarks", merged.toString()).apply();
        return fresh.size();
    }

    private static JSONObject storeEntry(Store.Item item, long time) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("u", item.url);
        o.put("t", item.title);
        o.put("ts", time);
        return o;
    }

    private static AlertDialog.Builder dialog(BrowserActivity a, String title) {
        return new AlertDialog.Builder(a, a.dark
                ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle(title);
    }
}
