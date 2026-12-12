package com.nexus.start;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.net.http.SslCertificate;
import android.os.Build;
import android.os.Bundle;
import android.print.PrintManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.ValueCallback;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** User-triggered actions for the current WebView; no shared browsing-profile changes. */
final class PageTools {
    private static final int ARTICLE_LIMIT = 60000;
    private static final String ARCHIVE_NAME = "[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\\.mhtml";
    private static final String VISIBLE = "function visible(e){if(!e||!e.getClientRects().length)return false;"
            + "for(var p=e;p&&p.nodeType===1;p=p.parentElement){var s=getComputedStyle(p);"
            + "if(s.display==='none'||s.visibility==='hidden'||s.visibility==='collapse'||s.opacity==='0'||"
            + "p.hidden||p.getAttribute('aria-hidden')==='true')return false;}return true;}";
    private static final String ARTICLE_JS = "(function(){" + VISIBLE
            + "function nearest(e,q){for(var p=e;p;p=p.parentElement){var m=p.matches||p.webkitMatchesSelector;"
            + "if(m&&m.call(p,q))return p;}return null;}"
            + "var root=document.querySelector('article')||document.querySelector('main,[role=main]');if(!visible(root))root=document.body;"
            + "if(!root)return null;var walker=document.createTreeWalker(root,NodeFilter.SHOW_TEXT,null,false),"
            + "s='',last=null,n,i=0,limit=" + ARTICLE_LIMIT + ";while((n=walker.nextNode())&&i++<20000&&s.length<limit){"
            + "var p=n.parentElement;if(!p||nearest(p,'script,style,noscript,nav,aside,footer,form,button,select,textarea,svg,[contenteditable],[role=navigation]'))continue;"
            + "var t=n.nodeValue.replace(/\\s+/g,' ').trim();if(!t||!visible(p))continue;"
            + "var b=nearest(p,'h1,h2,h3,h4,h5,h6,p,li,blockquote,pre,section,div,td')||p;"
            + "s+=(b===last?' ':(s?'\\n\\n':''))+t;last=b;}"
            + "return {text:s.slice(0,limit),partial:s.length>=limit||i>=20000,"
            + "lang:(document.documentElement.lang||'').slice(0,35)};})()";
    private static final String STATS_JS = "(function(){var t=document.body?document.body.innerText.slice(0,200001):'',"
            + "p=window.performance&&performance.timing,r=window.performance&&performance.getEntriesByType?performance.getEntriesByType('resource'):[];"
            + "return {chars:t.length,words:t.trim()?t.trim().split(/\\s+/).length:0,links:document.links.length,"
            + "images:document.images.length,media:document.querySelectorAll('video,audio').length,"
            + "headings:document.querySelectorAll('h1,h2,h3,h4,h5,h6').length,"
            + "elements:document.getElementsByTagName('*').length,resources:r.length,"
            + "height:document.documentElement.scrollHeight,load:p&&p.loadEventEnd>p.navigationStart?p.loadEventEnd-p.navigationStart:0};})()";
    private static final String MEDIA_JS = "(function(){" + VISIBLE
            + "var a=[],seen=Object.create(null),es=document.querySelectorAll('video,audio,a[href]');"
            + "for(var i=0;i<es.length&&i<3000&&a.length<100;i++){var e=es[i];"
            + "if(!visible(e)||e.mediaKeys||e.srcObject)continue;"
            + "var isLink=e.tagName==='A',u=e.href||e.currentSrc||e.src||'',p;"
            + "if(!u||u.length>4096)continue;try{p=new URL(u,document.baseURI);}catch(err){continue;}"
            + "if(!/^https?:$/.test(p.protocol)||p.username||p.password||seen[p.href])continue;"
            + "if(isLink&&!/\\.(mp4|webm|ogv|mov|m4v|mp3|m4a|aac|opus|oga|ogg|wav|flac)$/i.test(p.pathname))continue;"
            + "seen[p.href]=true;a.push({url:p.href,label:(e.getAttribute('aria-label')||e.title||"
            + "(isLink?e.innerText:'')||'').trim().slice(0,120),kind:isLink?'媒体链接':e.tagName==='VIDEO'?'视频':'音频'});}return a;})()";

    private PageTools() { }

