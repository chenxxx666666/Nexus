package com.nexus.start;

import android.content.Context;

/**
 * 轻量广告过滤：命中内置 + 用户自定义主机名的请求直接返回空响应，
 * 另外注入一段 CSS 隐藏常见广告位容器。
 */
final class AdBlocker {

    private AdBlocker() {
    }

    static final String[] HOSTS = {
            "doubleclick.net", "googlesyndication.com", "googleadservices.com",
            "google-analytics.com", "googletagmanager.com", "googletagservices.com",
            "adservice.google.com", "pagead2.googlesyndication.com",
            "ads.yahoo.com", "adnxs.com", "rubiconproject.com", "pubmatic.com",
            "criteo.com", "criteo.net", "taboola.com", "outbrain.com",
            "scorecardresearch.com", "quantserve.com", "moatads.com",
            "advertising.com", "adform.net", "smartadserver.com", "openx.net",
            "casalemedia.com", "33across.com", "sharethrough.com", "teads.tv",
            "mgid.com", "zedo.com", "revcontent.com", "popads.net", "propellerads.com",
            "adcolony.com", "applovin.com", "unityads.unity3d.com", "vungle.com",
            "chartboost.com", "inmobi.com", "mopub.com", "startapp.com",
            "umeng.com", "cnzz.com", "hm.baidu.com", "pos.baidu.com",
            "cpro.baidu.com", "eclick.baidu.com", "tanx.com", "mmstat.com",
            "alimama.com", "adash.m.taobao.com", "gdt.qq.com", "e.qq.com",
            "l.qq.com", "pingjs.qq.com", "adx.360.cn", "show.360.cn",
            "union.360.cn", "irs01.com", "51.la", "51yes.com", "tajs.qq.com",
            "ad.sina.com.cn", "sax.sina.com.cn", "advertising.apple.com"
    };

    /** 通过 CSS 隐藏常见广告容器，尽量不破坏正常布局。 */
    static final String CSS =
            "(function(){"
                    + "var s=document.getElementById('nx-ads');"
                    + "if(s)return;"
                    + "s=document.createElement('style');"
                    + "s.id='nx-ads';"
                    + "s.textContent="
                    + "'[class*=\"ad-banner\"],[class*=\"ad-slot\"],[class*=\"adsbygoogle\"],"
                    + "[id^=\"div-gpt-ad\"],[class*=\"advertisement\"],[class*=\"sponsor-box\"],"
                    + "[class*=\"baidu-ad\"],[class*=\"guanggao\"]{display:none!important;height:0!important}';"
                    + "(document.head||document.documentElement).appendChild(s);"
                    + "})();";

    static boolean enabled(Context ctx) {
        return Prefs.adsOn(ctx);
    }

    static boolean blocked(Context ctx, String url) {
        if (url == null || url.isEmpty()) return false;
        if (!Prefs.adsOn(ctx)) return false;
        String host = hostOf(url);
        if (host.isEmpty()) return false;
        for (int i = 0; i < HOSTS.length; i++) {
            if (match(host, HOSTS[i])) return true;
        }
        String custom = Prefs.desktopHosts(ctx);
        if (!custom.isEmpty()) {
            String[] lines = custom.split("[\\r\\n,]+");
            for (int i = 0; i < lines.length; i++) {
                String rule = lines[i].trim();
                if (rule.isEmpty()) continue;
                if (match(host, rule)) return true;
            }
        }
        return false;
    }

    static int customRuleCount(Context ctx) {
        String custom = Prefs.desktopHosts(ctx);
        if (custom.isEmpty()) return 0;
        int n = 0;
        String[] lines = custom.split("[\\r\\n,]+");
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].trim().isEmpty()) n++;
        }
        return n;
    }

    private static boolean match(String host, String rule) {
        String r = rule.toLowerCase();
        if (r.isEmpty()) return false;
        if (r.startsWith("*.")) r = r.substring(2);
        return host.equals(r) || host.endsWith("." + r);
    }

    private static String hostOf(String url) {
        try {
            String u = url;
            int scheme = u.indexOf("://");
            if (scheme >= 0) u = u.substring(scheme + 3);
            int slash = u.indexOf('/');
            if (slash >= 0) u = u.substring(0, slash);
            int q = u.indexOf('?');
            if (q >= 0) u = u.substring(0, q);
            int at = u.indexOf('@');
            if (at >= 0) u = u.substring(at + 1);
            int colon = u.lastIndexOf(':');
            if (colon > 0) u = u.substring(0, colon);
            return u.toLowerCase();
        } catch (Exception e) {
            return "";
        }
    }
}