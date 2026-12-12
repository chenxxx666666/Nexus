package com.nexus.start;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.PersistableBundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** 手动传输经认证加密的本地浏览器资料；不访问网络、外部文件或凭据存储。 */
final class EncryptedBackup {
    private static final String PREFIX = "NEXUS-BACKUP-1:";
    private static final int ITERATIONS = 600_000;
    private static final int SALT_BYTES = 16;
    private static final int IV_BYTES = 12;
    private static final int HEADER_BYTES = SALT_BYTES + IV_BYTES;
    private static final int TAG_BYTES = 16;
    private static final int MAX_JSON_BYTES = 256 * 1024;
    private static final int MAX_TOKEN_CHARS = PREFIX.length()
            + ((HEADER_BYTES + MAX_JSON_BYTES + TAG_BYTES + 2) / 3) * 4;
    private static final String[] KEYS = {"history", "bookmarks", "scripts"};
    private static final String SCOPE = "包含：浏览历史、书签、用户脚本，以及主题、搜索引擎和广告过滤开关。\n"
            + "不包含：已保存的密码、下载记录或文件、站点资料、网址规则和其他设置。";

    private EncryptedBackup() { }

    static void showExport(BrowserActivity a) { show(a, true); }
    static void showImport(BrowserActivity a) { show(a, false); }

