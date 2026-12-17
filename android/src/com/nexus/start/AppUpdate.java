package com.nexus.start;

import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.text.format.Formatter;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** DownloadManager owns the transfer. UI and installer intents only run on the foreground home. */
final class AppUpdate {
    private static final long INTERVAL = 12 * 60 * 60 * 1000L;
    private static final Executor IO = Executors.newSingleThreadExecutor();
    private final MainActivity home;
    private final SharedPreferences prefs;
    private final DownloadManager downloads;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable automatic = () -> check(false);
    private final File apk;
    private boolean active, busy, manual, waitingPermission, installerOpened;
    private UpdateRelease pending;
    private boolean ready;
    private long downloadId;

    AppUpdate(MainActivity home) {
        this.home = home;
        prefs = home.getSharedPreferences("nexus.updates", Context.MODE_PRIVATE);
        downloads = (DownloadManager) home.getSystemService(Context.DOWNLOAD_SERVICE);
        apk = new File(home.getCacheDir(), "Nexus.apk");
        downloadId = prefs.getLong("id", -1);
    }

    void resume() {
        active = true;
        if (waitingPermission) {
            waitingPermission = false;
            if (allowed()) check(true);
            else home.toast("已保留安装包，可在首页设置中继续更新");
        } else if (!installerOpened) {
            schedule(downloadId == -1 ? 2500 : 500);
        }
    }

    void pause() {
        active = false;
        ui.removeCallbacks(automatic);
    }

    private void schedule(long delay) {
        ui.removeCallbacks(automatic);
        if (active) ui.postDelayed(automatic, delay);
    }

    void check(boolean requested) {
        if (!active || home.isFinishing()) return;
        if (requested) {
            manual = true;
            installerOpened = false;
            home.toast(downloadId == -1 ? "正在检查更新…" : "正在检查下载进度…");
        }
        if (busy) return;
        ui.removeCallbacks(automatic);
        if (downloadId != -1) {
            if (ready && apk.isFile()) promptInstall(downloadId);
            else inspect(downloadId);
            return;
        }
        if (pending != null) {
            offer(pending);
            return;
        }
        long elapsed = System.currentTimeMillis() - prefs.getLong("checked", 0);
        if (!manual && elapsed >= 0 && elapsed < INTERVAL) {
            schedule(INTERVAL - elapsed);
            return;
        }
        busy = true;
        IO.execute(() -> {
            try {
                UpdateRelease latest = UpdateRelease.fetch();
                boolean newer = latest.newerThan(installed().versionName);
                ui.post(() -> {
                    busy = false;
                    if (!newer || (!manual && latest.version.equals(prefs.getString("skip", "")))) {
                        checked();
                        if (manual && active) home.toast("已是最新版本");
                        manual = false;
                    } else {
                        pending = latest;
                        offer(latest);
                    }
                });
            } catch (Exception e) {
                ui.post(() -> {
                    busy = false;
                    if (manual && active) home.toast("无法检查更新，请稍后重试");
                    manual = false;
                    schedule(30 * 60 * 1000L);
                });
            }
        });
    }

    private void checked() {
        prefs.edit().putLong("checked", System.currentTimeMillis()).apply();
        schedule(INTERVAL);
    }

    private void offer(UpdateRelease release) {
        if (!active) return;
        schedule(30000);
        home.whenHomeIdle(() -> {
            if (!active || pending != release) return;
            pending = null;
            manual = false;
            checked();
            String size = Formatter.formatShortFileSize(home, release.size);
            new AlertDialog.Builder(home).setTitle("发现新版本 Nexus " + release.version)
                    .setMessage("安装包 " + size + " · 来自 GitHub\n\n" + release.notes
                            + "\n\n下载完成后由系统确认安装。")
                    .setNegativeButton("稍后", null)
                    .setNeutralButton("跳过此版", (d,w) -> prefs.edit().putString("skip", release.version).apply())
                    .setPositiveButton("下载并安装", (d,w) -> download(release)).show();
        });
    }

    private void download(UpdateRelease release) {
        if (busy || downloadId != -1) return;
        busy = true;
        IO.execute(() -> {
            try {
                DownloadManager.Request request = new DownloadManager.Request(Uri.parse(release.url))
                        .setTitle("Nexus " + release.version)
                        .setDescription("下载完成后回到 Nexus 首页确认安装")
                        .setMimeType(UpdateProvider.MIME)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                        .setDestinationInExternalFilesDir(home, Environment.DIRECTORY_DOWNLOADS,
                                "Nexus-" + release.version + "-" + System.currentTimeMillis() + ".apk");
                long id = downloads.enqueue(request);
                prefs.edit().putLong("id", id).putLong("size", release.size)
                        .putString("digest", release.digest).putString("version", release.version).apply();
                ui.post(() -> {
                    downloadId = id;
                    busy = false;
                    if (active) home.toast("正在后台下载，完成后回到首页确认安装");
                    schedule(1400);
                });
            } catch (Exception e) {
                ui.post(() -> failed("无法启动下载，请检查系统下载服务"));
            }
        });
    }