    static void show(BrowserActivity a) {
        if (!alive(a)) return;
        final WebView web = a.currentWeb();
        final String url = web == null ? null : web.getUrl();
        final String[] actions = {
                "页面内查找", "切换沉浸阅读模式", "朗读正文 / 停止朗读", "页面结构与统计", "TLS 证书与 SHA-256",
                "保存完整离线页面", a.incognito ? "离线页面库" : "离线页面库 · " + offlineCount(a) + " 页",
                "分享当前页面", "复制页面地址", "复制无跟踪参数地址", "翻译为简体中文", "打印或另存为 PDF",
                "媒体中心", "当前页脚本命令"
        };
        String host = http(url) ? Uri.parse(url).getHost() : "当前页面";
        AlertDialog.Builder builder = builder(a);
        ArrayAdapter<String> list = new ArrayAdapter<>(builder.getContext(), android.R.layout.simple_list_item_1, actions);
        AlertDialog menu = builder.setTitle("页面工具 · " + host)
                .setAdapter(list, (d, which) -> {
                    if (which == 6) { showOffline(a); return; }
                    if (!samePage(a, web, url)) { a.toast("当前页面已变化，请重新打开页面工具"); return; }
                    if (!http(url)) { a.toast("请先打开 HTTP 或 HTTPS 网页"); return; }
                    switch (which) {
                        case 0: find(a, web); break;
                        case 1: reader(a, web, url, false); break;
                        case 2: reader(a, web, url, true); break;
                        case 3: stats(a, web, url); break;
                        case 4: certificate(a, web, url); break;
                        case 5: saveArchive(a, web, url); break;
                        case 7: share(a, url); break;
                        case 8: copy(a, url, "已复制页面地址"); break;
                        case 9:
                            String clean = stripTracking(url);
                            copy(a, clean, clean.equals(url) ? "已复制地址（未发现已知跟踪参数）" : "已复制无跟踪参数地址");
                            break;
                        case 10: translate(a, web, url); break;
                        case 11: print(a, web); break;
                        case 12: media(a, web, url); break;
                        case 13: scripts(a, web, url); break;
                        default: break;
                    }
                }).setNegativeButton("关闭", null).create();
        open(a, menu, null);
        if (http(url)) evaluate(a, web, url, MEDIA_JS, value -> {
            if (!menu.isShowing() || !(value instanceof JSONArray)) return;
            actions[12] = "媒体中心 · 已发现 " + ((JSONArray) value).length() + " 项";
            list.notifyDataSetChanged();
        });
    }

