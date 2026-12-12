package com.nexus.start;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;

import java.net.IDN;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Per-host WebView preferences, separate from cookies, history and the global browser settings. */
final class SitePanel {
    private static final String PREFS = "nexus.site.settings";
    private static final String COMPAT = "compat";
    private static final String JAVASCRIPT = "javascript";
    private static final String IMAGES = "images";
    private static final String THIRD_PARTY = "third_party";
    private static final String AUTOPLAY = "autoplay";
    private static final String TRACKING = "tracking";
    private static final String STRICT_MIXED = "strict_mixed";
    private static final String DESKTOP = "desktop";
    private static final String TEXT = "text";
    private static final String[] FLAGS = {COMPAT, JAVASCRIPT, IMAGES, THIRD_PARTY,
            AUTOPLAY, TRACKING, STRICT_MIXED, DESKTOP, TEXT};
    private static final int FOLLOW = 0;
    private static final int ON = 1;
    private static final int OFF = 2;
    private static final int[] ZOOM_LEVELS = {75, 90, 100, 110, 125, 150, 175, 200};
    private static final Pattern CHROME_VERSION = Pattern.compile("\\bChrome/([0-9.]+)");
    private static String defaultUserAgent;
    private static String desktopUserAgent;

    private SitePanel() {}

    static void show(BrowserActivity a) {
        if (a.incognito) {
            a.toast("无痕窗口使用默认设置，不保存网站偏好");
            return;
        }
        String host = hostFor(a.currentUrl());
        if (host == null) {
            a.toast("主页没有网站设置");
            return;
        }
        show(a, host);
    }

