package com.nexus.start;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputFilter;
import android.widget.EditText;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Optional local folder labels; existing bookmarks and their URLs remain in Store. */
final class BookmarkFolders {
    private static final String FILE = "nexus.bookmark_folders";
    private static final String FOLDERS = "folders";
    private BookmarkFolders() {}
    private static SharedPreferences prefs(BrowserActivity a) { return a.getSharedPreferences(FILE, Context.MODE_PRIVATE); }
    private static String key(String url) { return "u:" + url; }
    private static List<String> folders(BrowserActivity a) {
        List<String> out = new ArrayList<>(prefs(a).getStringSet(FOLDERS, Collections.emptySet()));
        Collections.sort(out, String.CASE_INSENSITIVE_ORDER); return out;
    }
    static void show(BrowserActivity a) { show(a, null); }
    private static void show(BrowserActivity a, String folder) {
        if (a.incognito) return;
        BrowserMenus.Sheet sheet = new BrowserMenus.Sheet(a, folder == null ? "收藏与文件夹" : folder, null);
        if (folder == null) {
            sheet.action("新建文件夹", null, () -> create(a));
            for (String name : folders(a)) sheet.action(name, "文件夹", () -> show(a, name));
        } else {
            sheet.action("返回全部收藏", null, () -> show(a));
            sheet.action("删除此文件夹", "文件夹内书签保留", () -> deleteFolder(a, folder));
        }
        int count = 0;
        for (Store.Item item : Store.bookmarks(a)) {
            String assigned = prefs(a).getString(key(item.url), "");
            if (folder != null && !folder.equals(assigned)) continue;
            if (folder == null && !assigned.isEmpty()) continue;
            if (++count > 800) break;
            String title = item.title.isEmpty() ? item.url : item.title;
            sheet.action(title, a.shortUrl(item.url), () -> manage(a, item.url, title, folder));
        }
        if (count == 0) sheet.group(folder == null ? "未分类书签为空" : "文件夹为空");
        sheet.show();
    }
    static void manage(BrowserActivity a, String url, String title, String folder) {
        if (a.incognito || !BrowserActivity.isWebUrl(url)) return;
        if (!Store.isBookmarked(a, url)) {
            Store.addBookmark(a, url, title);
            a.toast("已收藏");
            return;
        }
        new AlertDialog.Builder(a).setTitle(title == null || title.isEmpty() ? a.shortUrl(url) : title)
                .setItems(new String[]{"打开网页", "移动到文件夹", "删除书签"}, (d, w) -> {
                    if (w == 0) a.loadUrl(url);
                    else if (w == 1) move(a, url, folder);
                    else new AlertDialog.Builder(a).setTitle("删除这条书签？")
                        .setNegativeButton("取消", null).setPositiveButton("删除", (x,y) -> {
                            Store.removeBookmark(a, url); prefs(a).edit().remove(key(url)).apply(); show(a, folder);
                        }).show();
                }).setNegativeButton("关闭", null).show();
    }
    private static void move(BrowserActivity a, String url, String from) {
        List<String> options = folders(a);
        options.add(0, "未分类");
        new AlertDialog.Builder(a).setTitle("选择文件夹").setItems(options.toArray(new String[0]), (d,w) -> {
            SharedPreferences.Editor e = prefs(a).edit();
            if (w == 0) e.remove(key(url)); else e.putString(key(url), options.get(w));
            e.apply(); show(a, from);
        }).setNegativeButton("取消", null).show();
    }
    private static void create(BrowserActivity a) {
        EditText field = new EditText(a); field.setSingleLine(true);
        field.setHint("文件夹名称"); field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(48)});
        AlertDialog d = new AlertDialog.Builder(a).setTitle("新建收藏文件夹").setView(field)
                .setPositiveButton("创建", null).setNegativeButton("取消", null).create();
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = field.getText().toString().trim();
            Set<String> names = new HashSet<>(folders(a));
            if (name.isEmpty() || name.equals("未分类") || names.contains(name)) { field.setError("请输入不重复的名称"); return; }
            if (names.size() >= 100) { field.setError("最多可创建 100 个文件夹"); return; }
            names.add(name); prefs(a).edit().putStringSet(FOLDERS, names).apply(); d.dismiss(); show(a, name);
        });
    }
    private static void deleteFolder(BrowserActivity a, String folder) {
        new AlertDialog.Builder(a).setTitle("删除文件夹「" + folder + "」？").setMessage("其中的书签会移至未分类。")
                .setNegativeButton("取消", null).setPositiveButton("删除文件夹", (d,w) -> {
                    Set<String> names = new HashSet<>(folders(a)); names.remove(folder);
                    SharedPreferences p = prefs(a);
                    SharedPreferences.Editor e = p.edit().putStringSet(FOLDERS, names);
                    for (java.util.Map.Entry<String, ?> entry : p.getAll().entrySet())
                        if (entry.getKey().startsWith("u:") && folder.equals(entry.getValue())) e.remove(entry.getKey());
                    e.apply(); show(a);
                }).show();
    }
}
