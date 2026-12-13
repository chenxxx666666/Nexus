package com.nexus.start;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 应用内置浏览器：多标签、无痕、下载中心、历史记录，全部在 App 内部完成，不跳系统浏览器。
 * 右下角悬浮按钮展开二级菜单（无痕 / 下载 / 多页面）。
 */
public class BrowserActivity extends Activity {

    public static final String EXTRA_URL = "nexus.url";
    public static final String EXTRA_ENGINE = "nexus.engine";
    static final String EXTRA_NEW_TAB = "nexus.newTab";
    static final int MAX_TABS = 20;

    static final int LIGHT_PAGE = 0xFFFFFFFF;
    static final int DARK_PAGE = 0xFF1C1C1E;
    static final int LIGHT_FIELD = 0xFFF0F0F3;
    static final int DARK_FIELD = 0xFF2C2C2E;
    static final int ACCENT = 0xFF007AFF;
    static final int ACCENT_DARK = 0xFF64D2FF;
    static final int WARN = 0xFFFF9F0A;

    static final int MENU_ID_WIFI = 0;

    boolean dark;
    boolean incognito;
    int page;
    int barBg;
    int field;
    int accent;
    int textMain;
    int textMuted;
    String engine = "baidu";

    final ArrayList<Tab> tabs = new ArrayList<Tab>();
    int current = -1;
    final java.util.ArrayDeque<String> closedTabs = new java.util.ArrayDeque<>();

    EditText urlBar;
    LoadProgress loading;
    TextView tabCount;
    TextView backBtn;
    FrameLayout webHost;
    TextView fab;
    TextView incognitoTag;
    Dialog overlay;
    ScanRouter scanRouter;
    private PendingDownload pendingDownload;
    private static final int REQ_DOWNLOAD_STORAGE = 1004;

    static class Tab {
        WebView web;
        String title = "";
        volatile String url = "";
        boolean priv;
        boolean desktop;
        boolean webDark;
        Bundle frozen;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dark = Prefs.isDark(this);
        incognito = isPrivateWindow();
        if (!prepareProfile()) {
            finish();
            return;
        }
        engine = Prefs.getEngine(this);
        paintPalette();
        createContent(savedInstanceState);
    }

    // The launcher shares native panels, but never consumes browser intents or creates a tab.
    protected void createContent(Bundle savedInstanceState) {
        String extraEngine = getIntent().getStringExtra(EXTRA_ENGINE);
        if (extraEngine != null && !extraEngine.isEmpty()) {
            engine = extraEngine;
            Prefs.setEngine(this, extraEngine);
        }
        buildUi();
        if (savedInstanceState == null && getIntent().getBooleanExtra(EXTRA_NEW_TAB, false)) {
            openBlankTab();
            return;
        }

        String url = getIntent().getStringExtra(EXTRA_URL);
        if (url == null || url.trim().isEmpty()) url = "about:blank";
        ArrayList<String> restored = !incognito && savedInstanceState != null
                ? savedInstanceState.getStringArrayList("open_tabs") : null;
        if (restored == null || restored.isEmpty()) {
            newTab(url.trim(), incognito);
        } else {
            ArrayList<String> titles = savedInstanceState.getStringArrayList("tab_titles");
            for (int i = 0; i < Math.min(MAX_TABS, restored.size()); i++) {
                Tab t = addTab(restored.get(i), false);
                if (titles != null && i < titles.size()) t.title = titles.get(i);
            }
            switchTab(Math.min(tabs.size() - 1, Math.max(0, savedInstanceState.getInt("active_tab"))));
        }
    }

