package com.nexus.start;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;



public class MainActivity extends Activity {

    private static final int COLOR_LIGHT = 0xFFFFFFFF;
    private static final int NAV_LIGHT = 0xFFF5F5F7;
    private static final int COLOR_DARK = 0xFF2A2A2E;
    private static final String ENTRY = "file:///android_asset/index.html";
    private static final int REQ_SCAN = 1001;

    private WebView webView;
    private boolean dark = false;
    private ScanRouter scanRouter;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        dark = Prefs.isDark(this);
        webView = new WebView(this);
        webView.setBackgroundColor(dark ? COLOR_DARK : COLOR_LIGHT);
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setAllowContentAccess(false);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setTextZoom(100);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        }


        webView.addJavascriptInterface(new Bridge(this), "NexusBridge");
        webView.setWebViewClient(new NexusClient(this));
        webView.setWebChromeClient(new WebChromeClient());
        webView.setLongClickable(false);
        webView.setHapticFeedbackEnabled(false);
        webView.setOnLongClickListener(new BlockLongClick());

        scanRouter = new ScanRouter(this);
        applyBars(dark);
        webView.loadUrl(ENTRY);
    }

    void openBrowserPanel(String panel) {
        if (!"menu".equals(panel) && !"history".equals(panel) && !"clear_history".equals(panel)) return;
        if ("clear_history".equals(panel)) {
            new android.app.AlertDialog.Builder(this).setTitle("清空浏览历史？")
                    .setMessage("只删除浏览记录，保留书签、下载和快捷卡片。")
                    .setNegativeButton("取消", null).setPositiveButton("清空", (d,w) -> {
                        Store.clearHistory(this);
                        Toast.makeText(this, "浏览历史已清空", Toast.LENGTH_SHORT).show();
                    }).show();
            return;
        }
        startActivity(new Intent(this, BrowserActivity.class).putExtra(BrowserActivity.EXTRA_PANEL, panel));
        overridePendingTransition(R.anim.browser_in, android.R.anim.fade_out);
    }

    /** 站内链接在应用内置浏览器里打开，不再跳到系统浏览器。 */
    void openInBrowser(String url, String engine) {
        if (url == null) return;
        String target = url.trim();
        if (target.isEmpty()) return;
        if (!BrowserActivity.isWebUrl(target)) return;
        try {
            Intent intent = new Intent(this, BrowserActivity.class);
            intent.putExtra(BrowserActivity.EXTRA_URL, target);
            if (engine != null) intent.putExtra(BrowserActivity.EXTRA_ENGINE, engine);
            startActivity(intent);
            overridePendingTransition(R.anim.browser_in, android.R.anim.fade_out);
        } catch (Exception e) {
            Toast.makeText(this, "打开失败", Toast.LENGTH_SHORT).show();
        }
    }

    void startScan() {
        try {
            startActivityForResult(new Intent(this, ScanActivity.class), REQ_SCAN);
        } catch (Exception e) {
            Toast.makeText(this, "扫码不可用", Toast.LENGTH_SHORT).show();
        }
    }

    /** 扫码结果里 WiFi/名片/系统协议这类内容，按类型交给原生处理。 */
    void handleScan(String text) {
        if (scanRouter == null) scanRouter = new ScanRouter(this);
        scanRouter.route(text);
    }

    void applyBars(boolean isDark) {
        dark = isDark;
        Prefs.setDark(this, isDark);
        int color = isDark ? COLOR_DARK : COLOR_LIGHT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().setStatusBarColor(color);
            getWindow().setNavigationBarColor(isDark ? 0xFF1A1A1C : NAV_LIGHT);
            if (Build.VERSION.SDK_INT >= 29) getWindow().setStatusBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            int flags = getWindow().getDecorView().getSystemUiVisibility();
            if (isDark) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            } else {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (isDark) {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                } else {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
            }
            getWindow().getDecorView().setSystemUiVisibility(flags);
        }
        if (webView != null) webView.setBackgroundColor(color);
    }

    boolean isDark() {
        return dark;
    }

    @Override
    public void onBackPressed() {
        if (webView == null) {
            super.onBackPressed();
            return;
        }
        webView.evaluateJavascript("(window.__nexusBack ? window.__nexusBack() : '0')", new BackCallback(this));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (scanRouter != null && scanRouter.onActivityResult(requestCode, resultCode, data)) return;
        if (requestCode == REQ_SCAN && resultCode == RESULT_OK && data != null) {
            handleScan(data.getStringExtra(ScanActivity.EXTRA_TEXT));
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    /** 返回键回调：网页处理了导航就留在应用内，否则退出。 */
    static final class BackCallback implements ValueCallback {
        private final MainActivity activity;

        BackCallback(MainActivity activity) {
            this.activity = activity;
        }

        @Override
        public void onReceiveValue(Object value) {
            String result = value == null ? "0" : String.valueOf(value).replace("\"", "").trim();
            if (!"1".equals(result) && !activity.isFinishing()) {
                activity.finish();
            }
        }
    }

    static final class BlockLongClick implements View.OnLongClickListener {
        @Override
        public boolean onLongClick(View v) {
            return true;
        }
    }

    static final class NexusClient extends WebViewClient {
        private final MainActivity activity;

        NexusClient(MainActivity activity) {
            this.activity = activity;
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            if (BrowserActivity.isWebUrl(url)) activity.openInBrowser(url, null);
            return !ENTRY.equals(url);
        }

        @Override public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request) {
            if (request == null || !request.isForMainFrame()) return true;
            return shouldOverrideUrlLoading(view, request.getUrl().toString());
        }
    }

    /** 暴露给页面的原生能力（JS 里通过 window.NexusBridge 调用）。 */
    static final class Bridge {
        private final MainActivity activity;

        Bridge(MainActivity activity) {
            this.activity = activity;
        }

        /** 在应用内置浏览器里打开（页面主入口）。 */
        @JavascriptInterface
        public void openInBrowser(final String url, final String engine) {
            activity.runOnUiThread(new OpenTask(activity, url, engine));
        }

        /** 兼容旧页面缓存：同名行为也走内置浏览器。 */
        @JavascriptInterface
        public void openExternal(final String url) {
            activity.runOnUiThread(new OpenTask(activity, url, null));
        }

        @JavascriptInterface
        public void setDark(final boolean isDark) {
            activity.runOnUiThread(new ThemeTask(activity, isDark));
        }

        @JavascriptInterface
        public void setEngine(final String engine) {
            Prefs.setEngine(activity, engine);
        }

        @JavascriptInterface
        public void handleScan(final String text) {
            activity.runOnUiThread(new HandleScanTask(activity, text));
        }

        @JavascriptInterface
        public void openBrowserPanel(String panel) {
            activity.runOnUiThread(() -> activity.openBrowserPanel(panel));
        }

        @JavascriptInterface
        public void migrateHistory(String json) {
            activity.runOnUiThread(() -> Store.migrateHomeHistory(activity, json));
        }

        @JavascriptInterface
        public void scan() {
            activity.runOnUiThread(new ScanTask(activity));
        }
    }

    static final class OpenTask implements Runnable {
        private final MainActivity activity;
        private final String url;
        private final String engine;

        OpenTask(MainActivity activity, String url, String engine) {
            this.activity = activity;
            this.url = url;
            this.engine = engine;
        }

        @Override
        public void run() {
            activity.openInBrowser(url, engine);
        }
    }

    static final class ScanTask implements Runnable {
        private final MainActivity activity;

        ScanTask(MainActivity activity) {
            this.activity = activity;
        }

        @Override
        public void run() {
            activity.startScan();
        }
    }

    static final class HandleScanTask implements Runnable {
        private final MainActivity activity;
        private final String text;

        HandleScanTask(MainActivity activity, String text) {
            this.activity = activity;
            this.text = text;
        }

        @Override
        public void run() {
            activity.handleScan(text);
        }
    }

    static final class ThemeTask implements Runnable {
        private final MainActivity activity;
        private final boolean isDark;

        ThemeTask(MainActivity activity, boolean isDark) {
            this.activity = activity;
            this.isDark = isDark;
        }

        @Override
        public void run() {
            if (activity.isDark() != isDark) activity.applyBars(isDark);
        }
    }
}
