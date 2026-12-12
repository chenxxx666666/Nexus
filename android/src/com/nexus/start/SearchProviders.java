package com.nexus.start;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Built-ins retain their existing preference; custom providers use a separate named store. */
final class SearchProviders {
    private static final String PREFS = "nexus.search_providers";
    private static final String ENTRIES = "entries";
    private static final String SELECTED = "selected_custom";
    private static final int MAX_PROVIDERS = 50;
    private static final int MAX_NAME = 60;
    private static final int MAX_TEMPLATE = 2048;
    private static final String TOKEN = "%s";

    private SearchProviders() { }

    static void show(BrowserActivity activity) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        activity.dismissDialog();
        new Panel(activity).show();
    }

    static String searchUrl(Context context, String query, String fallbackEngine) {
        Provider custom = selected(context);
        String encoded = Uri.encode(query == null ? "" : query);
        if (custom != null) return custom.template.replace(TOKEN, encoded);
        return isBing(context, fallbackEngine) ? "https://www.bing.com/search?q=" + encoded
                : "https://www.baidu.com/s?wd=" + encoded;
    }

    static String selectedLabel(Context context, String fallbackEngine) {
        Provider custom = selected(context);
        if (custom != null) return custom.name;
        return isBing(context, fallbackEngine) ? "必应" : "百度";
    }

    private static boolean isBing(Context context, String fallbackEngine) {
        return "bing".equals(fallbackEngine == null ? Prefs.getEngine(context) : fallbackEngine);
    }

    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static Provider selected(Context context) {
        SharedPreferences prefs = settings(context);
        String id = prefs.getString(SELECTED, "");
        if (!TextUtils.isEmpty(id)) {
            for (Provider provider : read(prefs)) {
                if (id.equals(provider.id)) return provider;
            }
        }
        return null;
    }

    private static List<Provider> read(SharedPreferences prefs) {
        List<Provider> providers = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs.getString(ENTRIES, "[]"));
            for (int i = 0; i < array.length() && providers.size() < MAX_PROVIDERS; i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                String id = item.optString("id");
                String name = item.optString("name");
                String template = item.optString("template");
                if (!id.isEmpty() && !name.isEmpty() && name.length() <= MAX_NAME && valid(template)) {
                    providers.add(new Provider(id, name, template));
                }
            }
        } catch (JSONException ignored) { }
        return providers;
    }

    private static SharedPreferences.Editor store(SharedPreferences prefs, List<Provider> providers) {
        JSONArray entries = new JSONArray();
        for (Provider provider : providers) {
            JSONObject item = new JSONObject();
            try {
                item.put("id", provider.id);
                item.put("name", provider.name);
                item.put("template", provider.template);
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
            entries.put(item);
        }
        return prefs.edit().putString(ENTRIES, entries.toString());
    }

    private static boolean valid(String template) {
        if (template == null || template.length() > MAX_TEMPLATE) return false;
        int at = template.indexOf(TOKEN);
        if (at < 0 || template.indexOf(TOKEN, at + TOKEN.length()) >= 0) return false;
        try {
            URI uri = URI.create(template.substring(0, at) + "nexus-query" + template.substring(at + 2));
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || uri.getPort() > 65535) return false;
            int authorityEnd = uri.getScheme().length() + 3 + uri.getRawAuthority().length();
            // A search term must never become part of the scheme, host, credentials or port.
            return at >= authorityEnd;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static final class Provider {
        final String id;
        final String name;
        final String template;

        Provider(String id, String name, String template) {
            this.id = id;
            this.name = name;
            this.template = template;
        }
    }

    private static final class Panel {
        private final BrowserActivity a;
        private final SharedPreferences prefs;
        private final LinearLayout list;
        private final AlertDialog dialog;
        private AlertDialog prompt;

        Panel(BrowserActivity activity) {
            a = activity;
            prefs = settings(a);
            list = new LinearLayout(a);
            list.setOrientation(LinearLayout.VERTICAL);
            list.setPadding(a.dp(12), a.dp(6), a.dp(12), a.dp(12));
            ScrollView scroll = new ScrollView(a);
            scroll.setBackgroundColor(a.page);
            scroll.addView(list);
            dialog = builder().setTitle("搜索引擎").setView(scroll)
                    .setNeutralButton("添加自定义", null)
                    .setNegativeButton("关闭", null).create();
            dialog.setOnDismissListener(d -> {
                if (prompt != null) prompt.dismiss();
                if (a.overlay == dialog) a.overlay = null;
            });
        }

        private AlertDialog.Builder builder() {
            return new AlertDialog.Builder(a, a.dark ? android.R.style.Theme_Material_Dialog_Alert
                    : android.R.style.Theme_Material_Light_Dialog_Alert);
        }

        void show() {
            render();
            dialog.show();
            a.overlay = dialog;
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> addProvider());
        }

        private void render() {
            list.removeAllViews();
            Provider selected = SearchProviders.selected(a);
            boolean bing = isBing(a, a.engine);
            addRow("百度", selected == null && !bing, () -> chooseBuiltIn("baidu"), null);
            addRow("必应", selected == null && bing, () -> chooseBuiltIn("bing"), null);

            TextView customHeading = new TextView(a);
            customHeading.setText("自定义搜索引擎");
            customHeading.setTextColor(a.textMuted);
            customHeading.setPadding(a.dp(8), a.dp(16), a.dp(8), a.dp(4));
            list.addView(customHeading);
            List<Provider> providers = read(prefs);
            if (providers.isEmpty()) {
                TextView empty = new TextView(a);
                empty.setText("尚未添加自定义搜索引擎");
                empty.setTextColor(a.textMuted);
                empty.setPadding(a.dp(8), a.dp(8), a.dp(8), a.dp(12));
                list.addView(empty);
            }
            for (Provider provider : providers) {
                addRow(provider.name, selected != null && provider.id.equals(selected.id), () -> {
                    prefs.edit().putString(SELECTED, provider.id).apply();
                    render();
                }, provider);
            }
        }

        private void addRow(String name, boolean selected, Runnable choose, Provider custom) {
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            RadioButton radio = new RadioButton(a);
            radio.setTextColor(a.textMain);
            radio.setButtonTintList(android.content.res.ColorStateList.valueOf(a.accent));
            radio.setText(name);
            radio.setChecked(selected);
            radio.setMinHeight(a.dp(48));
            radio.setMaxLines(2);
            radio.setEllipsize(TextUtils.TruncateAt.END);
            radio.setOnClickListener(v -> choose.run());
            row.addView(radio, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if (custom != null) {
                Button delete = new Button(a, null, android.R.attr.borderlessButtonStyle);
                delete.setText("删除");
                delete.setTextColor(a.accent);
                delete.setContentDescription("删除搜索引擎：" + name);
                delete.setMinHeight(a.dp(48));
                delete.setOnClickListener(v -> confirmDelete(custom));
                row.addView(delete);
            }
            list.addView(row);
            if (custom != null) {
                TextView url = new TextView(a);
                url.setText(custom.template);
                url.setTextColor(a.textMuted);
                url.setTextSize(12);
                url.setMaxLines(2);
                url.setEllipsize(TextUtils.TruncateAt.END);
                url.setPadding(a.dp(34), 0, a.dp(8), a.dp(8));
                list.addView(url);
            }
        }

        private void chooseBuiltIn(String engine) {
            a.engine = engine;
            Prefs.setEngine(a, engine);
            prefs.edit().remove(SELECTED).apply();
            render();
        }

        private void showPrompt(AlertDialog next) {
            prompt = next;
            next.setOnDismissListener(d -> {
                if (prompt == next) prompt = null;
            });
            next.show();
        }

        private void addProvider() {
            if (read(prefs).size() >= MAX_PROVIDERS) {
                a.toast("自定义搜索引擎已达到上限");
                return;
            }
            LinearLayout form = new LinearLayout(a);
            form.setOrientation(LinearLayout.VERTICAL);
            form.setPadding(a.dp(20), a.dp(8), a.dp(20), a.dp(8));
            EditText name = field("名称，例如 DuckDuckGo", InputType.TYPE_CLASS_TEXT, MAX_NAME);
            EditText url = field("https://duckduckgo.com/?q=%s", InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_URI, MAX_TEMPLATE);
            form.addView(name);
            form.addView(url);
            AlertDialog editor = builder().setTitle("添加自定义搜索引擎")
                    .setMessage("使用 HTTPS 链接，并用一个 %s 标记搜索词的位置。")
                    .setView(form).setPositiveButton("添加", null).setNegativeButton("取消", null).create();
            showPrompt(editor);
            editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String label = name.getText().toString().trim();
                String template = url.getText().toString().trim();
                if (label.isEmpty()) {
                    name.setError("请输入名称");
                    return;
                }
                List<Provider> providers = read(prefs);
                if (providers.size() >= MAX_PROVIDERS) {
                    a.toast("自定义搜索引擎已达到上限");
                    return;
                }
                for (Provider existing : providers) {
                    if (existing.name.equalsIgnoreCase(label)) {
                        name.setError("此名称已存在");
                        return;
                    }
                }
                if (!valid(template)) {
                    url.setError("请输入有效的 HTTPS 地址，且在域名之后使用一个 %s");
                    return;
                }
                providers.add(new Provider(UUID.randomUUID().toString(), label, template));
                store(prefs, providers).apply();
                editor.dismiss();
                render();
            });
        }

        private EditText field(String hint, int inputType, int maxLength) {
            EditText field = new EditText(a);
            field.setSingleLine(true);
            field.setInputType(inputType | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            field.setFilters(new InputFilter[] { new InputFilter.LengthFilter(maxLength) });
            field.setHint(hint);
            field.setTextColor(a.textMain);
            field.setHintTextColor(a.textMuted);
            return field;
        }

        private void confirmDelete(Provider provider) {
            showPrompt(builder().setTitle("删除搜索引擎？")
                    .setMessage("将删除「" + provider.name + "」。如果它是默认引擎，将恢复上次选择的内置引擎。")
                    .setNegativeButton("取消", null).setPositiveButton("删除", (d, which) -> {
                        List<Provider> providers = read(prefs);
                        for (int i = 0; i < providers.size(); i++) {
                            if (provider.id.equals(providers.get(i).id)) {
                                providers.remove(i);
                                break;
                            }
                        }
                        SharedPreferences.Editor edit = store(prefs, providers);
                        if (provider.id.equals(prefs.getString(SELECTED, ""))) edit.remove(SELECTED);
                        edit.apply();
                        render();
                    }).create());
        }
    }
}
