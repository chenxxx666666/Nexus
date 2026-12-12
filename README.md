# Nexus 浏览器

Nexus 是一个在 AI 协助下开发的 Android 浏览器。从桌面起始页演进而来，首页包含大时钟、搜索和可整理的快捷卡片，网页在应用内打开。

## 下载与安装

在仓库的 [Releases](../../releases) 页面查看发布版本。Nexus 1.19 支持 Android 5.0 及以上；独立无痕窗口需要 Android 9 或以上。安装官方发布的 APK 时，如手机提示，请为打开安装包的应用允许安装未知来源应用。从已签名的旧版升级，直接覆盖安装即可。

<details>
<summary>首页预览（浅色 / 深色）</summary>

<img src="shots/clock-119-light.png" alt="浅色首页" width="260"> <img src="shots/clock-119-dark.png" alt="深色首页" width="260">

截图使用桌面浏览器按手机尺寸渲染。
</details>

## 主要功能

- 首页：时钟与中文日期、百度／必应搜索、可编辑的快捷卡片、浅色与深色模式。
- 浏览：多标签、独立无痕窗口、下载中心、书签和浏览历史。
- 页面工具：查找、朗读、离线保存、分享、翻译、打印或另存 PDF。
- 扫码：相机和相册识别，链接在应用内打开，Wi-Fi 二维码交由系统处理，具体行为因 Android 版本而异。

## 在 Windows 构建 APK

安装 JDK 并设置 `JAVA_HOME`。用 Android SDK Manager 安装 `platforms;android-34`、`build-tools;34.0.0` 和 `build-tools;35.0.0`，将它们分别复制或链接到脚本预期的位置：

| SDK 组件 | 项目内的路径 |
| --- | --- |
| Android 34 平台 | `_sdk/platform/android-34/` |
| Build-tools 34.0.0 | `_sdk/buildtools/android-14/` |
| Build-tools 35.0.0 | `_sdk/bt35/` |

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\build-apk.ps1
```

输出为 `dist/Nexus.apk`。首次本地构建会生成自己的签名，和官方 APK 的签名不同；如需从官方旧版直接升级，请使用官方发布的 APK。签名密钥、SDK、构建输出和个人数据均不随源码提交。首页的网页版本位于 `app/`；使用 HTTPS 或 localhost 提供服务可开启 PWA，Android 原生功能仅在 APK 中可用。

## 致谢

菜单分组参考了 [Median Browser 2.4.0](https://github.com/bi-box/Median/tree/2.4.0)。扫码依赖 [ZXing](https://github.com/zxing/zxing)，详情见 [第三方许可](THIRD-PARTY-NOTICES.md)。
