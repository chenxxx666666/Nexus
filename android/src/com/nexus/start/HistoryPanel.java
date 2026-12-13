package com.nexus.start;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** 本地历史记录；仅用户点按记录时才进行网页导航。 */
final class HistoryPanel {
    static void show(BrowserActivity a) {
        BrowserActivity.Tab tab = a.tab();
        if (a.incognito || (tab != null && tab.priv)) {
            a.toast("无痕模式下不显示浏览记录");
            return;
        }
        if (a.isFinishing() || a.isDestroyed()) return;
        a.dismissDialog();
        new HistoryPanel(a).show();
    }

    private final BrowserActivity a;
    private final Dialog dialog;
    private final ListView list;
    private final EditText search;
    private final Button clearQuery;
    private final Button clearAll;
    private final TextView count;
    private final TextView empty;
    private final HistoryAdapter adapter;
    private final List<Entry> entries = new ArrayList<>();
    private final List<Object> rows = new ArrayList<>(); // String 日期标题，或 Entry 记录
    private final java.text.DateFormat timeFormat;
    private AlertDialog confirmation;
    private static final java.util.concurrent.Executor READER = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final Runnable searchTask = () -> filter(true);
    private int generation;
    private boolean ready;

    private HistoryPanel(BrowserActivity activity) {
        a = activity;
        timeFormat = DateFormat.getTimeFormat(a);
        dialog = new Dialog(a, a.dark ? android.R.style.Theme_Material_Dialog
                : android.R.style.Theme_Material_Light_Dialog);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(a.dp(14), a.dp(8), a.dp(14), a.dp(12));
        root.setFocusableInTouchMode(true);

        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label(20, a.textMain);
        title.setTypeface(null, Typeface.BOLD);
        title.setText("浏览记录");
        head.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        Button close = button("关闭", a.accent);
        close.setOnClickListener(v -> dialog.dismiss());
        head.addView(close, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        root.addView(head, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        LinearLayout searchBox = new LinearLayout(a);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setBackground(a.pill(a.field, 12));
        search = new EditText(a);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        if (Build.VERSION.SDK_INT >= 26) {
            search.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        }
        search.setTextSize(14);
        search.setTextColor(a.textMain);
        search.setHintTextColor(a.textMuted);
        search.setHint("搜索标题、域名或网址");
        search.setPadding(a.dp(12), a.dp(8), a.dp(8), a.dp(8));
        search.setMinHeight(a.dp(48));
        search.setBackgroundColor(Color.TRANSPARENT);
        search.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            hideKeyboard();
            return true;
        });
        searchBox.addView(search, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        clearQuery = button("×", a.textMain);
        clearQuery.setContentDescription("清除搜索词");
        clearQuery.setPadding(0, 0, 0, 0);
        clearQuery.setOnClickListener(v -> search.setText(""));
        searchBox.addView(clearQuery, new LinearLayout.LayoutParams(a.dp(48), WRAP_CONTENT));
        root.addView(searchBox, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        LinearLayout actions = new LinearLayout(a);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        count = label(13, a.textMuted);
        count.setPadding(a.dp(4), 0, 0, 0);
        actions.addView(count, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        clearAll = button("清空全部", a.dark ? 0xFFFF6961 : 0xFFBF241D);
        clearAll.setOnClickListener(v -> confirmClear());
        actions.addView(clearAll, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        root.addView(actions, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        FrameLayout results = new FrameLayout(a);
        list = new ListView(a);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setSelector(android.R.color.transparent);
        list.setItemsCanFocus(true);
        list.setPadding(0, 0, 0, a.dp(4));
        list.setClipToPadding(false);
        results.addView(list, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        empty = label(14, a.textMuted);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(a.dp(12), a.dp(24), a.dp(12), a.dp(24));
        results.addView(empty, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        adapter = new HistoryAdapter();
        list.setAdapter(adapter);
        list.setEmptyView(empty);
        root.addView(results, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                search.removeCallbacks(searchTask);
                if (ready) search.postDelayed(searchTask, s.length() == 0 ? 0 : 80);
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        dialog.setContentView(root);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnDismissListener(d -> {
            generation++;
            search.removeCallbacks(searchTask);
            if (confirmation != null) confirmation.dismiss();
            if (a.overlay == dialog) a.overlay = null;
        });
        root.requestFocus();
    }

    private void show() {
        clearQuery.setVisibility(View.GONE);
        clearAll.setEnabled(false);
        empty.setText("正在加载…");
        Window window = dialog.getWindow();
        if (window != null) {
            window.setWindowAnimations(R.style.NexusPanelMotion);
            window.setBackgroundDrawable(a.pill(a.page, 20));
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        dialog.show();
        if (window != null) {
            int heightDp = a.getResources().getConfiguration().screenHeightDp;
            int widthPx = a.getResources().getDisplayMetrics().widthPixels;
            window.setLayout(Math.min(a.dp(540), Math.round(widthPx * 0.94f)),
                    a.dp(Math.min(620, heightDp * 0.88f)));
        }
        a.overlay = dialog;
        reload();
    }

    private TextView label(float size, int color) {
        TextView view = new TextView(a);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private Button button(String text, int color) {
        Button button = new Button(a);
        button.setAllCaps(false);
        button.setText(text);
        button.setTextSize(14);
        button.setTextColor(new ColorStateList(
                new int[][] {new int[] {-android.R.attr.state_enabled}, new int[0]},
                new int[] {a.textMuted, color}));
        button.setMinWidth(a.dp(48));
        button.setMinHeight(a.dp(48));
        button.setMinimumWidth(a.dp(48));
        button.setMinimumHeight(a.dp(48));
        button.setPadding(a.dp(8), a.dp(4), a.dp(8), a.dp(4));
        button.setBackground(pressable(Color.TRANSPARENT, 8));
        button.setStateListAnimator(null);
        return button;
    }

    private RippleDrawable pressable(int color, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(a.dark ? 0x30FFFFFF : 0x20000000),
                a.pill(color, radius), a.pill(Color.WHITE, radius));
    }

    private void hideKeyboard() {
        InputMethodManager ime = (InputMethodManager) a.getSystemService(BrowserActivity.INPUT_METHOD_SERVICE);
        if (ime != null) ime.hideSoftInputFromWindow(search.getWindowToken(), 0);
    }

    private void reload() {
        int request = ++generation;
        android.content.Context app = a.getApplicationContext();
        READER.execute(() -> {
            List<Store.Item> items = Store.history(app);
            Collections.sort(items, (left, right) -> Long.compare(right.time, left.time));
            List<Entry> index = new ArrayList<>(items.size());
            for (Store.Item item : items) index.add(new Entry(item));
            a.runOnUiThread(() -> {
                if (generation != request || a.overlay != dialog || !dialog.isShowing() || a.isDestroyed()) return;
                entries.clear();
                entries.addAll(index);
                ready = true;
                filter(false);
            });
        });
    }

    private void filter(boolean resetScroll) {
        String raw = search.getText().toString();
        String query = normalized(raw).trim();
        String[] terms = query.isEmpty() ? new String[0] : query.split("\\s+");
        clearQuery.setVisibility(raw.isEmpty() ? View.GONE : View.VISIBLE);
        clearAll.setEnabled(!entries.isEmpty());

        rows.clear();
        Calendar now = Calendar.getInstance();
        Calendar yesterday = (Calendar) now.clone();
        yesterday.add(Calendar.DAY_OF_YEAR, -1);
        Calendar day = (Calendar) now.clone();
        SimpleDateFormat dayLabel = new SimpleDateFormat("yyyy年M月d日 · EEEE", Locale.CHINA);
        int previous = -1;
        int matches = 0;
        for (Entry entry : entries) {
            if (!entry.matches(terms)) continue;
            day.setTimeInMillis(entry.item.time);
            int dayKey = entry.item.time <= 0 ? 0 : dayKey(day);
            if (dayKey != previous) {
                if (dayKey == 0) rows.add("日期未知");
                else if (dayKey == dayKey(now)) rows.add("今天");
                else if (dayKey == dayKey(yesterday)) rows.add("昨天");
                else rows.add(dayLabel.format(day.getTime()));
                previous = dayKey;
            }
            rows.add(entry);
            matches++;
        }
        count.setText(query.isEmpty() ? entries.size() + " 条记录" : matches + " 条匹配");
        empty.setText(entries.isEmpty() ? "还没有浏览记录\n浏览过的网页会显示在这里"
                : "没有匹配的记录\n试试其他关键词");
        adapter.notifyDataSetChanged();
        if (resetScroll && !rows.isEmpty()) list.setSelection(0);
    }

    private static int dayKey(Calendar date) {
        return date.get(Calendar.YEAR) * 400 + date.get(Calendar.DAY_OF_YEAR);
    }

    private void confirmClear() {
        if (confirmation != null || entries.isEmpty() || a.overlay != dialog) return;
        hideKeyboard();
        int theme = a.dark ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert;
        confirmation = new AlertDialog.Builder(a, theme)
                .setTitle("清空浏览记录？")
                .setMessage("将删除所有本地浏览记录，包括当前未显示的记录。此操作不可撤销。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空全部", (d, which) -> {
                    if (a.overlay != dialog) return;
                    Store.clearHistory(a);
                    generation++;
                    entries.clear();
                    search.setText("");
                    search.removeCallbacks(searchTask);
                    filter(false);
                    a.toast("浏览记录已清空");
                }).create();
        confirmation.setOnDismissListener(d -> confirmation = null);
        confirmation.show();
    }

    private void remove(Entry entry) {
        if (a.overlay != dialog) return;
        Store.removeHistory(a, entry.item.url);
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i).item.url.equals(entry.item.url)) entries.remove(i);
        }
        filter(false);
    }

    private void open(Entry entry) {
        if (a.overlay != dialog) return;
        String scheme = Uri.parse(entry.item.url).getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)
                && !"file".equalsIgnoreCase(scheme)) {
            a.toast("此记录不是可在浏览器中打开的网页");
            return;
        }
        BrowserActivity.Tab tab = a.tab();
        if (a.incognito || (tab == null ? !a.isHome() : tab.priv)) return;
        hideKeyboard();
        dialog.dismiss();
        a.loadUrl(entry.item.url);
    }

    private static String normalized(String value) {
        return value.toLowerCase(Locale.ROOT);
    }

    private static final class Entry {
        final Store.Item item;
        final String title;
        final String domain;
        final String searchable;

        Entry(Store.Item item) {
            this.item = item;
            String host = Uri.parse(item.url).getHost();
            domain = host == null ? "" : host;
            title = item.title.trim().isEmpty() ? (domain.isEmpty() ? item.url : domain) : item.title;
            searchable = normalized(title + "\n" + domain + "\n" + item.url + "\n" + Uri.decode(item.url));
        }

        boolean matches(String[] terms) {
            for (String term : terms) if (!searchable.contains(term)) return false;
            return true;
        }
    }

    private final class HistoryAdapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int position) { return rows.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int position) { return getItem(position) instanceof String ? 0 : 1; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int position) { return getItemViewType(position) == 1; }

        @Override public View getView(int position, View reuse, ViewGroup parent) {
            Object item = getItem(position);
            if (item instanceof String) {
                TextView header = reuse == null ? label(13, a.textMain) : (TextView) reuse;
                header.setTypeface(null, Typeface.BOLD);
                header.setPadding(a.dp(4), a.dp(12), a.dp(4), a.dp(6));
                header.setText((String) item);
                if (Build.VERSION.SDK_INT >= 28) header.setAccessibilityHeading(true);
                return header;
            }
            RecordRow row = reuse == null ? new RecordRow() : (RecordRow) reuse;
            row.bind((Entry) item);
            return row;
        }
    }

    private final class RecordRow extends FrameLayout {
        private final LinearLayout body;
        private final TextView title;
        private final TextView detail;
        private final Button delete;
        private Entry entry;

        RecordRow() {
            super(a);
            setPadding(0, 0, 0, a.dp(4));
            LinearLayout card = new LinearLayout(a);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(a.pill(a.field, 10));
            addView(card, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

            body = new LinearLayout(a);
            body.setFocusable(true);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(a.dp(10), a.dp(8), 0, a.dp(8));
            body.setMinimumHeight(a.dp(48));
            body.setBackground(pressable(Color.TRANSPARENT, 10));
            body.setOnClickListener(v -> open(entry));
            card.addView(body, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));

            title = label(14, a.textMain);
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            body.addView(title, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            detail = label(12, a.textMuted);
            detail.setMaxLines(1);
            detail.setEllipsize(TextUtils.TruncateAt.END);
            body.addView(detail, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

            delete = button("删除", a.textMain);
            delete.setOnClickListener(v -> remove(entry));
            card.addView(delete, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        }

        void bind(Entry item) {
            entry = item;
            title.setText(item.title);
            String address = a.shortUrl(item.item.url);
            String time = item.item.time > 0 ? timeFormat.format(new Date(item.item.time)) : "";
            detail.setText(time.isEmpty() ? address : time + " · " + address);
            body.setContentDescription("打开 " + item.title + "，" + detail.getText());
            delete.setContentDescription("删除记录：" + item.title);
        }
    }
}