    private void inspect(long id) {
        busy = true;
        IO.execute(() -> {
            try {
                UpdateRelease release = new UpdateRelease(prefs.getString("version", ""),
                        prefs.getString("digest", ""), prefs.getLong("size", 0), "");
                PackageInfo current = installed();
                if (!release.newerThan(current.versionName)) {
                    discard(id, null);
                    return;
                }
                try (Cursor c = downloads.query(new DownloadManager.Query().setFilterById(id))) {
                    if (c == null || !c.moveToFirst()) throw new IOException();
                    int state = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                    if (state == DownloadManager.STATUS_FAILED) throw new IOException();
                    if (state != DownloadManager.STATUS_SUCCESSFUL) {
                        long bytes = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                        ui.post(() -> {
                            busy = false;
                            if (manual && active) home.toast("下载进度 " + bytes * 100 / release.size + "%");
                            manual = false;
                            schedule(state == DownloadManager.STATUS_PAUSED ? 15000 : 1800);
                        });
                        return;
                    }
                }
                verify(id, release, current);
                ui.post(() -> {
                    busy = false;
                    manual = false;
                    ready = true;
                    promptInstall(id);
                });
            } catch (Exception e) {
                discard(id, "下载失败或安装包校验未通过，请重新检查更新");
            }
        });
    }

    private void promptInstall(long id) {
        if (!active || installerOpened) return;
        schedule(10000);
        home.whenHomeIdle(() -> {
            if (active && id == downloadId && !installerOpened && !busy) install();
        });
    }

    private void discard(long id, String error) {
        try { downloads.remove(id); } catch (RuntimeException ignored) {}
        apk.delete();
        prefs.edit().remove("id").remove("version").remove("size").remove("digest").apply();
        ui.post(() -> {
            ready = false;
            downloadId = -1;
            if (error == null && manual) {
                busy = false;
                check(true);
            } else failed(error);
        });
    }

    private void failed(String error) {
        busy = manual = false;
        if (active && error != null) home.toast(error);
        schedule(error == null ? 1000 : 30 * 60 * 1000L);
    }

    private PackageInfo installed() throws PackageManager.NameNotFoundException {
        return home.getPackageManager().getPackageInfo(home.getPackageName(), PackageManager.GET_SIGNATURES);
    }

    private void verify(long id, UpdateRelease release, PackageInfo current) throws Exception {
        File tmp = new File(home.getCacheDir(), "Nexus-check.apk");
        try {
            try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(downloads.openDownloadedFile(id));
                 FileOutputStream out = new FileOutputStream(tmp)) {
                release.copyVerified(in, out);
            }
            PackageInfo next = home.getPackageManager().getPackageArchiveInfo(tmp.getPath(), PackageManager.GET_SIGNATURES);
            if (next == null || !current.packageName.equals(next.packageName)
                    || !release.version.equals(next.versionName) || next.versionCode <= current.versionCode
                    || current.signatures == null || current.signatures.length == 0
                    || !Arrays.equals(current.signatures, next.signatures)
                    || !tmp.renameTo(apk)) throw new IOException("Invalid upgrade");
        } finally {
            tmp.delete();
        }
    }

    private boolean allowed() {
        return Build.VERSION.SDK_INT < 26 || home.getPackageManager().canRequestPackageInstalls();
    }

    private void install() {
        ui.removeCallbacks(automatic);
        manual = false;
        installerOpened = true;
        if (!allowed()) {
            new AlertDialog.Builder(home).setTitle("允许 Nexus 安装更新")
                    .setMessage("请在系统设置中允许来自 Nexus 的安装请求，返回后继续。")
                    .setNegativeButton("稍后", null)
                    .setPositiveButton("去设置", (d,w) -> {
                        try {
                            waitingPermission = true;
                            home.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + home.getPackageName())));
                        } catch (RuntimeException e) {
                            waitingPermission = false;
                            home.toast("请在系统设置中允许 Nexus 安装应用");
                        }
                    }).show();
            return;
        }
        try {
            home.startActivity(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(UpdateProvider.URI, UpdateProvider.MIME)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (RuntimeException e) {
            home.toast("无法打开系统安装程序，请在首页设置中重试");
        }
    }
}