    private static void find(BrowserActivity a, WebView web) {
        LinearLayout box = column(a);
        Context theme = builder(a).getContext();
        EditText query = new EditText(theme);
        query.setSingleLine(true);
        query.setSaveEnabled(false);
        query.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        query.setHint("输入要查找的文字");
        box.addView(query);
        TextView count = new TextView(a);
        count.setTextColor(a.textMuted);
        count.setText("输入文字以查找");
        box.addView(count);
        LinearLayout row = new LinearLayout(a);
        Button prev = button(theme, "上一处"), next = button(theme, "下一处");
        row.addView(prev, new LinearLayout.LayoutParams(0, a.dp(48), 1));
        row.addView(next, new LinearLayout.LayoutParams(0, a.dp(48), 1));
        box.addView(row);
        prev.setEnabled(false);
        next.setEnabled(false);
        prev.setOnClickListener(v -> web.findNext(false));
        next.setOnClickListener(v -> web.findNext(true));
        AlertDialog dialog = builder(a).setTitle("页面内查找").setView(box)
                .setNegativeButton("结束查找", null).create();
        web.setFindListener((index, matches, done) -> {
            if (!dialog.isShowing() || query.length() == 0) return;
            prev.setEnabled(done && matches > 0);
            next.setEnabled(done && matches > 0);
            count.setText(done ? (matches == 0 ? "无匹配结果" : (index + 1) + " / " + matches) : "正在查找…");
        });
        query.addTextChangedListener(new TextWatcher() {
            private final Runnable search = () -> {
                if (dialog.isShowing() && query.length() > 0) web.findAllAsync(query.getText().toString());
            };
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int n) {
                query.removeCallbacks(search);
                prev.setEnabled(false);
                next.setEnabled(false);
                if (s.length() == 0) {
                    web.clearMatches();
                    count.setText("输入文字以查找");
                } else {
                    count.setText("正在查找…");
                    query.postDelayed(search, 150);
                }
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        Window window = dialog.getWindow();
        if (window != null) {
            window.setGravity(Gravity.TOP);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        query.requestFocus();
        open(a, dialog, () -> { web.setFindListener(null); web.clearMatches(); });
    }

    private static void reader(BrowserActivity a, WebView web, String url, boolean startSpeaking) {
        String title = label(web.getTitle(), Uri.parse(url).getHost(), 140);
        evaluate(a, web, url, ARTICLE_JS, value -> {
            JSONObject data = object(value);
            String text = data == null ? "" : data.optString("text").trim();
            if (text.isEmpty()) { a.toast("本页没有可提取的可见正文"); return; }
            LinearLayout box = column(a);
            box.setBackgroundColor(a.page);
            TextView article = new TextView(a);
            article.setTextColor(a.textMain);
            article.setTextSize(19);
            article.setLineSpacing(a.dp(6), 1.05f);
            article.setTextIsSelectable(true);
            article.setText(text + (data.optBoolean("partial") ? "\n\n［已显示正文前段］" : ""));
            ScrollView scroll = new ScrollView(a);
            scroll.addView(article);
            box.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            TextView status = new TextView(a);
            status.setTextColor(a.textMuted);
            status.setText("正文在设备上提取；朗读仅使用已安装的离线语音。");
            if (!startSpeaking) box.addView(status);
            AlertDialog dialog = builder(a).setTitle(startSpeaking ? "朗读正文" : title)
                    .setView(startSpeaking ? statusBox(a, status) : box)
                    .setPositiveButton("开始朗读", null).setNegativeButton(startSpeaking ? "关闭" : "退出阅读", null).create();
            Speech speech = new Speech(a, status, text, data.optString("lang"));
            open(a, dialog, speech::close);
            Button toggle = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            speech.button = toggle;
            toggle.setOnClickListener(v -> { if (speech.active) speech.stop(); else speech.start(); });
            if (startSpeaking) speech.start();
            else size(a, dialog, 0.92f, 0.83f);
        });
    }

    private static final class Speech {
        final BrowserActivity a;
        final TextView status;
        final String text;
        final Locale locale;
        Button button;
        TextToSpeech engine;
        boolean ready;
        boolean active;
        boolean closed;
        int generation;
        int offset;

        Speech(BrowserActivity a, TextView status, String text, String lang) {
            this.a = a; this.status = status; this.text = text;
            Locale page = Locale.forLanguageTag(lang.replace('_', '-'));
            if (page.getLanguage().isEmpty()) {
                page = Locale.getDefault();
                for (int i = 0; i < text.length(); i++) {
                    char c = text.charAt(i);
                    if (c >= 0x3400 && c <= 0x9FFF) { page = Locale.CHINESE; break; }
                }
            }
            locale = page;
        }

        void start() {
            if (closed || active) return;
            active = true;
            generation++;
            offset = 0;
            button.setText("停止朗读");
            status.setText("正在准备离线语音…");
            if (engine == null) {
                try {
                    engine = new TextToSpeech(a.getApplicationContext(), result -> status.post(() -> initialize(result)));
                } catch (RuntimeException e) { failed("设备上的语音引擎不可用"); }
            } else if (ready) {
                next(generation);
            }
        }

        void initialize(int result) {
            if (closed || engine == null) return;
            if (result != TextToSpeech.SUCCESS) { reset(); failed("设备上的语音引擎不可用"); return; }
            Voice best = null;
            int score = Integer.MIN_VALUE;
            try {
                Set<Voice> voices = engine.getVoices();
                if (voices != null) for (Voice voice : voices) {
                    Locale language = voice.getLocale();
                    Set<String> features = voice.getFeatures();
                    if (voice.isNetworkConnectionRequired() || !language.getLanguage().equals(locale.getLanguage())
                            || (features != null && features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))) continue;
                    int rank = (language.equals(locale) ? 500 : 0) + voice.getQuality() - voice.getLatency() / 10;
                    if (rank > score) { score = rank; best = voice; }
                }
                if (best == null || engine.setVoice(best) != TextToSpeech.SUCCESS
                        || engine.getVoice() == null || engine.getVoice().isNetworkConnectionRequired()) {
                    reset(); failed("未安装适合本页语言的离线语音，请在系统语音设置中安装"); return;
                }
                engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { }
                    @Override public void onDone(String id) { status.post(() -> { if (valid(id)) next(generation); }); }
                    @Override public void onError(String id) { status.post(() -> { if (valid(id)) failed("朗读失败，请检查离线语音包"); }); }
                });
                ready = true;
                if (active) next(generation);
            } catch (RuntimeException e) { reset(); failed("设备上的离线语音不可用"); }
        }

        private boolean valid(String id) {
            return !closed && active && id.equals("nexus-page-" + generation + "-" + offset);
        }

        void next(int expected) {
            if (closed || !active || generation != expected) return;
            if (offset >= text.length()) { failed("朗读结束"); return; }
            int max = Math.min(1900, TextToSpeech.getMaxSpeechInputLength());
            int end = Math.min(text.length(), offset + max);
            if (end < text.length()) {
                int split = Math.max(text.lastIndexOf('\n', end - 1), text.lastIndexOf(' ', end - 1));
                if (split > offset + max / 2) end = split + 1;
                if (Character.isHighSurrogate(text.charAt(end - 1))) end--;
            }
            String part = text.substring(offset, end);
            offset = end;
            status.setText("正在离线朗读…");
            try {
                if (engine.speak(part, TextToSpeech.QUEUE_FLUSH, null, "nexus-page-" + generation + "-" + offset)
                        != TextToSpeech.SUCCESS) failed("朗读失败，请检查离线语音包");
            } catch (RuntimeException e) { failed("朗读失败，请检查离线语音包"); }
        }

        void failed(String message) { active = false; button.setText("开始朗读"); status.setText(message); }
        void stop() { generation++; if (engine != null && ready) engine.stop(); failed("已停止朗读"); }
        void reset() { if (engine != null) engine.shutdown(); engine = null; ready = false; }
        void close() { closed = true; active = false; generation++; reset(); }
    }

