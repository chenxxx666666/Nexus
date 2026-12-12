package com.nexus.start;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiNetworkSuggestion;
import android.os.Build;
import android.os.PersistableBundle;
import android.provider.Settings;
import android.widget.Toast;

import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Routes scans from both the start page and the in-app browser. */
final class ScanRouter {
    private static final int REQ_ADD_WIFI = 1004;

    interface UrlOpener {
        void open(String url);
    }

    private final Activity activity;
    private final UrlOpener opener;
    private final String engine;
    private WifiCode pendingWifi;

    ScanRouter(MainActivity activity) {
        this(activity, url -> activity.openInBrowser(url, null));
    }

    ScanRouter(Activity activity, UrlOpener opener) {
        this(activity, opener, null);
    }

    ScanRouter(Activity activity, UrlOpener opener, String engine) {
        this.activity = activity;
        this.opener = opener;
        this.engine = engine;
    }

    void route(String raw) {
        if (raw == null || raw.trim().isEmpty()) return;
        String text = raw.trim();
        int start = 0;
        while (start < raw.length() && raw.charAt(start) <= ' ') start++;
        if (raw.regionMatches(true, start, "WIFI:", 0, 5)) {
            WifiCode network = parseWifi(raw.substring(start + 5));
            if (network == null) {
                new AlertDialog.Builder(activity)
                        .setTitle("Wi-Fi 二维码信息不完整")
                        .setMessage("可在系统 WLAN 设置中手动选择网络。")
                        .setPositiveButton("打开 WLAN 设置", (d, w) -> openWifiSettings())
                        .setNegativeButton("取消", null)
                        .show();
            } else {
                showWifi(network);
            }
            return;
        }

        String url = resolveWebUrl(text);
        if (url != null) {
            opener.open(url);
            return;
        }

        String scheme = Uri.parse(text).getScheme();
        if (scheme != null) scheme = scheme.toLowerCase(Locale.ROOT);
        String action = null;
        if ("tel".equals(scheme)) action = Intent.ACTION_DIAL;
        else if ("mailto".equals(scheme) || "sms".equals(scheme) || "smsto".equals(scheme)) {
            action = Intent.ACTION_SENDTO;
        } else if ("geo".equals(scheme) || "otpauth".equals(scheme)) {
            action = Intent.ACTION_VIEW;
        }
        if (action != null) {
            final Intent intent = new Intent(action, Uri.parse(text).normalizeScheme());
            new AlertDialog.Builder(activity)
                    .setTitle("使用系统应用打开？")
                    .setMessage("otpauth".equals(scheme) ? "请使用验证器应用导入此账号。" : excerpt(text))
                    .setPositiveButton("打开", (d, w) -> {
                        if (!tryStart(intent)) toast("未找到可打开此内容的应用");
                    })
                    .setNeutralButton("复制", (d, w) -> copy(raw, "扫码内容", "otpauth".equals(intent.getScheme())))
                    .setNegativeButton("取消", null)
                    .show();
            return;
        }

        new AlertDialog.Builder(activity)
                .setTitle("扫码结果")
                .setMessage(excerpt(raw))
                .setPositiveButton("搜索", (d, w) -> {
                    String selectedEngine = engine == null ? Prefs.getEngine(activity) : engine;
                    String base = "bing".equals(selectedEngine)
                            ? "https://www.bing.com/search?q=" : "https://www.baidu.com/s?wd=";
                    opener.open(base + Uri.encode(text));
                })
                .setNeutralButton("复制", (d, w) -> copy(raw, "扫码内容", false))
                .setNegativeButton("取消", null)
                .show();
    }

