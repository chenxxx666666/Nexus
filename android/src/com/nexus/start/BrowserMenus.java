package com.nexus.start;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Nexus action sheets, organized after the Median 2.4 browser menu. */
final class BrowserMenus {
    private BrowserMenus() {}

    static void show(BrowserActivity a) {
        String host = a.isHome() ? "" : a.hostOf(a.currentUrl());
        Sheet menu = new Sheet(a, "Nexus 菜单", host.isEmpty() ? (a.incognito ? "无痕窗口" : "浏览工具") : host);
        menu.group("浏览");
        menu.action("新建标签页", null, a::openBlankTab);
        menu.action("标签页工具", "搜索、恢复、复制和清理标签", () -> tabs(a));
        if (!a.incognito) menu.action("下载中心", "查看任务与文件", a::showDownloads);
        menu.action(a.incognito ? "退出无痕" : "新建独立无痕窗口", null, a::openIncognito);
        menu.group("当前页面");
        if (!a.incognito) menu.action(Store.isBookmarked(a, a.currentUrl()) ? "管理当前收藏" : "收藏当前页面", null, () -> {
            if (!BrowserActivity.isWebUrl(a.currentUrl())) { a.toast("请先打开网页"); return; }
            BookmarkFolders.manage(a, a.currentUrl(), a.currentTitle(), null);
        });
        menu.action("当前网站设置", null, () -> SitePanel.show(a));
        BrowserActivity.Tab tab = a.tab();
        menu.action("桌面网站", tab != null && tab.desktop ? "已开启" : "切换桌面布局", a::toggleDesktop);
        menu.action("网页深色模式", tab != null && tab.webDark ? "已开启" : "切换网页深色显示", a::togglePageDark);
        menu.action("页面工具", "查找、阅读、分享、打印和离线保存", () -> PageTools.show(a));
        menu.group("资料与工具");
        if (!a.incognito) {
            menu.action("书签、历史与迁移", null, () -> LibraryPanel.show(a));
            menu.action("隐私、脚本与密码", null, () -> extensions(a));
        }
        menu.action("扫一扫", "相机或相册识别", a::startScan);
        menu.group("浏览器");
        if (!a.incognito) menu.action("浏览器设置", null, () -> settings(a));
        menu.action("回到起始页", null, () -> { if (!a.isHome()) a.finish(); });
        menu.show();
    }

    static void tabs(BrowserActivity a) {
        Sheet s = new Sheet(a, "标签页工具", a.tabs.size() + " 个标签页");
        s.action("多页面", "查看并切换打开的页面", a::showTabs);
        s.action("搜索标签页", null, a::searchTabs);
        s.action("重新打开最近关闭的标签", a.closedTabs.isEmpty() ? "无记录" : a.closedTabs.size() + " 个", a::reopenTab);
        s.action("复制当前标签", null, a::duplicateTab);
        s.action("关闭其他标签", null, a::confirmCloseOtherTabs);
        s.action("冻结后台标签释放内存", "重新切换时恢复页面", a::freezeBackgroundTabs);
        s.action("关闭全部并返回主页", null, a::confirmCloseAllTabs);
        s.show();
    }

    static void extensions(BrowserActivity a) {
        Sheet s = new Sheet(a, "隐私与扩展", null);
        s.action("广告与隐私过滤器", null, () -> MenuPanel.showAds(a));
        s.action("用户脚本", null, () -> MenuPanel.showScripts(a));
        s.action("密码管理器", null, () -> MenuPanel.showPasswords(a));
        s.action("清理浏览数据", null, () -> MenuPanel.showClean(a));
        s.show();
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("nexus.browser.options", Context.MODE_PRIVATE);
    }

    static void settings(BrowserActivity a) {
        SharedPreferences p = prefs(a);
        Sheet s = new Sheet(a, "浏览器设置", null);
        s.group("隐私与安全");
        option(s, p, "https_first", "HTTPS 优先", false, null);
        option(s, p, "strip_tracking", "跟踪参数清理", false, null);
        option(s, p, "third_party_cookies", "第三方 Cookie", false, () -> {
            for (BrowserActivity.Tab tab : a.tabs) if (tab.web != null) SitePanel.apply(a, tab.web, tab.url, tab.desktop);
        });
        s.group("启动与搜索");
        option(s, p, "new_tab_home", "新标签打开自定义主页", false, null);
        s.action("默认搜索引擎", SearchProviders.selectedLabel(a, a.engine), () -> SearchProviders.show(a));
        s.group("界面");
        s.action("主页与外观", "自定义网址、主题", () -> MenuPanel.showSettings(a));
        s.action("收藏与文件夹", "管理书签", () -> BookmarkFolders.show(a));
        s.group("资源与数据");
        s.action("性能调度", "冻结后台标签", a::freezeBackgroundTabs);
        s.action("存储与数据", "管理浏览历史、Cookie、缓存", () -> MenuPanel.showClean(a));
        s.group("信息");
        s.action("关于 Nexus", null, () -> MenuPanel.showAbout(a));
        s.show();
    }