    private static void stats(BrowserActivity a, WebView web, String url) {
        String title = label(web.getTitle(), "（无标题）", 200);
        evaluate(a, web, url, STATS_JS, value -> {
            JSONObject x = object(value);
            if (x == null) { a.toast("没有读取到页面统计"); return; }
            boolean limited = x.optInt("chars") > 200000;
            message(a, "页面结构与统计", title + "\n" + url
                    + "\n\n可见文本字符数（UTF-16）：" + x.optInt("chars") + (limited ? "（截取）" : "")
                    + "\n按空白分段：" + x.optInt("words") + (limited ? "（截取）" : "")
                    + "\n链接：" + x.optInt("links") + "　图片：" + x.optInt("images") + "　媒体：" + x.optInt("media")
                    + "\n标题节点：" + x.optInt("headings") + "　DOM 元素：" + x.optInt("elements")
                    + "\n已记录资源：" + x.optInt("resources") + "\n文档高度：" + x.optInt("height") + " CSS px"
                    + "\n页面加载耗时：" + (x.optLong("load") > 0 ? x.optLong("load") + " ms" : "暂无数据"));
        });
    }

    private static void certificate(BrowserActivity a, WebView web, String url) {
        if (!"https".equalsIgnoreCase(Uri.parse(url).getScheme())) {
            message(a, "TLS 证书与 SHA-256", "此页面使用 HTTP，没有 TLS 证书。");
            return;
        }
        SslCertificate cert = web.getCertificate();
        if (cert == null) { message(a, "TLS 证书与 SHA-256", "当前 WebView 尚未提供证书。"); return; }
        String hash = null;
        try {
            byte[] raw = null;
            if (Build.VERSION.SDK_INT >= 29) {
                X509Certificate x509 = cert.getX509Certificate();
                if (x509 != null) raw = x509.getEncoded();
            }
            if (raw == null) {
                Bundle snapshot = SslCertificate.saveState(cert);
                if (snapshot != null) raw = snapshot.getByteArray("x509-certificate");
            }
            if (raw != null && raw.length > 0) {
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw);
                StringBuilder hex = new StringBuilder();
                for (byte b : digest) {
                    if (hex.length() > 0) hex.append(':');
                    hex.append(String.format(Locale.ROOT, "%02X", b & 0xFF));
                }
                hash = hex.toString();
            }
        } catch (Exception ignored) { }
        message(a, "TLS 证书与 SHA-256", "主机：" + Uri.parse(url).getHost()
                + "\n签发对象：" + (cert.getIssuedTo() == null ? "未知" : cert.getIssuedTo().getDName())
                + "\n签发者：" + (cert.getIssuedBy() == null ? "未知" : cert.getIssuedBy().getDName())
                + "\n生效：" + date(cert.getValidNotBeforeDate()) + "\n到期：" + date(cert.getValidNotAfterDate())
                + "\n\nSHA-256：\n" + (hash == null ? "当前 WebView 未提供可用的原始证书" : hash));
    }

    private static File archiveDir(BrowserActivity a) {
        return new File(a.getNoBackupFilesDir(), "page-archives");
    }

    private static boolean owned(File dir, File file) {
        try {
            return file.getName().matches(ARCHIVE_NAME) && file.isFile() && file.length() > 0
                    && file.getCanonicalFile().getParentFile().equals(dir.getCanonicalFile())
                    && file.getCanonicalFile().getName().equals(file.getName());
        } catch (IOException | SecurityException e) { return false; }
    }

    private static File[] archives(BrowserActivity a) {
        if (a.incognito) return new File[0];
        final File dir = archiveDir(a);
        File[] list = dir.listFiles(file -> owned(dir, file));
        if (list == null) return new File[0];
        Arrays.sort(list, (p, q) -> Long.compare(q.lastModified(), p.lastModified()));
        return list;
    }

    static int offlineCount(BrowserActivity a) { return archives(a).length; }

    private static void saveArchive(BrowserActivity a, WebView web, String url) {
        if (a.incognito) { a.toast("无痕窗口不写入离线页面库"); return; }
        if (web.getProgress() < 100) { a.toast("请等页面加载完成后再保存"); return; }
        File dir = archiveDir(a);
        if (!dir.isDirectory() && !dir.mkdirs()) { a.toast("离线目录创建失败"); return; }
        String id = UUID.randomUUID().toString();
        File pending = new File(dir, ".pending-" + id + ".mhtml");
        File file = new File(dir, id + ".mhtml");
        String title = label(web.getTitle(), Uri.parse(url).getHost(), 160);
        try {
            web.saveWebArchive(pending.getAbsolutePath(), false, saved -> {
                boolean ok = false;
                try {
                    ok = saved != null && pending.getCanonicalFile().equals(new File(saved).getCanonicalFile())
                            && pending.isFile() && pending.length() > 0 && samePage(a, web, url) && pending.renameTo(file);
                } catch (IOException | RuntimeException ignored) { }
                if (!ok) {
                    pending.delete();
                    if (alive(a)) a.toast("离线页面保存失败或页面已切换");
                    return;
                }
                try (FileOutputStream output = new FileOutputStream(archiveTitleFile(file))) {
                    output.write(title.getBytes(StandardCharsets.UTF_8));
                } catch (IOException ignored) { }
                a.toast("已保存至离线页面库（MHTML）");
            });
        } catch (RuntimeException e) { pending.delete(); a.toast("离线页面保存失败"); }
    }

    private static File archiveTitleFile(File file) { return new File(file.getParentFile(), file.getName() + ".title"); }

    private static String archiveTitle(File file) {
        String fallback = "离线页面 · " + date(new Date(file.lastModified()));
        try (FileInputStream input = new FileInputStream(archiveTitleFile(file))) {
            byte[] bytes = new byte[1024];
            int count = input.read(bytes);
            return count > 0 ? label(new String(bytes, 0, count, StandardCharsets.UTF_8), fallback, 160) : fallback;
        } catch (IOException ignored) { return fallback; }
    }

    static void showOffline(BrowserActivity a) {
        if (!alive(a)) return;
        if (a.incognito) { message(a, "离线页面库", "请在普通窗口查看已保存的离线页面。"); return; }
        File[] entries = archives(a);
        if (entries.length == 0) {
            message(a, "离线页面库 · 0 页", "还没有离线页面。可以从“页面工具 → 保存完整离线页面”添加。");
            return;
        }
        String[] labels = new String[entries.length];
        for (int i = 0; i < entries.length; i++) labels[i] = archiveTitle(entries[i]) + "\n"
                + date(new Date(entries[i].lastModified())) + " · " + android.text.format.Formatter.formatFileSize(a, entries[i].length());
        AlertDialog library = builder(a).setTitle("离线页面库 · " + entries.length + " 页")
                .setItems(labels, (d, which) -> archiveActions(a, entries[which]))
                .setNegativeButton("关闭", null).create();
        open(a, library, null);
    }

    private static void archiveActions(BrowserActivity a, File file) {
        if (a.incognito || !owned(archiveDir(a), file)) { a.toast("离线页面已不存在"); return; }
        AlertDialog actions = builder(a).setTitle(archiveTitle(file))
                .setItems(new String[]{"离线打开", "删除此归档"}, (d, which) -> {
                    if (which == 0) openArchive(a, file);
                    else open(a, builder(a).setTitle("删除离线页面？").setMessage(archiveTitle(file))
                            .setPositiveButton("删除", (x, b) -> {
                                if (owned(archiveDir(a), file) && file.delete()) {
                                    archiveTitleFile(file).delete();
                                    showOffline(a);
                                } else a.toast("离线页面删除失败");
                            }).setNegativeButton("取消", null).create(), null);
                }).setNegativeButton("返回离线页面库", (d, b) -> showOffline(a)).create();
        open(a, actions, null);
    }

    @SuppressWarnings("deprecation")
    private static void openArchive(BrowserActivity a, File file) {
        if (a.incognito || !owned(archiveDir(a), file)) { a.toast("离线页面已不存在"); return; }
        // File access is enabled only in this separate, scriptless, network-blocked viewer.
        // It receives only one validated private archive URI; every page navigation is blocked.
        final String selected = Uri.fromFile(file).toString();
        final WebView view = new WebView(a);
        WebSettings s = view.getSettings();
        s.setJavaScriptEnabled(false);
        s.setDomStorageEnabled(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setAllowFileAccess(true);
        s.setBlockNetworkLoads(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        view.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView w, String url) { return true; }
            @Override public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest req) { return true; }
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView w, String url) { return allowArchiveResource(url); }
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView w, WebResourceRequest req) { return allowArchiveResource(req.getUrl().toString()); }
            private android.webkit.WebResourceResponse allowArchiveResource(String url) {
                if (selected.equals(url) || url.startsWith("data:") || "about:blank".equals(url)) return null;
                // Network URL components may be satisfied by the archive itself; WebSettings blocks any network fallback.
                if (http(url)) return null;
                return new android.webkit.WebResourceResponse("text/plain", "UTF-8", null);
            }
        });
        final LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        AlertDialog dialog = builder(a).setTitle(archiveTitle(file)).setView(box)
                .setNegativeButton("关闭", null).setNeutralButton("离线页面库", (d, b) -> showOffline(a)).create();
        open(a, dialog, () -> { view.stopLoading(); box.removeView(view); view.destroy(); });
        size(a, dialog, 0.95f, 0.90f);
        view.loadUrl(selected);
    }

    private static void share(BrowserActivity a, String url) {
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url);
        try { a.startActivity(Intent.createChooser(send, "分享当前页面")); }
        catch (RuntimeException e) { a.toast("系统分享暂不可用"); }
    }

    private static void copy(BrowserActivity a, String url, String result) {
        try {
            ClipboardManager clipboard = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard == null) { a.toast("系统剪贴板暂不可用"); return; }
            clipboard.setPrimaryClip(ClipData.newPlainText("网页地址", url));
            a.toast(result);
        } catch (RuntimeException e) { a.toast("复制失败"); }
    }

    static String stripTracking(String url) {
        int hash = url.indexOf('#');
        int query = url.indexOf('?');
        if (query < 0 || (hash >= 0 && query > hash)) return url;
        int end = hash < 0 ? url.length() : hash;
        String[] params = url.substring(query + 1, end).split("&", -1);
        List<String> keep = new ArrayList<>();
        boolean changed = false;
        for (String param : params) {
            int equals = param.indexOf('=');
            String key = Uri.decode(equals < 0 ? param : param.substring(0, equals)).toLowerCase(Locale.ROOT);
            switch (key) {
                case "utm_source": case "utm_medium": case "utm_campaign": case "utm_term": case "utm_content":
                case "utm_id": case "utm_source_platform": case "utm_creative_format": case "utm_marketing_tactic":
                case "fbclid": case "gclid": case "dclid": case "gbraid": case "wbraid": case "msclkid":
                case "mc_cid": case "mc_eid": case "igshid": case "ttclid": case "twclid": case "yclid":
                case "_hsenc": case "_hsmi": case "mkt_tok": changed = true; break;
                default: keep.add(param);
            }
        }
        if (!changed) return url;
        StringBuilder clean = new StringBuilder(url.substring(0, query));
        if (!keep.isEmpty()) clean.append('?').append(android.text.TextUtils.join("&", keep));
        if (hash >= 0) clean.append(url.substring(hash));
        return clean.toString();
    }

    private static void translate(BrowserActivity a, WebView web, String url) {
        Uri source = Uri.parse(url);
        if (source.getEncodedUserInfo() != null) { a.toast("含登录凭据的地址不会发往翻译服务"); return; }
        open(a, builder(a).setTitle("翻译为简体中文")
                .setMessage("在新标签页打开 Google 翻译。网页地址将发送给该服务，私密或需登录的网页可能无法翻译。")
                .setPositiveButton("打开翻译", (d, b) -> {
                    if (!samePage(a, web, url)) return;
                    String target = Uri.parse("https://translate.google.com/translate").buildUpon()
                            .appendQueryParameter("sl", "auto").appendQueryParameter("tl", "zh-CN")
                            .appendQueryParameter("u", stripTracking(source.buildUpon().fragment(null).build().toString())).toString();
                    a.newTab(target, a.incognito);
                }).setNegativeButton("取消", null).create(), null);
    }

    private static void print(BrowserActivity a, WebView web) {
        try {
            PrintManager manager = (PrintManager) a.getSystemService(Context.PRINT_SERVICE);
            if (manager == null) { a.toast("系统打印服务不可用"); return; }
            String title = label(web.getTitle(), "网页", 120);
            manager.print(title, web.createPrintDocumentAdapter(title), null);
        } catch (RuntimeException e) { a.toast("启动系统打印失败"); }
    }

    private static void media(BrowserActivity a, WebView web, String url) {
        evaluate(a, web, url, MEDIA_JS, value -> {
            JSONArray raw = value instanceof JSONArray ? (JSONArray) value : null;
            if (raw == null) { a.toast("当前页面媒体读取失败"); return; }
            List<String> urls = new ArrayList<>(), labels = new ArrayList<>();
            for (int i = 0; i < raw.length() && i < 100; i++) {
                JSONObject item = raw.optJSONObject(i);
                if (item == null) continue;
                String u = item.optString("url");
                if (!http(u) || Uri.parse(u).getEncodedUserInfo() != null) continue;
                urls.add(u);
                labels.add(item.optString("kind") + " · " + label(item.optString("label"), u, 115));
            }
            String title = "媒体中心 · 已发现 " + urls.size() + " 项";
            if (urls.isEmpty()) { message(a, title, "当前页面未发现可直接打开的普通媒体链接。"); return; }
            open(a, builder(a).setTitle(title).setItems(labels.toArray(new String[0]), (d, which) -> {
                if (!samePage(a, web, url)) return;
                String u = urls.get(which);
                open(a, builder(a).setTitle(labels.get(which)).setMessage(u)
                        .setPositiveButton("在新标签页打开", (x, b) -> {
                            if (samePage(a, web, url)) a.newTab(u, a.incognito);
                        }).setNeutralButton("复制链接", (x, b) -> copy(a, u, "已复制媒体链接"))
                        .setNegativeButton("关闭", null).create(), null);
            }).setNegativeButton("关闭", null).create(), null);
        });
    }

    private static void scripts(BrowserActivity a, WebView web, String url) {
        if (a.incognito) { message(a, "当前页脚本命令", "无痕窗口不读取或执行已保存的用户脚本。"); return; }
        List<Store.Item> entries = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (Store.Item item : Store.scripts(a)) {
            if (item.url == null || item.url.trim().isEmpty()) continue;
            entries.add(item);
            labels.add(label(item.name, "未命名脚本", 100));
        }
        if (entries.isEmpty()) { message(a, "当前页脚本命令", "暂无已保存的用户脚本。"); return; }
        open(a, builder(a).setTitle("当前页脚本命令")
                .setItems(labels.toArray(new String[0]), (d, n) -> {
                    open(a, builder(a).setTitle("执行「" + labels.get(n) + "」？")
                            .setMessage("脚本会在当前网页中运行，并可读取或修改该页面内容。\n" + Uri.parse(url).getHost())
                            .setPositiveButton("执行", (x, b) -> {
                                if (a.incognito || !samePage(a, web, url)) { a.toast("页面已变化，脚本未执行"); return; }
                                try {
                                    web.evaluateJavascript(entries.get(n).url, null);
                                    a.toast("已触发脚本");
                                } catch (RuntimeException e) { a.toast("脚本未触发"); }
                            }).setNegativeButton("取消", null).create(), null);
                }).setNegativeButton("关闭", null).create(), null);
    }

    private static void evaluate(BrowserActivity a, WebView web, String url, String js, ValueCallback<Object> read) {
        try {
            web.evaluateJavascript(js, raw -> {
                if (!samePage(a, web, url)) return;
                Object result = null;
                try { if (raw != null) result = new JSONTokener(raw).nextValue(); }
                catch (Exception ignored) { }
                read.onReceiveValue(result);
            });
        } catch (RuntimeException e) { a.toast("当前网页暂时不可读取"); }
    }

    private static AlertDialog.Builder builder(BrowserActivity a) {
        return new AlertDialog.Builder(a, a.dark ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert);
    }

    private static JSONObject object(Object value) { return value instanceof JSONObject ? (JSONObject) value : null; }
    private static boolean alive(BrowserActivity a) { return !a.isFinishing() && !a.isDestroyed(); }
    private static boolean samePage(BrowserActivity a, WebView web, String url) {
        return alive(a) && web != null && a.currentWeb() == web && (url == null ? web.getUrl() == null : url.equals(web.getUrl()));
    }
    private static boolean http(String url) {
        if (url == null) return false;
        Uri uri = Uri.parse(url);
        return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                && uri.getHost() != null && !uri.getHost().isEmpty();
    }

    private static void open(BrowserActivity a, Dialog dialog, Runnable cleanup) {
        if (!alive(a)) { if (cleanup != null) cleanup.run(); return; }
        Dialog previous = a.overlay;
        if (previous != null && previous != dialog && previous.isShowing()) previous.dismiss();
        a.overlay = dialog;
        dialog.setOnDismissListener(d -> {
            if (a.overlay == dialog) a.overlay = null;
            if (cleanup != null) cleanup.run();
        });
        dialog.show();
    }

    private static void size(BrowserActivity a, Dialog dialog, float width, float height) {
        Window window = dialog.getWindow();
        if (window == null) return;
        android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();
        window.setLayout((int) (dm.widthPixels * width), (int) (dm.heightPixels * height));
    }

    private static LinearLayout column(BrowserActivity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(a.dp(20), a.dp(10), a.dp(20), a.dp(12));
        return box;
    }

    private static LinearLayout statusBox(BrowserActivity a, TextView status) {
        LinearLayout box = column(a);
        box.addView(status);
        return box;
    }

    private static Button button(Context context, String text) {
        Button button = new Button(context);
        button.setText(text);
        return button;
    }

    private static String label(String text, String fallback, int limit) {
        String clean = text == null ? "" : text.replaceAll("[\\p{Cntrl}\\u202A-\\u202E\\u2066-\\u2069]+", " ").trim();
        if (clean.isEmpty()) clean = fallback;
        return clean.length() > limit ? clean.substring(0, limit - 1) + "…" : clean;
    }

    private static String date(Date value) {
        return value == null ? "未知" : DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(value);
    }

    private static void message(BrowserActivity a, String title, String text) {
        TextView info = new TextView(a);
        info.setTextColor(a.textMain);
        info.setTextSize(15);
        info.setTextIsSelectable(true);
        info.setText(text);
        info.setPadding(a.dp(22), a.dp(12), a.dp(22), a.dp(16));
        ScrollView scroll = new ScrollView(a);
        scroll.addView(info);
        open(a, builder(a).setTitle(title).setView(scroll)
                .setPositiveButton("关闭", null).create(), null);
    }
}
