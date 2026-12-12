package com.nexus.start;

import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * 浏览器主菜单（书签 / 历史 / 下载 / 标签 / 无痕 / 设置 / 广告过滤 / 脚本 / 密码 / 清理 / 关于）。
 * 参考 Median Browser 的菜单组织方式，用 3 列图标网格呈现。
 */
final class MenuPanel {

    private MenuPanel() {
    }

    private static int dp(BrowserActivity a, float v) {
        return a.dp(v);
    }

    static void show(final BrowserActivity a) {
        final Dialog dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        ScrollView scroll = new ScrollView(a);
        scroll.setBackgroundColor(a.page);

        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(a, 14), dp(a, 14), dp(a, 14), dp(a, 6));

        TextView head = new TextView(a);
        head.setText(a.incognito ? "无痕窗口菜单" : "菜单");
        head.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        head.setTextColor(a.textMain);
        head.setPadding(dp(a, 4), 0, 0, dp(a, 12));
        wrap.addView(head);

        GridLayout grid = new GridLayout(a);
        grid.setColumnCount(3);
        grid.setRowCount(5);
        wrap.addView(grid);

        grid.addView(cell(a, "☆", "书签", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                showBookmarks(a);
            }
        }));
        grid.addView(cell(a, "🕘", "历史", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                a.showHistory();
            }
        }));
        grid.addView(cell(a, "⤓", "下载", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                a.showDownloads();
            }
        }));
        grid.addView(cell(a, "⊞", "标签页", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                a.showTabs();
            }
        }));
        grid.addView(cell(a, "◐", "无痕", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                a.openIncognito();
            }
        }));
        grid.addView(cell(a, "⚙", "设置", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                showSettings(a);
            }
        }));
        grid.addView(cell(a, "⊘", "广告过滤", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                showAds(a);
            }
        }));
        grid.addView(cell(a, "⌨", "脚本", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                showScripts(a);
            }
        }));
        grid.addView(cell(a, "🔑", "密码", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                showPasswords(a);
            }
        }));
        grid.addView(cell(a, "🧹", "清理", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                showClean(a);
            }
        }));
        grid.addView(cell(a, "ℹ", "关于", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                showAbout(a);
            }
        }));
        grid.addView(cell(a, "⛶", "扫一扫", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                a.startScan();
            }
        }));
        grid.addView(cell(a, "✕", "关闭菜单", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        }));

        TextView foot = new TextView(a);
        foot.setText("长按列表项可删除记录");
        foot.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        foot.setTextColor(a.textMuted);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(a, 10), 0, dp(a, 6));
        wrap.addView(foot);

        scroll.addView(wrap);
        dialog.setContentView(scroll);

        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(a.pill(a.dark ? 0xFF2C2C2E : 0xFFFFFFFF, 20));
            w.setLayout((int) (a.getResources().getDisplayMetrics().widthPixels * 0.9f),
                    WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        a.overlay = dialog;
        dialog.show();
    }

    private static View cell(final BrowserActivity a, String glyph, String label,
                             View.OnClickListener listener) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(0, dp(a, 8), 0, dp(a, 8));
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = 0;
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1, 1f);
        box.setLayoutParams(lp);
        box.setClickable(true);

        TextView icon = new TextView(a);
        icon.setText(glyph);
        icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        icon.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(a, 46), dp(a, 46));
        icon.setLayoutParams(iconLp);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(a.dark ? 0xFF2C2C2E : 0xFFF2F2F7);
        icon.setBackground(circle);
        icon.setTextColor(a.accent);
        box.addView(icon);

        TextView text = new TextView(a);
        text.setText(label);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        text.setTextColor(a.textMain);
        text.setGravity(Gravity.CENTER);
        text.setPadding(0, dp(a, 6), 0, 0);
        box.addView(text);

        box.setOnClickListener(listener);
        return box;
    }

    // ---------------------------------------------------------- 书签

    static void showBookmarks(final BrowserActivity a) {
        final List<Store.Item> items = Store.bookmarks(a);
        final Dialog dialog = listDialog(a, "书签 · " + items.size(), "还没有书签，菜单里点「添加书签」");

        LinearLayout container = listContainer(a);
        for (int i = 0; i < items.size(); i++) {
            final Store.Item it = items.get(i);
            container.addView(row(a, itemTitle(it), it.url, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    a.loadUrl(it.url);
                    dismiss(dialog);
                }
            }, new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    Store.removeBookmark(a, it.url);
                    a.toast("已删除书签");
                    dismiss(dialog);
                    showBookmarks(a);
                    return true;
                }
            }));
        }
        finishList(a, dialog, container);
    }

    static void toggleBookmark(final BrowserActivity a) {
        String url = a.currentUrl();
        if (url == null || "about:blank".equals(url)) {
            a.toast("当前页不能收藏");
            return;
        }
        if (Store.isBookmarked(a, url)) {
            Store.removeBookmark(a, url);
            a.toast("已取消收藏");
        } else {
            Store.addBookmark(a, url, a.currentTitle());
            a.toast("已收藏");
        }
    }

    // ---------------------------------------------------------- 设置

    static void showSettings(final BrowserActivity a) {
        final Dialog dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout wrap = listContainer(a);

        TextView title = new TextView(a);
        title.setText("设置");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.setTextColor(a.textMain);
        title.setPadding(dp(a, 6), 0, 0, dp(a, 10));
        wrap.addView(title);

        wrap.addView(row(a, "搜索引擎", "baidu".equals(a.engine) ? "百度" : "必应", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.engine = "baidu".equals(a.engine) ? "bing" : "baidu";
                Prefs.setEngine(a, a.engine);
                a.toast("已切换到 " + ("baidu".equals(a.engine) ? "百度" : "必应"));
                dismiss(dialog);
                showSettings(a);
            }
        }, null));

        wrap.addView(row(a, "主页", Prefs.homeUrl(a).isEmpty() ? "未设置（回到起始页）" : Prefs.homeUrl(a),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        editHome(a);
                    }
                }, null));

        final boolean dark = a.dark;
        wrap.addView(row(a, "深色模式", dark ? "已开启" : "已关闭", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.setDark(a, !dark);
                dismiss(dialog);
                a.recreate();
            }
        }, null));

        wrap.addView(row(a, "广告过滤", Prefs.adsOn(a) ? "已开启" : "已关闭", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.setAdsOn(a, !Prefs.adsOn(a));
                dismiss(dialog);
                showSettings(a);
            }
        }, null));

        wrap.addView(row(a, "用户脚本", Prefs.scriptsOn(a) ? "已开启" : "已关闭", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.setScriptsOn(a, !Prefs.scriptsOn(a));
                dismiss(dialog);
                showSettings(a);
            }
        }, null));

        wrap.addView(row(a, "自动填充密码", Prefs.autofillOn(a) ? "已开启" : "已关闭", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.setAutofillOn(a, !Prefs.autofillOn(a));
                dismiss(dialog);
                showSettings(a);
            }
        }, null));

        wrap.addView(row(a, "回到起始页", "带着卡片和时钟的那一页", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.finish();
            }
        }, null));

        ScrollView scroll = new ScrollView(a);
        scroll.setBackgroundColor(a.page);
        scroll.addView(wrap);
        dialog.setContentView(scroll);
        styleDialog(a, dialog);
        a.overlay = dialog;
        dialog.show();
    }

    private static void editHome(final BrowserActivity a) {
        final EditText input = new EditText(a);
        input.setSingleLine(true);
        input.setHint("https://example.com");
        input.setText(Prefs.homeUrl(a));
        input.setBackground(a.pill(a.dark ? 0xFF2C2C2E : 0xFFF2F2F7, 12));
        input.setPadding(dp(a, 12), dp(a, 8), dp(a, 12), dp(a, 8));
        input.setTextColor(a.textMain);
        input.setHintTextColor(a.textMuted);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);

        new android.app.AlertDialog.Builder(a)
                .setTitle("主页地址")
                .setView(input)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        Prefs.setHomeUrl(a, input.getText().toString().trim());
                        a.toast("已保存");
                    }
                })
                .setNeutralButton("清空", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        Prefs.setHomeUrl(a, "");
                        a.toast("已清空");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------------------------------------------------------- 广告过滤

    static void showAds(final BrowserActivity a) {
        final Dialog dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout wrap = listContainer(a);

        TextView title = new TextView(a);
        title.setText("广告过滤");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.setTextColor(a.textMain);
        title.setPadding(dp(a, 6), 0, 0, dp(a, 10));
        wrap.addView(title);

        wrap.addView(row(a, "总开关", Prefs.adsOn(a) ? "已开启" : "已关闭", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.setAdsOn(a, !Prefs.adsOn(a));
                dismiss(dialog);
                showAds(a);
                a.reloadCurrent();
            }
        }, null));

        wrap.addView(row(a, "内置规则", AdBlocker.HOSTS.length + " 个广告 / 统计域名", null, null));

        wrap.addView(row(a, "自定义规则", AdBlocker.customRuleCount(a) + " 条（每行一个域名）",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        final EditText input = new EditText(a);
                        input.setMinLines(4);
                        input.setGravity(Gravity.TOP | Gravity.START);
                        input.setHint("ads.example.com\n*.tracker.net");
                        input.setText(Prefs.desktopHosts(a));
                        input.setBackground(a.pill(a.dark ? 0xFF2C2C2E : 0xFFF2F2F7, 12));
                        input.setPadding(dp(a, 12), dp(a, 8), dp(a, 12), dp(a, 8));
                        input.setTextColor(a.textMain);
                        input.setHintTextColor(a.textMuted);

                        new android.app.AlertDialog.Builder(a)
                                .setTitle("自定义拦截域名")
                                .setView(input)
                                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface d, int which) {
                                        Prefs.setDesktopHosts(a, input.getText().toString());
                                        a.toast("规则已保存");
                                        dismiss(dialog);
                                        showAds(a);
                                    }
                                })
                                .setNegativeButton("取消", null)
                                .show();
                    }
                }, null));

        wrap.addView(row(a, "说明", "命中规则的请求直接返回空内容，页面内的广告位用 CSS 隐藏", null, null));

        ScrollView scroll = new ScrollView(a);
        scroll.setBackgroundColor(a.page);
        scroll.addView(wrap);
        dialog.setContentView(scroll);
        styleDialog(a, dialog);
        a.overlay = dialog;
        dialog.show();
    }

    // ---------------------------------------------------------- 脚本

    static void showScripts(final BrowserActivity a) {
        final List<Store.Item> items = Store.scripts(a);
        final Dialog dialog = listDialog(a, "用户脚本 · " + items.size(), "还没有脚本");

        LinearLayout container = listContainer(a);
        for (int i = 0; i < items.size(); i++) {
            final Store.Item it = items.get(i);
            container.addView(row(a, it.name, shorten(it.url), new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    a.toast(Prefs.scriptsOn(a) ? "脚本已启用，刷新后生效" : "脚本总开关是关的");
                }
            }, new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    Store.removeScript(a, it.name);
                    a.toast("已删除脚本");
                    dismiss(dialog);
                    showScripts(a);
                    return true;
                }
            }));
        }
        container.addView(actionRow(a, "＋ 新建脚本", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss(dialog);
                newScript(a);
            }
        }));
        finishList(a, dialog, container);
    }

    private static void newScript(final BrowserActivity a) {
        final EditText name = new EditText(a);
        name.setSingleLine(true);
        name.setHint("脚本名称");
        name.setTextColor(a.textMain);
        name.setHintTextColor(a.textMuted);

        final EditText code = new EditText(a);
        code.setMinLines(5);
        code.setGravity(Gravity.TOP | Gravity.START);
        code.setHint("document.body.style.background='#fff';");
        code.setTextColor(a.textMain);
        code.setHintTextColor(a.textMuted);
        code.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 12), dp(a, 8), dp(a, 12), dp(a, 8));
        box.addView(name);
        box.addView(code);

        new android.app.AlertDialog.Builder(a)
                .setTitle("新建脚本")
                .setView(box)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        String n = name.getText().toString().trim();
                        String c = code.getText().toString().trim();
                        if (n.isEmpty() || c.isEmpty()) {
                            a.toast("名称和代码都要填");
                            return;
                        }
                        Store.addScript(a, n, c);
                        Prefs.setScriptsOn(a, true);
                        a.toast("已保存并开启脚本");
                        showScripts(a);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------------------------------------------------------- 密码

    static void showPasswords(final BrowserActivity a) {
        final List<Store.Item> items = Store.passwords(a);
        final Dialog dialog = listDialog(a, "密码库 · " + items.size(), "还没有保存的密码");

        LinearLayout container = listContainer(a);
        for (int i = 0; i < items.size(); i++) {
            final Store.Item it = items.get(i);
            container.addView(row(a, it.name, it.user + " · " + mask(it.pass),
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            a.loadUrl("https://" + it.name);
                            dismiss(dialog);
                        }
                    }, new View.OnLongClickListener() {
                        @Override
                        public boolean onLongClick(View v) {
                            Store.removePassword(a, it.name, it.user);
                            a.toast("已删除该密码");
                            dismiss(dialog);
                            showPasswords(a);
                            return true;
                        }
                    }));
        }
        container.addView(actionRow(a, "＋ 添加密码", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss(dialog);
                newPassword(a);
            }
        }));
        finishList(a, dialog, container);
    }

    private static void newPassword(final BrowserActivity a) {
        final EditText site = new EditText(a);
        site.setSingleLine(true);
        site.setHint("站点域名，例如 github.com");
        final EditText user = new EditText(a);
        user.setSingleLine(true);
        user.setHint("用户名 / 邮箱");
        final EditText pass = new EditText(a);
        pass.setSingleLine(true);
        pass.setHint("密码");
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 12), dp(a, 8), dp(a, 12), dp(a, 8));
        box.addView(site);
        box.addView(user);
        box.addView(pass);

        new android.app.AlertDialog.Builder(a)
                .setTitle("添加密码")
                .setView(box)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        String s = site.getText().toString().trim();
                        String u = user.getText().toString().trim();
                        String p = pass.getText().toString();
                        if (s.isEmpty() || u.isEmpty() || p.isEmpty()) {
                            a.toast("三项都要填");
                            return;
                        }
                        if (s.startsWith("http")) s = s.replaceFirst("^https?://", "");
                        if (s.endsWith("/")) s = s.substring(0, s.length() - 1);
                        Store.addPassword(a, s, u, p);
                        Prefs.setAutofillOn(a, true);
                        a.toast("已保存，登录页自动填充已开启");
                        showPasswords(a);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------------------------------------------------------- 清理

    static void showClean(final BrowserActivity a) {
        final String[] items = {"清除浏览历史", "清除 Cookie", "清除网页缓存", "清除表单记录", "清除全部数据"};
        new android.app.AlertDialog.Builder(a)
                .setTitle("清理数据")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        switch (which) {
                            case 0:
                                Store.clearHistory(a);
                                a.toast("浏览历史已清空");
                                break;
                            case 1:
                                a.clearCookies();
                                break;
                            case 2:
                                a.clearCache();
                                break;
                            case 3:
                                a.clearFormData();
                                break;
                            case 4:
                                Store.clearHistory(a);
                                a.clearCookies();
                                a.clearCache();
                                a.clearFormData();
                                a.toast("已清理全部浏览数据");
                                break;
                            default:
                                break;
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    static void showAbout(final BrowserActivity a) {
        String ver = "";
        try {
            ver = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        String text = "Nexus 浏览器\n\n"
                + "版本 " + ver + "\n"
                + "包名 " + a.getPackageName() + "\n\n"
                + "多标签 · 无痕 · 下载中心 · 历史 · 书签\n"
                + "广告过滤 · 用户脚本 · 密码自动填充\n\n"
                + "全部数据只存在本机，不上传任何服务器。";
        new android.app.AlertDialog.Builder(a)
                .setTitle("关于")
                .setMessage(text)
                .setPositiveButton("好", null)
                .show();
    }

    // ---------------------------------------------------------- 通用

    private static Dialog listDialog(BrowserActivity a, String title, String emptyHint) {
        Dialog dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return dialog;
    }

    private static LinearLayout listContainer(BrowserActivity a) {
        LinearLayout container = new LinearLayout(a);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(a, 12), dp(a, 12), dp(a, 12), dp(a, 12));
        container.setBackgroundColor(a.page);
        return container;
    }

    private static void finishList(final BrowserActivity a, final Dialog dialog, LinearLayout container) {
        ScrollView scroll = new ScrollView(a);
        scroll.setBackgroundColor(a.page);
        scroll.addView(container);
        dialog.setContentView(scroll);
        styleDialog(a, dialog);
        a.overlay = dialog;
        dialog.show();
    }

    private static void styleDialog(BrowserActivity a, Dialog dialog) {
        Window w = dialog.getWindow();
        if (w == null) return;
        w.setBackgroundDrawable(a.pill(a.dark ? 0xFF2C2C2E : 0xFFFFFFFF, 20));
        w.setLayout((int) (a.getResources().getDisplayMetrics().widthPixels * 0.9f),
                (int) (a.getResources().getDisplayMetrics().heightPixels * 0.66f));
        w.setGravity(Gravity.CENTER);
    }

    private static void dismiss(Dialog dialog) {
        try {
            dialog.dismiss();
        } catch (Exception ignored) {
        }
    }

    private static View row(BrowserActivity a, String title, String sub,
                            View.OnClickListener click, View.OnLongClickListener longClick) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 12), dp(a, 9), dp(a, 12), dp(a, 9));
        box.setBackground(a.pill(a.dark ? 0xFF2C2C2E : 0xFFF7F7FA, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(a, 6));
        box.setLayoutParams(lp);

        TextView t = new TextView(a);
        t.setText(title == null ? "" : title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        t.setTextColor(a.textMain);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        box.addView(t);

        if (sub != null && !sub.isEmpty()) {
            TextView s = new TextView(a);
            s.setText(sub);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            s.setTextColor(a.textMuted);
            s.setSingleLine(true);
            s.setEllipsize(android.text.TextUtils.TruncateAt.END);
            box.addView(s);
        }

        if (click != null) {
            box.setClickable(true);
            box.setOnClickListener(click);
        }
        if (longClick != null) box.setOnLongClickListener(longClick);
        return box;
    }

    private static View actionRow(BrowserActivity a, String label, View.OnClickListener click) {
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTextColor(a.accent);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(a, 12), 0, dp(a, 12));
        t.setOnClickListener(click);
        return t;
    }

    private static String itemTitle(Store.Item it) {
        if (it.title != null && !it.title.isEmpty()) return it.title;
        return it.url;
    }

    private static String shorten(String s) {
        if (s == null) return "";
        String one = s.replace('\n', ' ').replace('\r', ' ').trim();
        return one.length() > 46 ? one.substring(0, 46) + "…" : one;
    }

    private static String mask(String pass) {
        if (pass == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(pass.length(), 10); i++) sb.append('•');
        return sb.toString();
    }
}