    private static void option(Sheet sheet, SharedPreferences p, String key, String label, boolean fallback, Runnable after) {
        BrowserActivity a = sheet.a;
        android.widget.Switch toggle = new android.widget.Switch(a);
        toggle.setText(label);
        toggle.setTextSize(15);
        toggle.setTextColor(a.textMain);
        toggle.setMinHeight(a.dp(48));
        toggle.setPadding(a.dp(10), 0, a.dp(10), 0);
        toggle.setChecked(p.getBoolean(key, fallback));
        toggle.setOnCheckedChangeListener((button, on) -> {
            p.edit().putBoolean(key, on).apply();
            if (after != null) after.run();
        });
        sheet.body.addView(toggle);
    }

    static String stripTracking(String url) {
        if (!BrowserActivity.isWebUrl(url)) return url;
        android.net.Uri uri = android.net.Uri.parse(url);
        String encoded = uri.getEncodedQuery();
        if (encoded == null) return url;
        // Changing signed URLs would break valid page links.
        for (String name : uri.getQueryParameterNames()) {
            String k = name.toLowerCase(java.util.Locale.ROOT);
            if (k.startsWith("x-amz-") || k.startsWith("x-goog-") || k.equals("signature") || k.equals("sig") || k.equals("token")) return url;
        }
        java.util.ArrayList<String> kept = new java.util.ArrayList<>();
        for (String pair : encoded.split("&", -1)) {
            int equals = pair.indexOf('=');
            String key = android.net.Uri.decode(equals < 0 ? pair : pair.substring(0, equals)).toLowerCase(java.util.Locale.ROOT);
            if (!(key.startsWith("utm_") || key.equals("gclid") || key.equals("fbclid") || key.equals("msclkid") || key.equals("yclid") || key.equals("dclid"))) kept.add(pair);
        }
        if (kept.size() == encoded.split("&", -1).length) return url;
        return uri.buildUpon().encodedQuery(kept.isEmpty() ? null : android.text.TextUtils.join("&", kept)).build().toString();
    }

    static final class Sheet {
        final BrowserActivity a;
        final Dialog dialog;
        final LinearLayout body;
        final TextView heading;
        Sheet(BrowserActivity a, String title, String subtitle) {
            this.a = a;
            dialog = new Dialog(a);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            body = new LinearLayout(a);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(14));
            body.setBackground(a.pill(a.page, 20));
            heading = text(title, 19, a.textMain);
            heading.setPadding(a.dp(10), a.dp(5), a.dp(10), a.dp(6));
            body.addView(heading);
            if (subtitle != null && !subtitle.isEmpty()) {
                TextView sub = text(subtitle, 12, a.textMuted);
                sub.setPadding(a.dp(10), 0, a.dp(10), a.dp(6));
                body.addView(sub);
            }
        }
        void group(String title) {
            TextView line = text(title, 11, a.accent);
            line.setPadding(a.dp(10), a.dp(12), a.dp(10), a.dp(4));
            body.addView(line);
        }
        void action(String title, String subtitle, Runnable callback) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(a.dp(44));
            row.setPadding(a.dp(10), a.dp(7), a.dp(10), a.dp(7));
            android.util.TypedValue selectable = new android.util.TypedValue();
            if (a.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, selectable, true)) row.setBackgroundResource(selectable.resourceId);
            row.addView(text(title, 15, a.textMain));
            if (subtitle != null && !subtitle.isEmpty()) row.addView(text(subtitle, 11, a.textMuted));
            row.setOnClickListener(v -> { dialog.dismiss(); callback.run(); });
            row.setFocusable(true);
            body.addView(row);
        }
        private TextView text(String value, float sp, int color) {
            TextView tv = new TextView(a);
            tv.setText(value);
            tv.setTextSize(sp);
            tv.setTextColor(color);
            return tv;
        }
        void show() {
            ScrollView scrolling = new ScrollView(a) {
                @Override protected void onMeasure(int width, int height) {
                    int cap = Math.min(a.dp(680), Math.round(a.getResources().getDisplayMetrics().heightPixels * .82f));
                    if (MeasureSpec.getMode(height) != MeasureSpec.UNSPECIFIED) cap = Math.min(cap, MeasureSpec.getSize(height));
                    super.onMeasure(width, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST));
                }
            };
            scrolling.addView(body);
            dialog.setContentView(scrolling);
            dialog.setCanceledOnTouchOutside(true);
            a.dismissDialog();
            a.overlay = dialog;
            dialog.setOnDismissListener(d -> { if (a.overlay == dialog) a.overlay = null; });
            Window window = dialog.getWindow();
            if (window != null) {
                window.setWindowAnimations(R.style.NexusPanelMotion);
                window.setGravity(Gravity.BOTTOM);
                if (a.isHome()) window.setDimAmount(.22f);
                window.setBackgroundDrawableResource(android.R.color.transparent);
                window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            dialog.show();
        }
    }
}