    private static void show(BrowserActivity a, boolean export) {
        BrowserActivity.Tab tab = a.tab();
        if (a.incognito || (tab != null && tab.priv)) {
            a.toast("请在普通窗口中管理备份");
            return;
        }
        if (a.isFinishing() || a.isDestroyed()) return;
        a.dismissDialog();

        LinearLayout form = new LinearLayout(a);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(a.dp(22), a.dp(10), a.dp(22), a.dp(4));
        TextView info = new TextView(a);
        info.setText(SCOPE + (export
                ? "\n请设置独立口令（12–256 个字符），并妥善保管。口令不会写入备份。网址和脚本可能含有敏感信息。"
                : "\n核验后可选择覆盖上述本机资料，导入的脚本默认停用。"));
        info.setTextColor(a.textMain);
        form.addView(info);

        EditText token = export ? null : field(a, "粘贴加密备份文本", false, MAX_TOKEN_CHARS);
        if (token != null) form.addView(token);
        EditText password = field(a, "备份口令", true, 256);
        form.addView(password);
        EditText repeat = export ? field(a, "再次输入口令", true, 256) : null;
        if (repeat != null) form.addView(repeat);

        TextView status = new TextView(a);
        status.setTextColor(a.textMain);
        form.addView(status);
        ScrollView scroll = new ScrollView(a);
        scroll.setBackgroundColor(a.page);
        scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(a, theme(a))
                .setTitle(export ? "导出加密备份" : "恢复加密备份")
                .setView(scroll)
                .setNegativeButton("关闭", null)
                .setPositiveButton(export ? "生成备份" : "核验备份", null)
                .create();
        dialog.setOnDismissListener(d -> {
            password.getText().clear();
            if (repeat != null) repeat.getText().clear();
            if (token != null) token.getText().clear();
            if (a.overlay == dialog) a.overlay = null;
        });
        Window window = dialog.getWindow();
        if (window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        dialog.show();
        a.overlay = dialog;
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (password.length() < 12) {
                password.setError("口令至少包含 12 个字符");
                return;
            }
            if (repeat != null && !same(password.getText(), repeat.getText())) {
                repeat.setError("两次输入的口令不同");
                return;
            }
            final String input = token == null ? "" : token.getText().toString().trim();
            if (!export && (!input.startsWith(PREFIX) || input.length() > MAX_TOKEN_CHARS)) {
                token.setError("请粘贴完整的 Nexus 加密备份文本");
                return;
            }
            final char[] secret = new char[password.length()];
            password.getText().getChars(0, secret.length, secret, 0);
            password.getText().clear();
            if (repeat != null) repeat.getText().clear();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            status.setText(export ? "正在加密…" : "正在核验…");
            Context app = a.getApplicationContext();
            new Thread(() -> {
                String output = null;
                Backup imported = null;
                String error = null;
                try {
                    if (export) output = encrypt(capture(app), secret);
                    else imported = decrypt(input, secret);
                } catch (BackupException e) {
                    error = e.getMessage();
                } catch (Exception e) {
                    error = export ? "生成失败，请重试" : "口令有误，或备份已损坏";
                } finally {
                    Arrays.fill(secret, '\0');
                }
                final String result = output;
                final Backup restore = imported;
                final String failure = error;
                a.runOnUiThread(() -> {
                    if (a.overlay != dialog || !dialog.isShowing() || a.isFinishing() || a.isDestroyed()) return;
                    if (failure != null) {
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                        status.setText(failure);
                    } else {
                        dialog.dismiss();
                        if (restore != null) showConfirm(a, restore);
                        else showCopy(a, result);
                    }
                });
            }, "nexus-backup").start();
        });
    }

    private static int theme(BrowserActivity a) {
        return a.dark ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert;
    }

    private static EditText field(BrowserActivity a, String hint, boolean secret, int max) {
        EditText field = new EditText(a);
        field.setHint(hint);
        field.setTextColor(a.textMain);
        field.setHintTextColor(a.textMuted);
        field.setTextSize(14);
        field.setSingleLine(secret);
        field.setInputType(InputType.TYPE_CLASS_TEXT | (secret ? InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        field.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        if (!secret) field.setMaxLines(4);
        field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(max)});
        return field;
    }

    private static boolean same(Editable first, Editable second) {
        if (first.length() != second.length()) return false;
        int difference = 0;
        for (int i = 0; i < first.length(); i++) difference |= first.charAt(i) ^ second.charAt(i);
        return difference == 0;
    }

    private static void showCopy(BrowserActivity a, String token) {
        AlertDialog dialog = new AlertDialog.Builder(a, theme(a))
                .setTitle("加密备份已生成")
                .setMessage("备份已加密。复制备份文本并自行保存，口令请另行保管。")
                .setNegativeButton("关闭", null)
                .setPositiveButton("复制备份文本", (d, which) -> {
                    ClipboardManager clipboard = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (clipboard == null) { a.toast("剪贴板暂不可用"); return; }
                    ClipData clip = ClipData.newPlainText("Nexus 加密备份", token);
                    if (Build.VERSION.SDK_INT >= 24) {
                        PersistableBundle extras = new PersistableBundle();
                        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                        clip.getDescription().setExtras(extras);
                    }
                    clipboard.setPrimaryClip(clip);
                    a.toast("已复制加密备份文本");
                }).create();
        track(a, dialog);
    }

    private static void showConfirm(BrowserActivity a, Backup restore) {
        AlertDialog dialog = new AlertDialog.Builder(a, theme(a))
                .setTitle("替换本机浏览器资料？")
                .setMessage("已核验备份：" + restore.counts[0] + " 条历史、" + restore.counts[1] + " 个书签、"
                        + restore.counts[2] + " 个脚本。\n仅替换备份范围内的资料，脚本保持停用。")
                .setNegativeButton("取消", null)
                .setPositiveButton("替换并恢复", (d, which) -> {
                    if (a.overlay != d || a.isFinishing() || a.isDestroyed()) return;
                    apply(a, restore);
                    a.toast("浏览器资料已恢复；部分设置在重新打开浏览器后生效");
                }).create();
        track(a, dialog);
    }

    private static void track(BrowserActivity a, AlertDialog dialog) {
        dialog.setOnDismissListener(d -> { if (a.overlay == dialog) a.overlay = null; });
        dialog.show();
        a.overlay = dialog;
    }

    private static JSONObject capture(Context app) throws Exception {
        SharedPreferences store = app.getSharedPreferences(Store.PREF, Context.MODE_PRIVATE);
        JSONObject root = new JSONObject();
        int chars = 0;
        for (String key : KEYS) {
            String value = store.getString(key, "[]");
            if (value == null || value.length() > MAX_JSON_BYTES - chars) {
                throw new BackupException("备份范围内的数据超过 256 KiB");
            }
            chars += value.length();
            root.put(key, parse(value));
        }
        root.put("dark", Prefs.isDark(app));
        root.put("engine", Prefs.getEngine(app));
        root.put("ads", Prefs.adsOn(app));
        validate(root);
        return root;
    }

    private static void apply(BrowserActivity a, Backup backup) {
        SharedPreferences.Editor editor = a.getSharedPreferences(Store.PREF, Context.MODE_PRIVATE).edit();
        for (int i = 0; i < KEYS.length; i++) editor.putString(KEYS[i], backup.arrays[i]);
        Prefs.setScriptsOn(a, false);
        editor.apply();
        Prefs.setDark(a, backup.dark);
        Prefs.setEngine(a, backup.engine);
        Prefs.setAdsOn(a, backup.ads);
        a.engine = backup.engine;
    }

    private static String encrypt(JSONObject root, char[] secret) throws Exception {
        byte[] payload = root.toString().getBytes(StandardCharsets.UTF_8);
        byte[] header = new byte[HEADER_BYTES];
        new SecureRandom().nextBytes(header);
        try {
            if (payload.length > MAX_JSON_BYTES) throw new BackupException("备份范围内的数据超过 256 KiB");
            byte[] sealed = cipher(Cipher.ENCRYPT_MODE, header, secret).doFinal(payload);
            byte[] blob = Arrays.copyOf(header, HEADER_BYTES + sealed.length);
            System.arraycopy(sealed, 0, blob, HEADER_BYTES, sealed.length);
            return PREFIX + Base64.encodeToString(blob, Base64.NO_WRAP);
        } finally {
            Arrays.fill(payload, (byte) 0);
        }
    }

    private static Backup decrypt(String token, char[] secret) throws Exception {
        if (!token.startsWith(PREFIX) || token.length() > MAX_TOKEN_CHARS) throw new GeneralSecurityException();
        String encoded = token.substring(PREFIX.length());
        byte[] blob = Base64.decode(encoded, Base64.NO_WRAP);
        if (blob.length < HEADER_BYTES + TAG_BYTES || blob.length > HEADER_BYTES + TAG_BYTES + MAX_JSON_BYTES
                || !Base64.encodeToString(blob, Base64.NO_WRAP).equals(encoded)) {
            throw new GeneralSecurityException();
        }
        byte[] header = Arrays.copyOf(blob, HEADER_BYTES);
        byte[] data = cipher(Cipher.DECRYPT_MODE, header, secret).doFinal(blob, HEADER_BYTES, blob.length - HEADER_BYTES);
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();
            Object parsed = parse(text);
            if (!(parsed instanceof JSONObject)) throw invalid();
            return validate((JSONObject) parsed);
        } finally {
            Arrays.fill(data, (byte) 0);
        }
    }

    private static Cipher cipher(int mode, byte[] header, char[] secret) throws Exception {
        ByteBuffer utf8 = StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(secret));
        byte[] password = new byte[utf8.remaining()];
        utf8.get(password);
        if (utf8.hasArray()) Arrays.fill(utf8.array(), (byte) 0);
        byte[] key = null;
        try {
            key = deriveKey(password, header);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, header, SALT_BYTES, IV_BYTES));
            cipher.updateAAD(PREFIX.getBytes(StandardCharsets.US_ASCII));
            cipher.updateAAD(header);
            return cipher;
        } finally {
            Arrays.fill(password, (byte) 0);
            if (key != null) Arrays.fill(key, (byte) 0);
        }
    }

    // PBKDF2-HMAC-SHA-256, one 32-byte block. Mac is available on API 21, unlike
    // the provider's PBKDF2WithHmacSHA256 SecretKeyFactory on some older releases.
    private static byte[] deriveKey(byte[] password, byte[] header) throws GeneralSecurityException {
        Mac hmac = Mac.getInstance("HmacSHA256");
        hmac.init(new SecretKeySpec(password, "HmacSHA256"));
        byte[] saltAndIndex = Arrays.copyOf(header, SALT_BYTES + 4);
        Arrays.fill(saltAndIndex, SALT_BYTES, saltAndIndex.length, (byte) 0);
        saltAndIndex[saltAndIndex.length - 1] = 1;
        byte[] u = hmac.doFinal(saltAndIndex);
        byte[] result = u.clone();
        try {
            for (int i = 1; i < ITERATIONS; i++) {
                hmac.update(u);
                hmac.doFinal(u, 0);
                for (int j = 0; j < result.length; j++) result[j] ^= u[j];
            }
            return result;
        } finally {
            Arrays.fill(u, (byte) 0);
        }
    }

    private static Object parse(String text) throws Exception {
        // All permitted structures fit within root object -> array -> record object.
        // Check nesting before Android's recursive JSON parser handles untrusted content.
        int depth = 0;
        boolean quoted = false;
        boolean escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (quoted) {
                if (escaped) escaped = false;
                else if (ch == '\\') escaped = true;
                else if (ch == '"') quoted = false;
            } else if (ch == '"') quoted = true;
            else if (ch == '[' || ch == '{') { if (++depth > 3) throw invalid(); }
            else if (ch == ']' || ch == '}') { if (--depth < 0) throw invalid(); }
            else if (ch == '\'' || ch == '/' || ch == '#') throw invalid();
        }
        if (quoted || depth != 0) throw invalid();
        try {
            JSONTokener tokener = new JSONTokener(text);
            Object parsed = tokener.nextValue();
            if (tokener.nextClean() != 0) throw invalid();
            return parsed;
        } catch (JSONException e) {
            throw invalid();
        }
    }

    private static Backup validate(JSONObject root) throws Exception {
        if (root.length() != 6 || !(root.opt("dark") instanceof Boolean) || !(root.opt("ads") instanceof Boolean)) {
            throw invalid();
        }
        Backup backup = new Backup();
        backup.dark = (Boolean) root.opt("dark");
        backup.ads = (Boolean) root.opt("ads");
        backup.engine = string(root, "engine", 16);
        if (!"bing".equals(backup.engine) && !"baidu".equals(backup.engine)) throw invalid();
        for (int i = 0; i < KEYS.length; i++) {
            JSONArray source = root.optJSONArray(KEYS[i]);
            if (source == null || source.length() > (i == 0 ? Store.MAX_HISTORY : i == 1 ? 2000 : 200)) throw invalid();
            JSONArray clean = new JSONArray();
            for (int j = 0; j < source.length(); j++) {
                JSONObject item = source.optJSONObject(j);
                if (item == null || item.length() != 3) throw invalid();
                JSONObject copy = new JSONObject();
                Object timestamp = item.opt("ts");
                if (!(timestamp instanceof Long) && !(timestamp instanceof Integer)) throw invalid();
                long time = ((Number) timestamp).longValue();
                if (time < 0 || time > 253402300799999L) throw invalid();
                copy.put("ts", time);
                if (i == 2) {
                    copy.put("n", string(item, "n", 1024));
                    copy.put("c", string(item, "c", 64 * 1024));
                } else {
                    String url = string(item, "u", 8192);
                    String scheme = Uri.parse(url).getScheme();
                    if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)
                            && !"file".equalsIgnoreCase(scheme)) throw invalid();
                    copy.put("u", url);
                    copy.put("t", string(item, "t", 4096));
                }
                clean.put(copy);
            }
            backup.arrays[i] = clean.toString();
            backup.counts[i] = clean.length();
        }
        return backup;
    }

    private static String string(JSONObject json, String key, int max) throws BackupException {
        Object value = json.opt(key);
        if (!(value instanceof String) || ((String) value).length() > max) throw invalid();
        return (String) value;
    }

    private static BackupException invalid() {
        return new BackupException("备份资料的格式或大小不符合要求，请检查版本与内容");
    }

    private static final class Backup {
        final String[] arrays = new String[KEYS.length];
        final int[] counts = new int[KEYS.length];
        boolean dark;
        boolean ads;
        String engine;
    }

    private static final class BackupException extends Exception {
        BackupException(String message) { super(message); }
    }
}