    private static void show(BrowserActivity a, String host) {
        String[] rows = {
                "兼容模式 · " + flagSummary(a, host, COMPAT, false),
                "内容与隐私",
                "网站权限",
                "显示方式",
                "重置此网站设置",
                "清除此网站 Cookie 与存储"
        };
        listDialog(a, "网站设置", host + " · 网站偏好仅影响此主机")
                .setItems(rows, (d, which) -> {
                    switch (which) {
                        case 0:
                            choose(a, host, COMPAT, "兼容模式",
                                    "放宽混合内容限制至 WebView 兼容级别，允许第三方 Cookie，暂停本站广告过滤和跟踪参数清理。HTTPS 证书验证维持原样。",
                                    false, () -> show(a, host));
                            break;
                        case 1: content(a, host); break;
                        case 2: permissions(a, host); break;
                        case 3: display(a, host); break;
                        case 4: reset(a, host); break;
                        case 5: clearData(a, host); break;
                        default: break;
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private static void content(BrowserActivity a, String host) {
        boolean compatible = enabled(a, host, COMPAT, false);
        boolean cookiesDefault = thirdPartyDefault(a);
        boolean trackingByDefault = trackingDefault(a);
        String[] rows = {
                "JavaScript · " + flagSummary(a, host, JAVASCRIPT, true),
                "图片加载 · " + flagSummary(a, host, IMAGES, true),
                "第三方 Cookie · " + (compatible ? "兼容模式已开启" : flagSummary(a, host, THIRD_PARTY, cookiesDefault)),
                "弹窗 · 浏览器不打开新的弹窗窗口",
                "媒体自动播放 · " + flagSummary(a, host, AUTOPLAY, true),
                "跟踪参数清理 · " + (compatible ? "兼容模式已暂停" : flagSummary(a, host, TRACKING, trackingByDefault)),
                "阻止混合内容 · " + (compatible ? "兼容模式已放宽" : flagSummary(a, host, STRICT_MIXED, true))
        };
        Runnable back = () -> content(a, host);
        listDialog(a, "内容与隐私", host + " · 更改后可手动重新加载当前页")
                .setItems(rows, (d, which) -> {
                    switch (which) {
                        case 0: choose(a, host, JAVASCRIPT, "JavaScript", "关闭可能影响交互和页面布局。", true, back); break;
                        case 1: choose(a, host, IMAGES, "图片加载", "关闭后不自动加载新页面的图片。", true, back); break;
                        case 2: choose(a, host, THIRD_PARTY, "第三方 Cookie",
                                "仅控制 WebView 里嵌入的第三方内容。第一方 Cookie 不受此选项影响；兼容模式允许第三方 Cookie。", cookiesDefault, back); break;
                        case 3:
                            dialog(a, "弹窗", "网页请求创建的新窗口始终关闭；在当前页打开的普通链接不受影响。")
                                    .setPositiveButton("返回", (unused, ignored) -> back.run()).show();
                            break;
                        case 4: choose(a, host, AUTOPLAY, "媒体自动播放", "关闭后，媒体需要点按才可播放。", true, back); break;
                        case 5: choose(a, host, TRACKING, "跟踪参数清理",
                                "打开链接时移除已知的营销参数；跳过含有常见签名或令牌字段的网址。兼容模式会暂停清理。", trackingByDefault, back); break;
                        case 6: choose(a, host, STRICT_MIXED, "阻止混合内容",
                                "让 HTTPS 页面阻止 HTTP 子资源。关闭或开启兼容模式会使用 WebView 兼容规则。", true, back); break;
                        default: break;
                    }
                })
                .setNegativeButton("返回", (d, w) -> show(a, host))
                .show();
    }

    private static void permissions(BrowserActivity a, String host) {
        dialog(a, "网站权限", host + "\n\n位置：不授予网页访问\n摄像头：不授予网页访问\n麦克风：不授予网页访问"
                + "\n\n浏览器未向网页开放这些权限。扫一扫使用的应用权限与网页权限独立。")
                .setPositiveButton("返回", (d, w) -> show(a, host))
                .show();
    }

    private static void display(BrowserActivity a, String host) {
        String[] rows = {"桌面模式 · " + flagSummary(a, host, DESKTOP, false),
                "深色模式 · 跟随网页和系统", "文字缩放 · " + zoom(a, host) + "%"};
        listDialog(a, "显示方式", host)
                .setItems(rows, (d, w) -> {
                    if (w == 0) {
                        choose(a, host, DESKTOP, "桌面模式", "请求桌面版网页。网站仍可按屏幕宽度显示移动布局。",
                                false, () -> display(a, host));
                    } else if (w == 1) {
                        dialog(a, "深色模式", "浏览器界面主题和网页主题彼此独立；网页颜色由网站和 WebView 决定。")
                                .setPositiveButton("返回", (unused, ignored) -> display(a, host)).show();
                    } else {
                        chooseZoom(a, host);
                    }
                })
                .setNegativeButton("返回", (d, w) -> show(a, host))
                .show();
    }

    private static void choose(BrowserActivity a, String host, String key, String name,
                               String detail, boolean defaultValue, Runnable back) {
        String[] choices = {"跟随默认（" + (defaultValue ? "开启" : "关闭") + "）", "开启", "关闭"};
        listDialog(a, name, host + "\n" + detail)
                .setSingleChoiceItems(choices, read(a, host, key), (d, choice) -> {
                    d.dismiss();
                    save(a, host, key, choice);
                    refreshCurrentSettings(a, host);
                    back.run();
                })
                .setNegativeButton("返回", (d, w) -> back.run())
                .show();
    }

    private static void chooseZoom(BrowserActivity a, String host) {
        String[] labels = new String[ZOOM_LEVELS.length];
        int checked = -1;
        int current = zoom(a, host);
        for (int i = 0; i < ZOOM_LEVELS.length; i++) {
            labels[i] = ZOOM_LEVELS[i] + "%";
            if (ZOOM_LEVELS[i] == current) checked = i;
        }
        listDialog(a, "文字缩放", host)
                .setSingleChoiceItems(labels, checked, (d, i) -> {
                    d.dismiss();
                    save(a, host, TEXT, ZOOM_LEVELS[i] == 100 ? FOLLOW : ZOOM_LEVELS[i]);
                    refreshCurrentSettings(a, host);
                    display(a, host);
                })
                .setNegativeButton("返回", (d, w) -> display(a, host))
                .show();
    }

    private static void reset(BrowserActivity a, String host) {
        dialog(a, "重置此网站设置", "将 " + host + " 的偏好恢复默认，不会删除 Cookie、存储或历史。")
                .setNegativeButton("取消", (d, w) -> show(a, host))
                .setPositiveButton("重置", (d, w) -> {
                    SharedPreferences.Editor edit = prefs(a).edit();
                    for (String name : FLAGS) edit.remove(prefKey(host, name));
                    edit.apply();
                    refreshCurrentSettings(a, host);
                    a.toast("网站偏好已重置；部分设置在重新加载后生效");
                    show(a, host);
                })
                .show();
    }

    private static void clearData(BrowserActivity a, String host) {
        dialog(a, "清除网站数据", "当前 WebView 接口没有可靠的逐站 Cookie 和完整存储清除功能，无法仅清除 "
                + host + "。也可以清除当前浏览配置的所有网站 Cookie 与 WebView 存储，可能导致全部网站退出登录。")
                .setNegativeButton("返回", (d, w) -> show(a, host))
                .setPositiveButton("查看全部清除选项", (d, w) -> confirmClearAll(a, host))
                .show();
    }

    private static void confirmClearAll(BrowserActivity a, String host) {
        dialog(a, "清除所有网站数据？", "这会请求清除当前浏览配置下全部网站的 Cookie 和 WebView 存储；书签、浏览历史和网站偏好保留。")
                .setNegativeButton("取消", (d, w) -> show(a, host))
                .setPositiveButton("清除全部", (d, w) -> {
                    try {
                        WebStorage.getInstance().deleteAllData();
                        CookieManager cookies = CookieManager.getInstance();
                        cookies.removeAllCookies(removed -> {
                            try {
                                cookies.flush();
                                a.toast("已请求清理网站数据；重新加载可更新页面状态");
                            } catch (RuntimeException e) {
                                a.toast("存储已请求清理，Cookie 同步失败");
                            }
                        });
                    } catch (RuntimeException e) {
                        a.toast("网站数据清理未能完成");
                    }
                })
                .show();
    }

    private static AlertDialog.Builder dialog(BrowserActivity a, String title, String subtitle) {
        AlertDialog.Builder builder = new AlertDialog.Builder(a, a.dark
                ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert);
        builder.setTitle(title);
        if (subtitle != null) builder.setMessage(subtitle);
        return builder;
    }

    private static AlertDialog.Builder listDialog(BrowserActivity a, String title, String detail) {
        // The standard message panel competes with list items, so supply a separate header.
        LinearLayout header = new LinearLayout(a);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(a.dp(24), a.dp(20), a.dp(24), a.dp(8));
        TextView name = new TextView(a);
        name.setText(title);
        name.setTextSize(20);
        name.setTextColor(a.textMain);
        header.addView(name);
        TextView summary = new TextView(a);
        summary.setText(detail);
        summary.setTextSize(13);
        summary.setTextColor(a.textMuted);
        summary.setPadding(0, a.dp(5), 0, 0);
        header.addView(summary);
        return dialog(a, title, null).setCustomTitle(header);
    }

    private static boolean thirdPartyDefault(BrowserActivity a) {
        return !a.incognito && BrowserMenus.prefs(a).getBoolean("third_party_cookies", false);
    }

    private static boolean trackingDefault(BrowserActivity a) {
        return BrowserMenus.prefs(a).getBoolean("strip_tracking", false);
    }

    private static void refreshCurrentSettings(BrowserActivity a, String host) {
        WebView web = a.currentWeb();
        String url = web == null ? null : web.getUrl();
        if (host.equals(hostFor(url))) apply(a, web, url);
    }

    /** Call on the main thread before main-frame navigations, and for page-start fallbacks. */
    static void apply(BrowserActivity a, WebView web, String url) {
        BrowserActivity.Tab tab = a.tab();
        apply(a, web, url, tab != null && tab.web == web && tab.desktop);
    }

    static void apply(BrowserActivity a, WebView web, String url, boolean forceDesktop) {
        if (web == null) return;
        String host = site(a, url);
        boolean compatibility = enabled(a, host, COMPAT, false);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(enabled(a, host, JAVASCRIPT, true));
        s.setLoadsImagesAutomatically(enabled(a, host, IMAGES, true));
        s.setMediaPlaybackRequiresUserGesture(!enabled(a, host, AUTOPLAY, true));
        s.setMixedContentMode(!compatibility && enabled(a, host, STRICT_MIXED, true)
                ? WebSettings.MIXED_CONTENT_NEVER_ALLOW : WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, !a.incognito
                && (compatibility || enabled(a, host, THIRD_PARTY, thirdPartyDefault(a))));
        int zoom = zoom(a, host);
        if (s.getTextZoom() != zoom) s.setTextZoom(zoom);
        boolean desktop = forceDesktop || enabled(a, host, DESKTOP, false);
        if (s.getLoadWithOverviewMode() != desktop) s.setLoadWithOverviewMode(desktop);
        if (defaultUserAgent == null) {
            defaultUserAgent = WebSettings.getDefaultUserAgent(a);
            Matcher match = CHROME_VERSION.matcher(defaultUserAgent);
            desktopUserAgent = match.find()
                    ? "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"
                        + match.group(1) + " Safari/537.36"
                    : defaultUserAgent;
        }
        String ua = desktop ? desktopUserAgent : defaultUserAgent;
        if (!ua.equals(s.getUserAgentString())) s.setUserAgentString(desktop ? ua : null);
    }

    /** A per-page exception; resource request callbacks also call this from a background thread. */
    static boolean filterAds(BrowserActivity a, String pageUrl) {
        return !enabled(a, site(a, pageUrl), COMPAT, false);
    }

    /** Use for explicit HTTP(S) loads, never for form submissions or HTTP redirects. */
    static String cleanUrl(BrowserActivity a, String url) {
        if (url == null || url.indexOf('?') < 0) return url;
        String host = site(a, url);
        if (!BrowserActivity.isWebUrl(url) || !enabled(a, host, TRACKING, trackingDefault(a))
                || enabled(a, host, COMPAT, false)) return url;
        Uri uri = Uri.parse(url);
        String query = uri.getEncodedQuery();
        if (query == null || query.isEmpty() || query.indexOf(';') >= 0) return url;
        StringBuilder next = new StringBuilder(query.length());
        boolean dropped = false;
        boolean first = true;
        for (String field : query.split("&", -1)) {
            int eq = field.indexOf('=');
            String name = Uri.decode(eq < 0 ? field : field.substring(0, eq)).toLowerCase(Locale.US);
            if (name.contains("signature") || name.contains("token") || name.equals("sig")
                    || name.equals("auth") || name.equals("code") || name.equals("expires")
                    || name.startsWith("oauth_") || name.startsWith("x-amz-")
                    || name.startsWith("x-goog-")) return url;
            if (trackingKey(name)) {
                dropped = true;
                continue;
            }
            if (!first) next.append('&');
            next.append(field);
            first = false;
        }
        if (!dropped) return url;
        return uri.buildUpon().encodedQuery(first ? null : next.toString()).build().toString();
    }

    private static boolean trackingKey(String key) {
        switch (key) {
            case "utm_source": case "utm_medium": case "utm_campaign": case "utm_content":
            case "utm_term": case "utm_id": case "utm_source_platform": case "utm_creative_format":
            case "utm_marketing_tactic": case "fbclid": case "gclid": case "dclid": case "msclkid":
                return true;
            default: return false;
        }
    }

    private static String site(BrowserActivity a, String url) {
        return a.incognito ? null : hostFor(url);
    }

    static String hostFor(String url) {
        if (url == null) return null;
        try {
            Uri uri = Uri.parse(url);
            if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())) return null;
            String host = uri.getHost();
            if (host == null || host.isEmpty()) return null;
            if (host.startsWith("[") && host.endsWith("]") && host.matches("\\[[0-9a-fA-F:.]+\\]")) {
                return host.toLowerCase(Locale.US);
            }
            String ascii = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.US);
            if (ascii.endsWith(".")) ascii = ascii.substring(0, ascii.length() - 1);
            return ascii.isEmpty() || ascii.length() > 253 ? null : ascii;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static SharedPreferences prefs(Context a) {
        return a.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String prefKey(String host, String key) {
        return host + "|" + key;
    }

    private static int read(Context a, String host, String key) {
        return host == null ? FOLLOW : prefs(a).getInt(prefKey(host, key), FOLLOW);
    }

    private static void save(Context a, String host, String key, int choice) {
        SharedPreferences.Editor edit = prefs(a).edit();
        if (choice == FOLLOW) edit.remove(prefKey(host, key));
        else edit.putInt(prefKey(host, key), choice);
        edit.apply();
    }

    private static boolean enabled(Context a, String host, String key, boolean defaultValue) {
        int value = read(a, host, key);
        return value == ON || (value != OFF && defaultValue);
    }

    private static String flagSummary(Context a, String host, String key, boolean defaultValue) {
        String state = enabled(a, host, key, defaultValue) ? "开启" : "关闭";
        return read(a, host, key) == FOLLOW ? "默认（" + state + "）" : state;
    }

    private static int zoom(Context a, String host) {
        int zoom = read(a, host, TEXT);
        for (int value : ZOOM_LEVELS) if (zoom == value) return zoom;
        return 100;
    }
}
