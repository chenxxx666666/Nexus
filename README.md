# Nexus 浏览器

Nexus 是一个在 AI 协助下开发的 Android 浏览器。从桌面起始页演进而来，首页包含大时钟、搜索和可整理的快捷卡片，网页在应用内打开。

## 下载与安装

在仓库的 [Releases](../../releases) 页面下载 `Nexus.apk`。Nexus 1.22 支持 Android 5.0 及以上；独立无痕窗口需要 Android 9 或以上。安装官方发布的 APK 时，如手机提示，请为打开安装包的应用允许安装未知来源应用。从同签名的旧版升级，直接覆盖安装即可。

## 1.22 更新

- 首页右下角菜单和浏览记录直接在当前首页弹出。返回一次即可收起面板，搜索词和卡片位置保留。
- 快捷卡片采用四列新布局，按列使用蓝、红、橙、黑。已自定义的列表保持不变，右上角「更多」中的「恢复默认快捷方式」可切换到新布局。
- 搜索箭头与悬浮菜单采用浅蓝渐变、细边和高光，深色模式下使用深蓝底色。
- 快捷卡片根据屏幕高度自动调整行高。常见竖屏下四行固定，第五行也能放下时继续固定，超出可用空间才滚动。

<img src="shots/home-122-light.png" alt="浅色首页" width="240"> <img src="shots/home-122-dark.png" alt="深色首页" width="240">

## 1.21 更新

- **时钟**：浅色模式用淡蓝数字、细蓝边和柔和阴影，日期与星期在下方居中显示。深色模式保留白色数字。
- **卡片颜色**：点首页右上角的铅笔，再点任意卡片，在「卡片颜色」里选择红、黑、蓝或橙。标题旁的图标实时预览效果，点「保存」生效。添加新卡片时也能选色。
- **自动配色**：旧卡片保留原来的颜色。手选颜色跟随卡片保存，改名、换网址或通过首页备份恢复都不会丢失。选「自动」可恢复按网址配色。

<details>
<summary>首页预览（浅色 / 深色 / 卡片颜色）</summary>

<img src="shots/home-121-light.png" alt="浅色时钟" width="240"> <img src="shots/home-121-dark.png" alt="深色首页" width="240"> <img src="shots/home-121-color.png" alt="选择快捷卡片颜色" width="240">

截图使用桌面浏览器按手机尺寸渲染，以 18:41 为例。应用显示设备当前时间。
</details>

## 1.20 更新

- **快捷搜索**：输入卡片名称或域名，直接点选最多三条本地匹配结果。外接键盘可用上下键选择、回车打开。
- **卡片整理**：长按后不必松手就能拖动，靠近屏幕边缘自动滚动。误删后可点「撤销」。
- **首页偏好**：右上角「更多」新增「紧凑布局」和「减少首页动效」，下次打开保留选择。底部面板可拖动顶部把手向下收起。
- **标签页**：点浏览器工具栏的数字切换标签，长按数字新建。恢复会话时先加载当前网页，其余标签在首次切换时加载。
- **过渡与响应**：优化页面进出、标签切换和菜单动画，加载进度条不再挤动网页。浏览历史在后台整理，下载列表跳过未变化的刷新。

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

构建时可用 `-SdkRoot` 和 `-SigningKeyStore` 指定已有 SDK 目录和签名文件。中间产物放在 `dist/apk-work/`，不会清空 `dist/build/`。

## 首页回归测试

在装有 Node.js、Playwright 和 Chromium 的环境运行 `node tools/test-home.cjs`。也可将环境变量 `BROWSER_PATH` 指向已有的 Chrome 或 Edge 可执行文件。测试模拟手机触控和原生桥接，覆盖拖动排序、删除撤销、面板返回、搜索、偏好保存及长列表；原生 WebView 的帧率和手感需在设备上验证。

## 致谢

菜单分组参考了 [Median Browser 2.4.0](https://github.com/bi-box/Median/tree/2.4.0)。扫码依赖 [ZXing](https://github.com/zxing/zxing)，首页使用 [Lucide](https://lucide.dev/) 图标，详情见 [第三方许可](THIRD-PARTY-NOTICES.md)。
