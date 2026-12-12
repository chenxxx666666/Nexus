package com.nexus.start;

import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.util.LongSparseArray;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.MimeTypeMap;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** DownloadManager owns the tasks and files; Store owns only the Nexus list. */
final class DownloadPanel {
    private static final int MISSING = -1;
    private static final int UNAVAILABLE = -2;
    private static final int LOADING = -3;
    private static final long REFRESH_MS = 1000L;

    private final BrowserActivity a;
    private final AlertDialog dialog;
    private final DownloadManager manager;
    private final LinearLayout list;
    private final TextView empty;
    private final List<Row> rows = new ArrayList<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private final SimpleDateFormat date = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA);
    private final Runnable poll = this::refresh;
    private AlertDialog prompt;
    private volatile boolean closed;
    private boolean reading;
    private int revision;

    static void show(BrowserActivity activity) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        activity.dismissDialog();
        new DownloadPanel(activity).show();
    }

    private DownloadPanel(BrowserActivity activity) {
        a = activity;
        manager = (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8));

        empty = text(13, a.textMuted);
        empty.setText("还没有下载任务\n网页里的文件会出现在这里");
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, a.dp(24), 0, a.dp(24));
        list.addView(empty, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        for (Store.Item item : Store.downloads(a)) {
            Row row = new Row(item);
            rows.add(row);
            list.addView(row.view);
        }
        ScrollView scroll = new ScrollView(a) {
            @Override
            protected void onWindowVisibilityChanged(int visibility) {
                super.onWindowVisibilityChanged(visibility);
                main.removeCallbacks(poll);
                if (visibility == View.VISIBLE && !closed) main.post(poll);
            }
        };
        scroll.setBackgroundColor(a.page);
        scroll.addView(list);
        scroll.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) { }

            @Override
            public void onViewDetachedFromWindow(View v) {
                stop();
            }
        });
        dialog = builder()
                .setTitle("下载中心")
                .setView(scroll)
                .setNeutralButton("清理记录", null)
                .setNegativeButton("关闭", null)
                .create();
        dialog.setOnDismissListener(d -> stop());
    }

    private AlertDialog.Builder builder() {
        return new AlertDialog.Builder(a, a.dark ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert);
    }

    private void show() {
        if (dialog.getWindow() != null) dialog.getWindow().setWindowAnimations(R.style.NexusPanelMotion);
        dialog.show();
        a.overlay = dialog;
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> clearRecords());
        updateCount();
        refreshSoon();
    }

    private boolean isOpen() {
        return !closed && a.overlay == dialog && dialog.isShowing()
                && !a.isFinishing() && !a.isDestroyed();
    }

    private boolean isVisible() {
        return isOpen() && list.getWindowVisibility() == View.VISIBLE;
    }

    private void stop() {
        if (closed) return;
        closed = true;
        main.removeCallbacksAndMessages(null);
        reader.shutdownNow();
        if (prompt != null) prompt.dismiss();
        if (a.overlay == dialog) a.overlay = null;
    }

    private void refreshSoon() {
        main.removeCallbacks(poll);
        if (isVisible()) main.post(poll);
    }

    private void refresh() {
        if (!isVisible() || reading || rows.isEmpty()) return;
        final long[] ids = ids();
        final int requestedRevision = revision;
        reading = true;
        reader.execute(() -> {
            final LongSparseArray<State> states = query(ids);
            if (closed) return;
            main.post(() -> {
                reading = false;
                if (!isVisible()) return;
                if (requestedRevision != revision) {
                    refreshSoon();
                    return;
                }
                boolean active = false;
                for (Row row : rows) {
                    State state = stateOf(states, row.item.id);
                    active |= state.active();
                    row.render(state);
                }
                main.removeCallbacks(poll);
                main.postDelayed(poll, active ? REFRESH_MS : 5 * REFRESH_MS);
            });
        });
    }

    private long[] ids() {
        long[] ids = new long[rows.size()];
        for (int i = 0; i < rows.size(); i++) ids[i] = rows.get(i).item.id;
        return ids;
    }

    // A null result is a provider error, not evidence that a record vanished.
    private LongSparseArray<State> query(long[] ids) {
        if (manager == null) return null;
        LongSparseArray<State> states = new LongSparseArray<>(ids.length);
        if (ids.length == 0) return states;
        try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(ids))) {
            if (cursor == null) return null;
            int id = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID);
            int status = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS);
            int reason = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON);
            int done = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
            int total = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
            int type = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_MEDIA_TYPE);
            while (cursor.moveToNext()) {
                states.put(cursor.getLong(id), new State(cursor.getInt(status), cursor.getInt(reason),
                        cursor.getLong(done), cursor.getLong(total), cursor.getString(type)));
            }
            return states;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static State stateOf(LongSparseArray<State> states, long id) {
        if (states == null) return State.ERROR;
        State state = states.get(id);
        return state == null ? State.GONE : state;
    }

    private State current(Row row) {
        State state = stateOf(query(new long[] { row.item.id }), row.item.id);
        revision++;
        row.render(state);
        refreshSoon();
        return state;
    }

    private void open(Row row) {
        if (!isOpen()) return;
        State state = current(row);
        if (state.status != DownloadManager.STATUS_SUCCESSFUL) {
            a.toast(statusText(state, row.item.size));
            return;
        }
        try {
            Uri uri = manager.getUriForDownloadedFile(row.item.id);
            if (uri == null) {
                a.toast("文件已被移动或删除");
                return;
            }
            // Check availability independently of whether a viewer is installed.
            try (ParcelFileDescriptor fd = manager.openDownloadedFile(row.item.id)) {
                if (fd == null) {
                    a.toast("文件已被移动或删除");
                    return;
                }
            }
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, mimeType(row.item, state.mime));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(intent);
            dialog.dismiss();
        } catch (ActivityNotFoundException e) {
            a.toast("未安装适合打开此类文件的应用");
        } catch (FileNotFoundException e) {
            a.toast("文件已被移动或删除");
        } catch (SecurityException e) {
            a.toast("应用没有权限读取此文件");
        } catch (IOException | RuntimeException e) {
            a.toast("读取下载文件失败");
        }
    }

    private static String mimeType(Store.Item item, String reported) {
        String mime = Intent.normalizeMimeType(reported);
        if (specificMime(mime)) return mime;
        mime = Intent.normalizeMimeType(item.mime);
        if (specificMime(mime)) return mime;
        int dot = item.name == null ? -1 : item.name.lastIndexOf('.');
        if (dot >= 0) {
            mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                    item.name.substring(dot + 1).toLowerCase(Locale.ROOT));
            if (specificMime(mime)) return mime;
        }
        return "*/*";
    }

    private static boolean specificMime(String mime) {
        return !TextUtils.isEmpty(mime) && mime.indexOf('/') > 0 && mime.indexOf('*') < 0
                && !"application/octet-stream".equals(mime);
    }

    private void manage(Row row) {
        if (!isOpen()) return;
        State state = current(row);
        if (state.status == DownloadManager.STATUS_SUCCESSFUL) {
            showPrompt(builder().setTitle(row.title)
                    .setItems(new String[] { "仅移除记录（保留文件）", "删除文件…" }, (d, which) -> {
                        if (!isOpen()) return;
                        if (which == 0) removeRecord(row);
                        else confirmRemoval(row, true);
                    })
                    .setNegativeButton("返回", null));
        } else if (state.active()) {
            confirmRemoval(row, false);
        } else if (state.removableRecord()) {
            showPrompt(builder().setTitle("移除下载记录？")
                    .setMessage("仅从 Nexus 下载列表移除这条记录。")
                    .setPositiveButton("移除记录", (d, which) -> removeRecord(row))
                    .setNegativeButton("返回", null));
        } else {
            a.toast(statusText(state, row.item.size));
        }
    }

    private void showPrompt(AlertDialog.Builder builder) {
        if (!isOpen()) return;
        AlertDialog next = builder.create();
        prompt = next;
        next.setOnDismissListener(d -> {
            if (prompt == next) prompt = null;
        });
        next.show();
    }

    private void confirmRemoval(Row row, boolean deleteFile) {
        String action = deleteFile ? "删除文件" : "取消下载";
        showPrompt(builder().setTitle(action + "？")
                .setMessage(deleteFile ? "将删除「" + row.title + "」及其下载记录。"
                        : "将停止下载「" + row.title + "」并移除文件和记录。如果任务此时刚完成，文件也可能被删除。")
                .setPositiveButton(action, (d, which) -> removeTask(row, deleteFile))
                .setNegativeButton("返回", null));
    }

    private void removeTask(Row row, boolean deleteFile) {
        if (!isOpen()) return;
        State state = current(row);
        if (deleteFile ? state.status != DownloadManager.STATUS_SUCCESSFUL : !state.active()) {
            a.toast(state.status == UNAVAILABLE ? "下载服务暂不可用，请稍后重试"
                    : "下载状态已变化，请重新选择操作");
            return;
        }
        try {
            if (manager.remove(row.item.id) > 0) {
                forget(row);
                a.toast(deleteFile ? "已删除文件" : "已取消下载");
            } else {
                a.toast("系统下载记录已变化，请重试");
                refreshSoon();
            }
        } catch (RuntimeException e) {
            a.toast(deleteFile ? "删除文件失败" : "取消下载失败");
        }
    }

    private void removeRecord(Row row) {
        if (!isOpen()) return;
        if (!current(row).removableRecord()) {
            a.toast("下载状态已变化，请重新选择操作");
            return;
        }
        forget(row);
        a.toast("已从 Nexus 下载列表移除");
    }

    private void forget(Row row) {
        Store.removeDownload(a, row.item.id);
        rows.remove(row);
        list.removeView(row.view);
        revision++;
        updateCount();
        refreshSoon();
    }

    private void clearRecords() {
        showPrompt(builder().setTitle("清理所有下载记录？")
                .setMessage("仅清空 Nexus 下载列表，保留已下载的文件。有未结束的任务时不会清理。")
                .setPositiveButton("清理记录", (d, which) -> {
                    if (!isOpen()) return;
                    // Include any records added after the panel was opened.
                    List<Store.Item> items = Store.downloads(a);
                    long[] ids = new long[items.size()];
                    for (int i = 0; i < ids.length; i++) ids[i] = items.get(i).id;
                    LongSparseArray<State> states = query(ids);
                    for (long id : ids) {
                        if (!stateOf(states, id).removableRecord()) {
                            a.toast("还有未结束或状态未知的下载");
                            refreshSoon();
                            return;
                        }
                    }
                    Store.clearDownloads(a);
                    for (Row row : rows) list.removeView(row.view);
                    rows.clear();
                    revision++;
                    updateCount();
                    a.toast("已清理记录，文件仍保留");
                })
                .setNegativeButton("返回", null));
    }

    private void updateCount() {
        dialog.setTitle("下载中心 · " + rows.size());
        empty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(!rows.isEmpty());
    }

    private TextView text(float sp, int color) {
        TextView view = new TextView(a);
        view.setTextSize(sp);
        view.setTextColor(color);
        return view;
    }

    private Button actionButton() {
        Button button = new Button(a, null, android.R.attr.borderlessButtonStyle);
        button.setTextColor(a.accent);
        button.setTextSize(13);
        button.setMinHeight(a.dp(48));
        return button;
    }

    private final class Row {
        final Store.Item item;
        final String title;
        final LinearLayout view;
        final TextView detail;
        final ProgressBar progress;
        final LinearLayout actions;
        final Button openButton;
        final Button manageButton;
        private final String timestamp;

        Row(Store.Item item) {
            this.item = item;
            title = TextUtils.isEmpty(item.name) ? "下载文件" : item.name;
            timestamp = item.time > 0 ? date.format(new Date(item.time)) + " · " : "";
            view = new LinearLayout(a);
            view.setOrientation(LinearLayout.VERTICAL);
            view.setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(4));
            view.setBackground(a.pill(a.dark ? 0xff2c2c2e : 0xfff7f7fa, 12));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = a.dp(6);
            view.setLayoutParams(params);

            TextView heading = text(15, a.textMain);
            heading.setText(title);
            heading.setMaxLines(2);
            heading.setEllipsize(TextUtils.TruncateAt.END);
            view.addView(heading);

            detail = text(12, a.textMuted);
            detail.setPadding(0, a.dp(3), 0, a.dp(4));
            view.addView(detail);

            progress = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
            progress.setMax(100);
            progress.setProgressTintList(ColorStateList.valueOf(a.accent));
            progress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            view.addView(progress, ViewGroup.LayoutParams.MATCH_PARENT, a.dp(6));

            actions = new LinearLayout(a);
            actions.setGravity(Gravity.END);
            view.addView(actions, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            openButton = actionButton();
            openButton.setText("打开");
            openButton.setOnClickListener(v -> open(this));
            actions.addView(openButton);
            manageButton = actionButton();
            manageButton.setOnClickListener(v -> manage(this));
            actions.addView(manageButton);
            render(State.INITIAL);
        }

        private State last;
        void render(State state) {
            if (last != null && last.status == state.status && last.reason == state.reason
                    && last.done == state.done && last.total == state.total) return;
            last = state;
            setText(detail, timestamp + statusText(state, item.size));
            boolean complete = state.status == DownloadManager.STATUS_SUCCESSFUL;
            boolean active = state.active();
            long total = state.total > 0 ? state.total : item.size;
            boolean showProgress = active && total > 0;
            setVisible(progress, showProgress);
            if (showProgress) progress.setProgress(percent(state.done, total));
            setVisible(openButton, complete);
            setVisible(manageButton, active || state.removableRecord());
            setVisible(actions, active || state.removableRecord());
            setText(manageButton, complete ? "管理" : active ? "取消下载" : "移除记录");
        }
    }

    private static void setText(TextView text, String value) {
        if (!TextUtils.equals(text.getText(), value)) text.setText(value);
    }

    private static void setVisible(View view, boolean visible) {
        int visibility = visible ? View.VISIBLE : View.GONE;
        if (view.getVisibility() != visibility) view.setVisibility(visibility);
    }

    private String statusText(State state, long expected) {
        switch (state.status) {
            case LOADING: return "正在读取状态…";
            case MISSING: return "系统下载记录已不存在";
            case UNAVAILABLE: return "下载服务暂不可用";
            case DownloadManager.STATUS_SUCCESSFUL:
                long size = state.done >= 0 ? state.done : state.total;
                return size >= 0 ? "已完成 · " + format(size) : "已完成";
            case DownloadManager.STATUS_RUNNING:
                long total = state.total > 0 ? state.total : expected;
                long done = Math.max(0, state.done);
                return total > 0 ? "下载中 · " + percent(done, total) + "% · " + format(done)
                        + " / " + format(total) : "下载中 · " + format(done);
            case DownloadManager.STATUS_PENDING: return "等待下载";
            case DownloadManager.STATUS_PAUSED:
                switch (state.reason) {
                    case DownloadManager.PAUSED_WAITING_TO_RETRY: return "等待重试";
                    case DownloadManager.PAUSED_WAITING_FOR_NETWORK: return "等待网络连接";
                    case DownloadManager.PAUSED_QUEUED_FOR_WIFI: return "等待 Wi-Fi";
                    default: return "下载已暂停";
                }
            case DownloadManager.STATUS_FAILED: return "下载失败 · " + failureReason(state.reason);
            default: return "下载状态未知";
        }
    }

    private String format(long bytes) {
        return Formatter.formatShortFileSize(a, bytes);
    }

    private static int percent(long done, long total) {
        return (int) Math.max(0, Math.min(100, 100.0 * done / total));
    }

    private static String failureReason(int reason) {
        switch (reason) {
            case DownloadManager.ERROR_INSUFFICIENT_SPACE: return "存储空间不足";
            case DownloadManager.ERROR_DEVICE_NOT_FOUND: return "存储位置不可用";
            case DownloadManager.ERROR_FILE_ALREADY_EXISTS: return "同名文件已存在";
            case DownloadManager.ERROR_FILE_ERROR: return "写入文件失败";
            case DownloadManager.ERROR_CANNOT_RESUME: return "下载中断，请重新下载";
            case DownloadManager.ERROR_TOO_MANY_REDIRECTS: return "链接重定向次数过多";
            case DownloadManager.ERROR_HTTP_DATA_ERROR: return "网络传输出错";
            case DownloadManager.ERROR_UNHANDLED_HTTP_CODE: return "服务器响应异常";
            case 401: return "下载需要登录（HTTP 401）";
            case 403: return "服务器禁止访问（HTTP 403）";
            case 404: return "下载链接不存在（HTTP 404）";
            default: return reason >= 400 && reason <= 599 ? "服务器错误（HTTP " + reason + "）" : "请检查链接或网络";
        }
    }

    private static final class State {
        static final State INITIAL = new State(LOADING, 0, 0, -1, null);
        static final State ERROR = new State(UNAVAILABLE, 0, 0, -1, null);
        static final State GONE = new State(MISSING, 0, 0, -1, null);

        final int status;
        final int reason;
        final long done;
        final long total;
        final String mime;

        State(int status, int reason, long done, long total, String mime) {
            this.status = status;
            this.reason = reason;
            this.done = done;
            this.total = total;
            this.mime = mime;
        }

        boolean active() {
            return status == DownloadManager.STATUS_PENDING || status == DownloadManager.STATUS_RUNNING
                    || status == DownloadManager.STATUS_PAUSED;
        }

        boolean removableRecord() {
            return status == DownloadManager.STATUS_SUCCESSFUL || status == DownloadManager.STATUS_FAILED
                    || status == MISSING;
        }
    }
}