    protected boolean isHome() { return false; }
    protected boolean isPrivateWindow() { return false; }
    protected boolean prepareProfile() { return true; }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (incognito || isHome()) return;
        ArrayList<String> urls = new ArrayList<>();
        ArrayList<String> titles = new ArrayList<>();
        for (Tab t : tabs) {
            boolean valid = isWebUrl(t.url) && t.url.length() <= 2048;
            urls.add(valid ? t.url : "about:blank");
            titles.add(valid && t.title != null ? t.title.substring(0, Math.min(120, t.title.length())) : "");
        }
        out.putStringArrayList("open_tabs", urls);
        out.putStringArrayList("tab_titles", titles);
        out.putInt("active_tab", current);
    }

    void changeTheme(boolean value) {
        Prefs.setDark(this, value);
        recreate();
    }

    void changeEngine(String value) {
        engine = value;
        Prefs.setEngine(this, value);
    }

    void paintPalette() {
        page = dark ? DARK_PAGE : LIGHT_PAGE;
        barBg = page;
        field = dark ? DARK_FIELD : LIGHT_FIELD;
        accent = dark ? ACCENT_DARK : ACCENT;
        textMain = dark ? 0xFFFFFFFF : 0xFF1D1D1F;
        textMuted = dark ? 0x99EBEBF5 : 0x993C3C43;
    }

    int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    GradientDrawable pill(int color, float radiusDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radiusDp));
        return shape;
    }

    TextView iconButton(String glyph, float sizeDp) {
        TextView view = new TextView(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(38)));
        view.setGravity(Gravity.CENTER);
        view.setText(glyph);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeDp);
        view.setTextColor(accent);
        view.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(dark ? 0x30FFFFFF : 0x20007AFF), null, pill(0xFFFFFFFF, 18)));
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    /** 当前标签页，可能为 null（全部关闭的瞬间）。 */
    Tab tab() {
        if (current < 0 || current >= tabs.size()) return null;
        return tabs.get(current);
    }

    WebView currentWeb() {
        Tab t = tab();
        return t == null ? null : t.web;
    }

    // ------------------------------------------------------------ UI

    void buildUi() {
        FrameLayout rootView = new FrameLayout(this);
        rootView.setBackgroundColor(page);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(page);
        column.setFitsSystemWindows(true);
        rootView.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(barBg);
        bar.setPadding(dp(4), 0, dp(2), 0);
        bar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        backBtn = iconButton("‹", 26);
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                WebView web = currentWeb();
                if (web == null) {
                    finish();
                    return;
                }
                if (web.canGoBack()) {
                    web.goBack();
                } else if (tabs.size() > 1) {
                    closeTab(current);
                } else {
                    finish();
                }
            }
        });

        urlBar = new EditText(this);
        LinearLayout.LayoutParams fieldLp = new LinearLayout.LayoutParams(0, dp(36), 1f);
        fieldLp.setMargins(dp(2), 0, dp(2), 0);
        urlBar.setLayoutParams(fieldLp);
        urlBar.setSingleLine(true);
        urlBar.setBackground(pill(field, 18));
        urlBar.setPadding(dp(13), 0, dp(13), 0);
        urlBar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        urlBar.setTextColor(textMain);
        urlBar.setHintTextColor(textMuted);
        urlBar.setHint(incognito ? "无痕浏览 · 搜索或输入网址" : "搜索或输入网址");
        urlBar.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlBar.setImeOptions(EditorInfo.IME_ACTION_GO | (incognito && Build.VERSION.SDK_INT >= 26 ? EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING : 0));
        urlBar.setSelectAllOnFocus(false);
        urlBar.setIncludeFontPadding(false);
        urlBar.setGravity(Gravity.CENTER_VERTICAL);
        urlBar.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO
                        || actionId == EditorInfo.IME_ACTION_DONE
                        || actionId == EditorInfo.IME_ACTION_SEARCH
                        || (event != null && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER)) {
                    submit();
                    return true;
                }
                return false;
            }
        });

        TextView reloadBtn = iconButton("⟳", 19);
        reloadBtn.setContentDescription("刷新");
        reloadBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                WebView web = currentWeb();
                if (web != null && web.getUrl() != null) web.reload();
            }
        });

        TextView moreBtn = iconButton("⋯", 22);
        moreBtn.setContentDescription("当前页面快捷操作");
        moreBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showQuickActions();
            }
        });

        bar.addView(backBtn);
        bar.addView(urlBar);
        bar.addView(reloadBtn);
        tabCount = iconButton("1", 13);
        tabCount.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        GradientDrawable outline = pill(0, 6);
        outline.setStroke(dp(1.6f), accent);
        tabCount.setBackground(new android.graphics.drawable.InsetDrawable(
                new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x30007AFF), outline,
                        pill(0xFFFFFFFF, 6)), dp(6), dp(7), dp(6), dp(7)));
        tabCount.setOnClickListener(v -> showTabs());
        tabCount.setOnLongClickListener(v -> { openBlankTab(); return true; });
        bar.addView(tabCount);
        bar.addView(moreBtn);
        column.addView(bar);

        if (incognito) {
            incognitoTag = new TextView(this);
            LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(20));
            incognitoTag.setLayoutParams(tagLp);
            incognitoTag.setBackgroundColor(dark ? 0xFF2A2A2E : 0xFFF2F2F7);
            incognitoTag.setGravity(Gravity.CENTER);
            incognitoTag.setText("无痕模式 · 独立登录状态 · 不记录浏览历史");
            incognitoTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            incognitoTag.setTextColor(dark ? 0xFFC7C7CC : 0xFF8E8E93);
            column.addView(incognitoTag);
        }

        loading = new LoadProgress(this, accent);
        loading.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(2)));
        column.addView(loading);

        webHost = new FrameLayout(this);
        webHost.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        webHost.setBackgroundColor(page);
        column.addView(webHost);

        // Only one persistent control; all browser actions live in the second-level sheet.
        fab = new TextView(this);
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.BOTTOM | Gravity.END);
        fabLp.setMargins(0, 0, dp(14), dp(14));
        fab.setGravity(Gravity.CENTER);
        fab.setText("⋯");
        fab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        fab.setTextColor(dark ? ACCENT_DARK : 0xFF0075E8);
        GradientDrawable glass = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                dark ? new int[]{0xF52D4D69, 0xF51C364F} : new int[]{0xF5EEF8FF, 0xF5D6EAFF});
        glass.setShape(GradientDrawable.OVAL);
        glass.setStroke(dp(1), dark ? 0x7364D2FF : 0x48007AFF);
        fab.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(0x22007AFF), glass, null));
        fab.setElevation(dp(3));
        fab.setContentDescription("浏览器二级菜单");
        fab.setOnClickListener(v -> showMore());
        rootView.addView(fab, fabLp);

        setContentView(rootView);
        applySystemBars();
    }

    void applySystemBars() {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.setStatusBarColor(barBg);
            if (Build.VERSION.SDK_INT >= 29) window.setStatusBarContrastEnforced(false);
            window.setNavigationBarColor(barBg);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            int flags = window.getDecorView().getSystemUiVisibility();
            if (dark) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            } else {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (dark) {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                } else {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
            }
            window.getDecorView().setSystemUiVisibility(flags);
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    // ------------------------------------------------------------ 标签页

    Tab newTab(String url, boolean priv) {
        if (tabs.size() >= MAX_TABS) {
            toast("最多打开 " + MAX_TABS + " 个标签页");
            return null;
        }
        Tab t = addTab(url, priv);
        switchTab(tabs.size() - 1);
        return t;
    }

    private Tab addTab(String url, boolean priv) {
        Tab t = new Tab();
        t.priv = priv;
        t.url = isWebUrl(url) ? url : "about:blank";
        tabs.add(t);
        return t;
    }

    private void updateTabCount() {
        tabCount.setText(String.valueOf(tabs.size()));
        tabCount.setContentDescription(tabs.size() + " 个标签页，长按新建");
    }

    private void createWebView(Tab t) {
        WebView web = new WebView(this);
        web.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        web.setBackgroundColor(page);
        t.web = web;
        configureWeb(web, t);
        if (t.frozen != null) {
            SitePanel.apply(this, web, t.url, t.desktop);
            Bundle state = t.frozen;
            t.frozen = null;
            if (web.restoreState(state) == null && isWebUrl(t.url)) navigate(t, t.url);
        } else if (isWebUrl(t.url)) {
            navigate(t, t.url);
        }
    }

    private void attach(Tab t, int direction) {
        webHost.animate().cancel();
        webHost.setTranslationX(0);
        webHost.setAlpha(1f);
        if (t.web == null) createWebView(t);
        else t.web.onResume();
        webHost.removeAllViews();
        webHost.addView(t.web);
        if (urlBar.hasFocus()) hideKeyboard();
        urlBar.clearFocus();
        t.web.requestFocus();
        showAddress(t.url);
        updateBack();
        updateTabCount();
        loading.bind(isWebUrl(t.url) ? t.web.getProgress() : 100);
        if (direction != 0 && webHost.isLaidOut()) {
            webHost.setTranslationX(direction * dp(18));
            webHost.setAlpha(.86f);
            webHost.animate().translationX(0).alpha(1f).setDuration(185)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
        }
    }

    private void showAddress(String url) {
        String value = "about:blank".equals(url) ? "" : url;
        if (!urlBar.hasFocus() && !TextUtils.equals(value, urlBar.getText())) urlBar.setText(value);
    }

    void switchTab(int index) {
        if (index < 0 || index >= tabs.size() || index == current) return;
        int direction = current < 0 ? 0 : Integer.compare(index, current);
        WebView previous = currentWeb();
        if (previous != null) previous.onPause();
        current = index;
        attach(tabs.get(index), direction);
    }

    void closeTab(int index) {
        if (index < 0 || index >= tabs.size()) return;
        Tab t = tabs.remove(index);
        rememberClosed(t);
        destroyTab(t);
        if (tabs.isEmpty()) {
            finish();
            return;
        }
        if (index != current) {
            if (index < current) current--;
            updateTabCount();
            return;
        }
        current = Math.min(index, tabs.size() - 1);
        attach(tabs.get(current), current < index ? -1 : 1);
    }

    void destroyTab(Tab t) {
        if (t == null || t.web == null) return;
        try {
            if (t.web.getParent() != null) {
                ((ViewGroup) t.web.getParent()).removeView(t.web);
            }
            t.web.stopLoading();
            t.web.setWebChromeClient(null);
            t.web.setWebViewClient(null);
            t.web.destroy();
        } catch (Exception ignored) {
        }
        t.web = null;
    }

    void openBlankTab() {
        String home = !incognito && BrowserMenus.prefs(this).getBoolean("new_tab_home", false) ? Prefs.homeUrl(this) : "";
        Tab opened = newTab(isWebUrl(home) ? home : "about:blank", incognito);
        if (opened != null && !isWebUrl(home)) {
            urlBar.requestFocus();
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(urlBar, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void navigate(Tab t, String url) {
        if (!isWebUrl(url)) return;
        url = SitePanel.cleanUrl(this, url);
        SitePanel.apply(this, t.web, url, t.desktop);
        t.web.loadUrl(url);
    }

    void toggleDesktop() {
        Tab t = tab();
        if (t == null || !isWebUrl(t.url)) { toast("请先打开网页"); return; }
        t.desktop = !t.desktop;
        SitePanel.apply(this, t.web, t.url, t.desktop);
        t.web.reload();
        toast(t.desktop ? "已请求桌面网站" : "已恢复网站默认布局");
    }

    void togglePageDark() {
        Tab t = tab();
        if (t == null || !isWebUrl(t.url)) { toast("请先打开网页"); return; }
        t.webDark = !t.webDark;
        applyPageDark(t.web, t.webDark);
    }

    private void applyPageDark(WebView web, boolean enabled) {
        String rule = "html{color-scheme:dark!important;background:#121212!important;filter:invert(.9) hue-rotate(180deg)!important}img,video,canvas,iframe{filter:invert(1) hue-rotate(180deg)!important}";
        web.evaluateJavascript("(function(){var s=document.getElementById('nexus-page-dark');if(s)s.remove();" +
                (enabled ? "s=document.createElement('style');s.id='nexus-page-dark';s.textContent=" + org.json.JSONObject.quote(rule) + ";(document.head||document.documentElement).appendChild(s);" : "") + "})();", null);
    }

    void searchTabs() {
        BrowserMenus.Sheet panel = new BrowserMenus.Sheet(this, "搜索标签页", null);
        final EditText query = new EditText(this);
        query.setSingleLine(true);
        query.setHint("标题或网址");
        query.setTextColor(textMain);
        query.setHintTextColor(textMuted);
        panel.body.addView(query);
        final LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        panel.body.addView(results);
        Runnable refresh = () -> {
            results.removeAllViews();
            String key = query.getText().toString().trim().toLowerCase(Locale.ROOT);
            for (int i = 0; i < tabs.size(); i++) {
                final int index = i;
                Tab t = tabs.get(i);
                if (!(t.title + " " + t.url).toLowerCase(Locale.ROOT).contains(key)) continue;
                TextView result = new TextView(this);
                result.setText((t.title.isEmpty() ? "新标签页" : t.title) + "\n" + shortUrl(t.url));
                result.setTextColor(textMain);
                result.setPadding(dp(8), dp(12), dp(8), dp(12));
                result.setOnClickListener(v -> { panel.dialog.dismiss(); switchTab(index); });
                results.addView(result);
            }
            if (results.getChildCount() == 0) {
                TextView empty = new TextView(this);
                empty.setText("没有匹配的页面"); empty.setTextColor(textMuted); results.addView(empty);
            }
        };
        query.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { refresh.run(); }
            public void afterTextChanged(android.text.Editable s) {}
        });
        refresh.run();
        panel.show();
    }

    void rememberClosed(Tab t) {
        if (!isWebUrl(t.url)) return;
        if (closedTabs.size() >= MAX_TABS) closedTabs.removeLast();
        closedTabs.addFirst(t.url);
    }
    void reopenTab() {
        if (closedTabs.isEmpty()) { toast("没有最近关闭的标签页"); return; }
        if (newTab(closedTabs.peekFirst(), incognito) != null) closedTabs.removeFirst();
    }
    void duplicateTab() {
        Tab t = tab();
        if (t == null || !isWebUrl(t.url)) { toast("请先打开网页"); return; }
        newTab(t.url, incognito);
    }
    void confirmCloseOtherTabs() {
        if (tabs.size() <= 1) { toast("没有其他标签页"); return; }
        new AlertDialog.Builder(this).setTitle("关闭其他标签？").setNegativeButton("取消", null)
                .setPositiveButton("关闭", (d,w) -> {
                    Tab keep = tab();
                    for (Tab t : tabs) if (t != keep) { rememberClosed(t); destroyTab(t); }
                    tabs.clear(); tabs.add(keep); current = 0; updateTabCount();
                }).show();
    }
    void confirmCloseAllTabs() {
        if (tabs.isEmpty()) { toast("没有打开的标签页"); return; }
        new AlertDialog.Builder(this).setTitle("关闭全部标签并返回起始页？").setNegativeButton("取消", null)
                .setPositiveButton("关闭全部", (d,w) -> finish()).show();
    }
    void freezeBackgroundTabs() {
        if (incognito) { toast("无痕窗口不保存标签状态"); return; }
        int count = 0;
        Tab active = tab();
        for (Tab t : tabs) {
            if (t != active && t.web != null && isWebUrl(t.url)) {
                Bundle state = new Bundle();
                if (t.web.saveState(state) != null) t.frozen = state;
                destroyTab(t);
                count++;
            }
        }
        toast(count == 0 ? "没有可冻结的后台页面" : "已冻结 " + count + " 个后台页面");
    }

    // ------------------------------------------------------------ WebView

    void configureWeb(final WebView web, final Tab tab) {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(!tab.priv);
        s.setDatabaseEnabled(!tab.priv);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSaveFormData(!tab.priv);
        if (tab.priv && Build.VERSION.SDK_INT >= 26) {
            web.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        }
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(false);
        s.setTextZoom(100);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(tab.priv ? WebSettings.LOAD_NO_CACHE : WebSettings.LOAD_DEFAULT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            cm.setAcceptThirdPartyCookies(web, !tab.priv && BrowserMenus.prefs(this).getBoolean("third_party_cookies", false));
        }


        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                try {
                    if (request != null && request.getUrl() != null) {
                        String u = request.getUrl().toString();
                        if (SitePanel.filterAds(BrowserActivity.this, request.isForMainFrame() ? u : tab.url)
                                && AdBlocker.blocked(BrowserActivity.this, u)) {
                            return new WebResourceResponse("text/plain", "utf-8",
                                    new ByteArrayInputStream(new byte[0]));
                        }
                    }
                } catch (Exception ignored) {
                }
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request == null || request.getUrl() == null) return true;
                String url = request.getUrl().toString();
                if (!isWebUrl(url)) return !request.isForMainFrame() || !request.hasGesture() || handOff(url);
                if (request.isForMainFrame()) {
                    SitePanel.apply(BrowserActivity.this, view, url, tab.desktop);
                }
                return false;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (!isWebUrl(url)) return true;
                SitePanel.apply(BrowserActivity.this, view, url, tab.desktop);
                return false;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                if (tab.web != view) return;
                tab.url = url == null ? "" : url;
                tab.title = "";
                if (isWebUrl(url)) {
                    SitePanel.apply(BrowserActivity.this, view, url, tab.desktop);
                }
                if (view != currentWeb()) return;
                loading.begin();
                showAddress(tab.url);
                updateBack();
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                if (tab.web != view || !isWebUrl(url)) return;
                tab.url = url;
                if (view == currentWeb()) showAddress(url);
                if (view == currentWeb()) updateBack();
                if (!tab.priv && !isReload) Store.addHistory(BrowserActivity.this, url, view.getTitle());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (tab.web != view || !TextUtils.equals(view.getUrl(), url)) return;
                tab.url = url == null ? "" : url;
                updateTitle(tab, view, view.getTitle());
                if (isWebUrl(url)) {
                    applyInjections(view, url);
                    if (tab.webDark) applyPageDark(view, true);
                }
                if (view != currentWeb()) return;
                loading.advance(100);
                showAddress(tab.url);
                updateBack();
            }

            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                if (view != currentWeb()) return;
                loading.advance(100);
                updateBack();
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (view != currentWeb()) return;
                loading.advance(newProgress);
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                updateTitle(tab, view, title);
            }
        });

        web.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimeType, long contentLength) {
                confirmDownload(url, userAgent, contentDisposition, mimeType, contentLength);
            }
        });
    }

    private void updateTitle(Tab tab, WebView view, String title) {
        if (tab.web != view || TextUtils.equals(tab.title, title)) return;
        tab.title = title == null ? "" : title;
        if (!tab.priv && isWebUrl(view.getUrl())) Store.updateHistoryTitle(this, view.getUrl(), title);
    }

    static boolean isWebUrl(String url) {
        if (url == null) return false;
        Uri uri = Uri.parse(url);
        return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                && !TextUtils.isEmpty(uri.getHost());
    }

    boolean handOff(String url) {
        if (url == null) return true;
        Uri target = Uri.parse(url);
        String scheme = target.getScheme();
        if (!"mailto".equalsIgnoreCase(scheme) && !"tel".equalsIgnoreCase(scheme)
                && !"geo".equalsIgnoreCase(scheme) && !"sms".equalsIgnoreCase(scheme)) return true;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, target));
        } catch (Exception ignored) {
        }
        return true;
    }

    void updateBack() {
        if (backBtn == null) return;
        WebView web = currentWeb();
        boolean back = web != null && web.canGoBack();
        String glyph = back ? "‹" : "✕";
        if (!TextUtils.equals(backBtn.getText(), glyph)) backBtn.setText(glyph);
        backBtn.setContentDescription(back ? "返回" : "关闭标签页");
    }

    void submit() {
        String raw = urlBar.getText().toString().trim();
        if (raw.isEmpty()) return;
        hideKeyboard();
        urlBar.clearFocus();
        loadUrl(resolveInput(raw));
    }

    String resolveInput(String raw) {
        String url = ScanRouter.resolveWebUrl(raw);
        if (url != null) {
            if (BrowserMenus.prefs(this).getBoolean("https_first", false) && url.startsWith("http://")
                    && !raw.contains("://") && !url.startsWith("http://localhost")) return "https://" + url.substring(7);
            return url;
        }
        return SearchProviders.searchUrl(this, raw, engine);
    }

    void hideKeyboard() {
        try {
            InputMethodManager ime = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (ime != null) ime.hideSoftInputFromWindow(urlBar.getWindowToken(), 0);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------ 菜单

    void showMore() {
        BrowserMenus.show(this);
    }

    void showQuickActions() {
        final boolean marked = !incognito && Store.isBookmarked(this, currentUrl());
        final String[] items = {
                marked ? "★ 取消收藏" : "☆ 收藏本页",
                "刷新", "前进", "复制链接", "在系统浏览器打开", "新标签页", "回到起始页"
        };
        new AlertDialog.Builder(this)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        WebView web = currentWeb();
                        switch (which) {
                            case 0:
                                if (!incognito) MenuPanel.toggleBookmark(BrowserActivity.this);
                                else toast("无痕窗口不保存收藏");
                                break;
                            case 1:
                                if (web != null) web.reload();
                                break;
                            case 2:
                                if (web != null && web.canGoForward()) web.goForward();
                                else toast("没有可前进的页面");
                                break;
                            case 3:
                                copyLink();
                                break;
                            case 4:
                                openInSystemBrowser();
                                break;
                            case 5:
                                openBlankTab();
                                break;
                            case 6:
                                finish();
                                break;
                            default:
                                break;
                        }
                    }
                })
                .show();
    }

    String currentUrl() {
        WebView web = currentWeb();
        return web == null ? null : web.getUrl();
    }

    String currentTitle() {
        Tab t = tab();
        return t == null ? "" : t.title;
    }

    void loadUrl(String url) {
        Tab t = tab();
        if (t != null && t.web != null && isWebUrl(url)) navigate(t, url);
    }

    void reloadCurrent() {
        WebView web = currentWeb();
        if (web != null) web.reload();
    }

    static final int REQ_SCAN = 1003;

    void startScan() {
        try {
            startActivityForResult(new Intent(this, ScanActivity.class), REQ_SCAN);
        } catch (Exception e) {
            toast("扫码不可用");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (scanRouter != null && scanRouter.onActivityResult(requestCode, resultCode, data)) return;
        if (requestCode != REQ_SCAN || resultCode != RESULT_OK || data == null) return;
        String text = data.getStringExtra(ScanActivity.EXTRA_TEXT);
        if (text != null && !text.trim().isEmpty()) {
            if (scanRouter == null) scanRouter = new ScanRouter(this, this::loadUrl);
            scanRouter.route(text);
        }
    }

    void clearCookies() {
        try {
            CookieManager cm = CookieManager.getInstance();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                cm.removeAllCookies(null);
                cm.flush();
            } else {
                cm.removeAllCookie();
            }
            toast("Cookie 已清除");
        } catch (Exception e) {
            toast("清除失败");
        }
    }

    void clearCache() {
        try {
            for (int i = 0; i < tabs.size(); i++) {
                if (tabs.get(i).web != null) tabs.get(i).web.clearCache(true);
            }
            WebStorage.getInstance().deleteAllData();
            toast("网页缓存已清除");
        } catch (Exception e) {
            toast("清除失败");
        }
    }

    void clearFormData() {
        try {
            for (int i = 0; i < tabs.size(); i++) {
                if (tabs.get(i).web != null) {
                    tabs.get(i).web.clearFormData();
                    tabs.get(i).web.clearHistory();
                }
            }
            toast("表单记录已清除");
        } catch (Exception e) {
            toast("清除失败");
        }
    }

    /** 页面加载完成后注入：广告隐藏样式、用户脚本、密码自动填充。 */
    void applyInjections(WebView web, String url) {
        if (web == null) return;
        try {
            if (Prefs.adsOn(this) && SitePanel.filterAds(this, url)) web.evaluateJavascript(AdBlocker.CSS, null);
        } catch (Exception ignored) {
        }
        try {
            if (!incognito && Prefs.scriptsOn(this)) {
                List<Store.Item> scripts = Store.scripts(this);
                for (int i = 0; i < scripts.size(); i++) {
                    String code = scripts.get(i).url;
                    if (code != null && !code.trim().isEmpty()) web.evaluateJavascript(code, null);
                }
            }
        } catch (Exception ignored) {
        }
        try {
            if (!incognito && Prefs.autofillOn(this) && url != null && url.startsWith("https://")) {
                String host = hostOf(url);
                if (!host.isEmpty()) {
                    List<Store.Item> creds = Store.passwords(this);
                    for (int i = 0; i < creds.size(); i++) {
                        Store.Item c = creds.get(i);
                        if (c.name == null || c.name.isEmpty()) continue;
                        if (!(host.equals(c.name) || host.endsWith("." + c.name))) continue;
                        web.evaluateJavascript(autofillJs(c.user, c.pass), null);
                        break;
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    String hostOf(String url) {
        try {
            String u = url;
            int scheme = u.indexOf("://");
            if (scheme >= 0) u = u.substring(scheme + 3);
            int slash = u.indexOf('/');
            if (slash >= 0) u = u.substring(0, slash);
            int at = u.indexOf('@');
            if (at >= 0) u = u.substring(at + 1);
            int colon = u.lastIndexOf(':');
            if (colon > 0) u = u.substring(0, colon);
            return u.toLowerCase(Locale.US);
        } catch (Exception e) {
            return "";
        }
    }

    String autofillJs(String user, String pass) {
        String u = org.json.JSONObject.quote(user == null ? "" : user);
        String p = org.json.JSONObject.quote(pass == null ? "" : pass);
        return "(function(u,p){try{"
                + "var pw=document.querySelector('input[type=password]');"
                + "if(!pw)return;"
                + "var all=document.querySelectorAll('input');"
                + "var ui=null;"
                + "for(var i=0;i<all.length;i++){var e=all[i];"
                + "if(e.type!=='password'&&(e.type==='text'||e.type==='email'||e.type==='tel')){"
                + "ui=e;if(all[i+1]===pw)break;}}"
                + "function fire(el){el.dispatchEvent(new Event('input',{bubbles:true}));"
                + "el.dispatchEvent(new Event('change',{bubbles:true}));}"
                + "if(ui){ui.value=u;fire(ui);}pw.value=p;fire(pw);"
                + "}catch(err){}})(" + u + "," + p + ");";
    }

    void copyLink() {
        String url = currentWeb() == null ? null : currentWeb().getUrl();
        if (url == null) return;
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("url", url));
                toast("链接已复制");
            }
        } catch (Exception ignored) {
        }
    }

    void openInSystemBrowser() {
        String url = currentWeb() == null ? null : currentWeb().getUrl();
        if (url == null) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            toast("没有可用的浏览器");
        }
    }

    void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------ 无痕

    void openIncognito() {
        if (incognito) {
            finish();
        } else {
            launchPrivate(this);
        }
    }

    static void launchPrivate(Activity activity) {
        if (Build.VERSION.SDK_INT < 28) {
            Toast.makeText(activity, "独立无痕窗口需要 Android 9 或以上", Toast.LENGTH_LONG).show();
            return;
        }
        activity.startActivity(new Intent(activity, PrivateBrowserActivity.class));
    }

    // ------------------------------------------------------------ 多页面

    void showTabs() {
        BrowserMenus.Sheet panel = new BrowserMenus.Sheet(this, "标签页 · " + tabs.size(), null);
        panel.action("＋ 新建标签页", null, this::openBlankTab);
        if (!closedTabs.isEmpty()) panel.action("重新打开刚关闭的标签页", null, this::reopenTab);
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        panel.body.addView(container);
        for (Tab t : tabs) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(5), dp(4), dp(5));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView title = new TextView(this);
            title.setText(TextUtils.isEmpty(t.title) ? (isWebUrl(t.url) ? shortUrl(t.url) : "新标签页") : t.title);
            title.setTextSize(14);
            TextView sub = new TextView(this);
            sub.setTextSize(11);
            sub.setTextColor(textMuted);
            for (TextView line : new TextView[]{title, sub}) {
                line.setSingleLine(true);
                line.setEllipsize(TextUtils.TruncateAt.END);
                texts.addView(line);
            }
            row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Runnable bind = () -> {
                boolean active = t == tab();
                row.setSelected(active);
                row.setBackground(pill(active ? (dark ? 0xFF263D4C : 0xFFE5F1FF) : field, 12));
                title.setTextColor(active ? accent : textMain);
                sub.setText((active ? "当前 · " : t.frozen != null ? "已冻结 · " : t.web == null ? "待加载 · " : "") + shortUrl(t.url));
            };
            row.setTag(bind);
            bind.run();
            TextView close = iconButton("×", 20);
            close.setContentDescription("关闭 " + title.getText());
            close.setOnClickListener(v -> {
                int index = tabs.indexOf(t);
                if (index < 0) return;
                boolean active = t == tab();
                closeTab(index);
                if (tabs.isEmpty()) { panel.dialog.dismiss(); return; }
                container.removeView(row);
                panel.heading.setText("标签页 · " + tabs.size());
                if (active) ((Runnable) container.getChildAt(current).getTag()).run();
            });
            row.addView(close, new LinearLayout.LayoutParams(dp(44), dp(44)));
            row.setOnClickListener(v -> { panel.dialog.dismiss(); switchTab(tabs.indexOf(t)); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(6);
            container.addView(row, lp);
        }
        panel.show();
    }

    void dismissDialog() {
        if (overlay != null) {
            try {
                overlay.dismiss();
            } catch (Exception ignored) {
            }
            overlay = null;
        }
    }

    String shortUrl(String url) {
        if (url == null) return "";
        String u = url;
        if (u.startsWith("https://")) u = u.substring(8);
        else if (u.startsWith("http://")) u = u.substring(7);
        if (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u.length() > 60 ? u.substring(0, 60) + "…" : u;
    }

    // ------------------------------------------------------------ 历史

    void showHistory() {
        if (incognito) toast("无痕窗口不读取普通历史");
        else HistoryPanel.show(this);
    }

    // ------------------------------------------------------------ 下载

    private static final class PendingDownload {
        final String url, agent, name, mime;
        final long length;
        PendingDownload(String url, String agent, String name, String mime, long length) {
            this.url = url; this.agent = agent; this.name = name; this.mime = mime; this.length = length;
        }
    }

    void confirmDownload(String url, String userAgent, String disposition, String mime, long size) {
        if (incognito) {
            toast("无痕窗口不保存下载，请在普通窗口下载");
            return;
        }
        if (!isWebUrl(url)) {
            toast("系统下载支持 HTTP 或 HTTPS 文件链接");
            return;
        }
        String name = android.webkit.URLUtil.guessFileName(url, disposition, mime)
                .replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|]", "_").trim();
        if (name.length() > 100) name = name.substring(0, 80) + "-" + name.substring(name.length() - 16);
        if (name.isEmpty() || name.startsWith(".")) name = "Nexus-" + System.currentTimeMillis() + name;
        final PendingDownload task = new PendingDownload(url, userAgent, name, mime, size);
        new AlertDialog.Builder(this).setTitle("下载文件")
                .setMessage(name + "\n将保存到系统下载目录")
                .setNegativeButton("取消", null)
                .setPositiveButton("下载", (d, which) -> {
                    if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT <= 28
                            && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                        pendingDownload = task;
                        requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_DOWNLOAD_STORAGE);
                    } else enqueueDownload(task);
                }).show();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_DOWNLOAD_STORAGE) return;
        PendingDownload task = pendingDownload;
        pendingDownload = null;
        if (task == null) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) enqueueDownload(task);
        else toast("未授予文件权限，下载未开始");
    }

    private void enqueueDownload(PendingDownload task) {
        if (incognito) return;
        try {
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm == null) { toast("系统下载服务不可用"); return; }
            String name = uniqueDownloadName(task.name);
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(task.url));
            if (!TextUtils.isEmpty(task.mime)) req.setMimeType(task.mime);
            if (!TextUtils.isEmpty(task.agent)) req.addRequestHeader("User-Agent", task.agent);
            req.setTitle(name).setDescription("Nexus · 下载")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            Store.Item item = new Store.Item();
            item.id = dm.enqueue(req);
            item.url = task.url;
            item.name = name;
            item.mime = task.mime;
            item.size = task.length;
            Store.addDownload(this, item);
            toast("已加入下载：" + name);
        } catch (RuntimeException e) {
            toast("下载未开始：请检查存储空间和系统下载服务");
        }
    }

    private String uniqueDownloadName(String original) {
        java.util.HashSet<String> used = new java.util.HashSet<>();
        for (Store.Item item : Store.downloads(this)) used.add(item.name);
        java.io.File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        String candidate = original;
        int dot = original.lastIndexOf('.');
        String stem = dot > 0 ? original.substring(0, dot) : original;
        String ext = dot > 0 ? original.substring(dot) : "";
        for (int suffix = 2; used.contains(candidate) || new java.io.File(dir, candidate).exists(); suffix++) {
            candidate = stem + " (" + suffix + ")" + ext;
        }
        return candidate;
    }

    void showDownloads() {
        if (incognito) toast("无痕窗口不读取普通下载记录");
        else DownloadPanel.show(this);
    }

    // ------------------------------------------------------------ 生命周期

    @Override
    public void onBackPressed() {
        if (overlay != null) {
            dismissDialog();
            return;
        }
        WebView web = currentWeb();
        if (web != null && web.canGoBack()) {
            web.goBack();
            return;
        }
        if (tabs.size() > 1) {
            closeTab(current);
            return;
        }
        super.onBackPressed();
    }

    @Override public void finish() {
        super.finish();
        if (!incognito && !isHome()) overridePendingTransition(android.R.anim.fade_in, R.anim.browser_out);
    }

    @Override
    protected void onDestroy() {
        dismissDialog();
        if (incognito && isFinishing() && !tabs.isEmpty()) {
            WebView web = currentWeb();
            if (web != null) web.clearCache(true);
            CookieManager.getInstance().removeAllCookies(null);
            WebStorage.getInstance().deleteAllData();
        }
        for (int i = 0; i < tabs.size(); i++) {
            destroyTab(tabs.get(i));
        }
        tabs.clear();
        super.onDestroy();
    }
}