    /** Only navigable HTTP(S) addresses or recognizable scheme-less web hosts. */
    static String resolveWebUrl(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        boolean explicit = lower.startsWith("http://") || lower.startsWith("https://");
        String supplied = explicit ? text : text.startsWith("//") ? "https:" + text : "https://" + text;
        try {
            URI url = new URI(supplied);
            String authority = url.getRawAuthority();
            if (authority == null || authority.indexOf('@') >= 0 || authority.indexOf('%') >= 0) return null;
            if (authority.startsWith("[")) {
                return url.getHost() != null && url.getPort() <= 65535
                        ? url.getScheme().toLowerCase(Locale.ROOT) + ":" + url.getRawSchemeSpecificPart()
                                + (url.getRawFragment() == null ? "" : "#" + url.getRawFragment())
                        : null;
            }
            int colon = authority.indexOf(':');
            String host = colon < 0 ? authority : authority.substring(0, colon);
            String port = colon < 0 ? "" : authority.substring(colon + 1);
            if (colon >= 0 && (!port.matches("[0-9]{1,5}") || Integer.parseInt(port) > 65535)) return null;
            host = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES);
            String labels = host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
            if (!labels.matches("(?i)[a-z0-9-]+(?:\\.[a-z0-9-]+)*")) return null;
            boolean dottedNumbers = labels.matches("[0-9]+(?:\\.[0-9]+)+");
            if (dottedNumbers) {
                String[] octets = labels.split("\\.");
                if (octets.length != 4) return null;
                for (String octet : octets) {
                    if (octet.length() > 3 || Integer.parseInt(octet) > 255) return null;
                }
            } else if (!explicit && !labels.equalsIgnoreCase("localhost")
                    && !labels.matches("(?i).+\\.(?:[a-z]{2,63}|xn--[a-z0-9-]+)")) {
                return null;
            }
            return url.getScheme().toLowerCase(Locale.ROOT) + "://" + host
                    + (colon < 0 ? "" : ":" + port) + url.getRawPath()
                    + (url.getRawQuery() == null ? "" : "?" + url.getRawQuery())
                    + (url.getRawFragment() == null ? "" : "#" + url.getRawFragment());
        } catch (URISyntaxException | IllegalArgumentException ignored) {
            return null;
        }
    }

    private enum Security { OPEN, WEP, WPA, SAE, UNSUPPORTED }

    static final class WifiCode {
        final String ssid;
        final String password;
        final boolean hidden;
        final Security security;
        final String type;

        WifiCode(String ssid, String password, boolean hidden, Security security, String type) {
            this.ssid = ssid;
            this.password = password;
            this.hidden = hidden;
            this.security = security;
            this.type = type;
        }
    }

    /** Backslash escapes separators; whitespace and commas within a field are significant. */
    static WifiCode parseWifi(String body) {
        Map<String, String> fields = new LinkedHashMap<>();
        StringBuilder part = new StringBuilder();
        String key = null;
        boolean escaped = false;
        for (int i = 0; i < body.length(); i++) {
            char next = body.charAt(i);
            if (escaped) {
                part.append(next);
                escaped = false;
            } else if (next == '\\') {
                escaped = true;
            } else if (next == ';') {
                if (key != null && !fields.containsKey(key)) fields.put(key, part.toString());
                key = null;
                part.setLength(0);
            } else if (next == ':' && key == null) {
                key = part.toString().trim().toUpperCase(Locale.ROOT);
                part.setLength(0);
            } else {
                part.append(next);
            }
        }
        if (escaped) return null;
        if (key != null && !fields.containsKey(key)) fields.put(key, part.toString());
        String ssid = fields.get("S");
        if (ssid == null || ssid.isEmpty()) return null;
        String password = fields.containsKey("P") ? fields.get("P") : "";
        String type = fields.containsKey("T") ? fields.get("T").trim().toUpperCase(Locale.ROOT) : "";
        Security security;
        switch (type) {
            case "": security = password.isEmpty() ? Security.OPEN : Security.WPA; break;
            case "NOPASS": security = Security.OPEN; break;
            case "WEP": security = Security.WEP; break;
            case "WPA": case "WPA2": case "WPA-PSK": case "WPA2-PSK":
                security = Security.WPA; break;
            case "SAE": case "WPA3": case "WPA3-SAE":
                security = Security.SAE; break;
            default: security = Security.UNSUPPORTED; break;
        }
        if ((security == Security.WPA || security == Security.WEP || security == Security.SAE)
                && password.isEmpty()) security = Security.UNSUPPORTED;
        return new WifiCode(ssid, password, "true".equalsIgnoreCase(fields.get("H")), security, type);
    }

    private void showWifi(WifiCode code) {
        boolean canAdd = code.security != Security.UNSUPPORTED
                && (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? code.security != Security.WEP
                    : Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && code.security != Security.SAE);
        if (!canAdd) {
            showWifiSettings(code);
            return;
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity)
                .setTitle("加入 Wi-Fi 网络")
                .setMessage(wifiLabel(code))
                .setPositiveButton("加入网络", (d, w) -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        if (!tryAddWifiInSettings(code)) showWifiSettings(code);
                    } else if (!tryJoinLegacy(code)) {
                        showWifiSettings(code);
                    }
                })
                .setNegativeButton("取消", null);
        if (!code.password.isEmpty()) {
            dialog.setNeutralButton("复制密码", (d, w) -> copyWifiPassword(code));
        }
        dialog.show();
    }

    private static String wifiLabel(WifiCode code) {
        String security = code.security == Security.OPEN ? "开放网络（无密码）"
                : code.type.isEmpty() ? "需要密码" : "加密类型：" + excerpt(code.type);
        return "网络名称：" + excerpt(code.ssid) + "\n" + security + (code.hidden ? "\n隐藏网络" : "");
    }

    private boolean tryAddWifiInSettings(WifiCode code) {
        // Unlike an app-scoped network request, this hands off to Settings to save a device-wide network.
        try {
            WifiNetworkSuggestion.Builder builder = new WifiNetworkSuggestion.Builder()
                    .setSsid(code.ssid).setIsHiddenSsid(code.hidden);
            if (code.security == Security.WPA) builder.setWpa2Passphrase(code.password);
            if (code.security == Security.SAE) builder.setWpa3Passphrase(code.password);
            ArrayList<WifiNetworkSuggestion> networks = new ArrayList<>();
            networks.add(builder.build());
            Intent intent = new Intent(Settings.ACTION_WIFI_ADD_NETWORKS);
            intent.putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, networks);
            pendingWifi = code;
            activity.startActivityForResult(intent, REQ_ADD_WIFI);
            return true;
        } catch (RuntimeException ignored) {
            pendingWifi = null;
            return false;
        }
    }

    boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_ADD_WIFI) return false;
        WifiCode code = pendingWifi;
        pendingWifi = null;
        if (resultCode == Activity.RESULT_OK) {
            ArrayList<Integer> results = data == null ? null
                    : data.getIntegerArrayListExtra(Settings.EXTRA_WIFI_NETWORK_RESULT_LIST);
            if (results == null || results.isEmpty()) {
                toast("请在 WLAN 设置中确认连接状态");
            } else if (results.get(0) != null && results.get(0) == Settings.ADD_WIFI_RESULT_SUCCESS) {
                toast("网络已保存，连接状态以系统 WLAN 为准");
            } else if (results.get(0) != null && results.get(0) == Settings.ADD_WIFI_RESULT_ALREADY_EXISTS) {
                toast("网络已保存，可在 WLAN 中选择连接");
            } else if (code != null) {
                showWifiSettings(code);
            } else {
                toast("添加失败，请在 WLAN 设置中手动连接");
            }
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    private boolean tryJoinLegacy(WifiCode code) {
        try {
            WifiManager wifi = (WifiManager) activity.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wifi == null || !wifi.isWifiEnabled()) return false;
            WifiConfiguration network = new WifiConfiguration();
            network.SSID = quoteWifi(code.ssid);
            network.hiddenSSID = code.hidden;
            if (code.security == Security.OPEN) {
                network.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
            } else if (code.security == Security.WEP) {
                network.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
                network.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.OPEN);
                network.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.SHARED);
                network.wepTxKeyIndex = 0;
                network.wepKeys[0] = code.password.matches("(?i)(?:[0-9a-f]{10}|[0-9a-f]{26}|[0-9a-f]{58})")
                        ? code.password : quoteWifi(code.password);
            } else {
                network.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.WPA_PSK);
                network.preSharedKey = code.password.matches("(?i)[0-9a-f]{64}")
                        ? code.password : quoteWifi(code.password);
            }
            int id = wifi.addNetwork(network);
            if (id < 0 || !wifi.enableNetwork(id, true)) return false;
            toast("已请求连接，请在 WLAN 中查看连接状态");
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static String quoteWifi(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private void showWifiSettings(WifiCode code) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity)
                .setTitle("在系统 WLAN 中加入")
                .setMessage(wifiLabel(code) + "\n\n请在 WLAN 中选择此网络；隐藏网络需手动添加。")
                .setPositiveButton("打开 WLAN 设置", (d, w) -> openWifiSettings())
                .setNegativeButton("取消", null);
        if (!code.password.isEmpty()) {
            dialog.setNeutralButton("复制密码并打开设置", (d, w) -> {
                copyWifiPassword(code);
                openWifiSettings();
            });
        }
        dialog.show();
    }

    private void copyWifiPassword(WifiCode code) {
        copy(code.password, "Wi-Fi 密码", true);
    }

    private void openWifiSettings() {
        if (!tryStart(new Intent(Settings.ACTION_WIFI_SETTINGS)) && !tryStart(new Intent(Settings.ACTION_SETTINGS))) {
            toast("请手动打开系统 WLAN 设置");
        }
    }

    private boolean tryStart(Intent intent) {
        try {
            activity.startActivity(intent);
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private void copy(String text, String label, boolean sensitive) {
        try {
            ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard == null) {
                toast("剪贴板不可用");
                return;
            }
            ClipData clip = ClipData.newPlainText(label, text);
            if (sensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                PersistableBundle extras = new PersistableBundle();
                extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                clip.getDescription().setExtras(extras);
            }
            clipboard.setPrimaryClip(clip);
            toast("已复制" + label);
        } catch (RuntimeException ignored) {
            toast("复制失败");
        }
    }

    private static String excerpt(String text) {
        return text.length() > 500 ? text.substring(0, 500) + "…" : text;
    }

    private void toast(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
    }
}
