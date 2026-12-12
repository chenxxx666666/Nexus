package com.nexus.start;

import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.webkit.WebView;

import java.io.File;

/** Separate WebView process and directory; never opens the normal WebView profile. */
public final class PrivateBrowserActivity extends BrowserActivity {
    private static final String PROFILE = "nexus_private";
    private static boolean initialized;
    private static int generation;

    @Override protected boolean prepareProfile() {
        generation++;
        if (Build.VERSION.SDK_INT < 28) return false;
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        if (!initialized) {
            // A new process is the only place to remove the previous private WebView profile.
            File previous = new File(getApplicationInfo().dataDir, "app_webview_" + PROFILE);
            if (!deleteTree(previous)) {
                toast("隐私窗口初始化失败");
                return false;
            }
            WebView.setDataDirectorySuffix(PROFILE);
            initialized = true;
        }
        return true;
    }

    @Override protected boolean isPrivateWindow() { return true; }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (isFinishing() && initialized) {
            final int closing = generation;
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (generation == closing) Process.killProcess(Process.myPid());
            }, 400);
        }
    }

    private static boolean deleteTree(File path) {
        if (!path.exists()) return true;
        if (path.isDirectory()) {
            File[] files = path.listFiles();
            if (files == null) return false;
            for (File child : files) if (!deleteTree(child)) return false;
        }
        return path.delete() || !path.exists();
    }
}
