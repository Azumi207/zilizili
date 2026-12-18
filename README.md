# 噼里啪啦 · Android 原生版 (ReplayRadioAndroid)

基于 [DcC176/replay-radio](https://github.com/DcC176/replay-radio) 的核心架构与算法，使用 **Kotlin + Jetpack Compose + Media3 (ExoPlayer)** 从零复刻的纯原生安卓客户端。

相比原仓库内置的 Chaquopy（内嵌 Python 3.11 + WebView）方案，本版本彻底去掉了 Python 运行时与本地 HTTP 代理进程，体积更轻、启动更快，并补齐了安卓原生后台播放、锁屏媒体控制、横屏全屏与画中画（PiP）体验。

## 核心功能

- **24 小时回放电台**：完整复刻原版确定性循环时钟公式 `position = ((now - epoch) + drift) mod cycleLength`（`epoch = 2026-09-25 00:00 UTC+8`），随时打开精准对齐当前场次与秒数，支持一键「回到实时直播进度」。
- **主播探测与多频道管理**：输入 B 站 UID、个人主页链接或直播间链接，自动识别主播并发现「直播回放 / 录播」合集或系列；支持添加多位主播、自定义频道名与 8 种动态渐变主题色。
- **实时直播间与原生弹幕**：优先走 B 站 v2 接口拉取原生 HLS/fMP4 直播流（回退 FLV），内置原生 OkHttp WebSocket 二进制弹幕客户端（含 WBI 签名、zlib 解压、SC/礼物/人气解析），登录后可直接发弹幕互动。
- **节目单（24H / 72H / 全循环）**：实时推演未来播映时间表，点击任一场直接跳转播放。
- **歌单导入与连播**：粘贴任意包含 BV 号的 B 站链接，自动识别合集或多 P 整张导入并支持连续播放。
- **监控室**：汇总已添加主播与（登录后）关注列表的实时开播状态，支持 1/2 列切换，点一下直进直播间。
- **B 站扫码登录**：内置 ZXing 生成官方扫码登录二维码，自动轮询并提取 `SESSDATA` 与 `bili_jct` 存入本机 DataStore，解锁 1080P 画质与发弹幕。
- **原生后台播放与画中画**：基于 Media3 `MediaSessionService` 前台服务 + 系统通知栏媒体控制，息屏不断播；切出应用自动进入画中画（PiP）。

## 如何编译 APK

### 方式一：GitHub Actions 云端自动打包（推荐，无需本机装环境）

项目已内置 `.github/workflows/build-apk.yml`：
1. 在 GitHub 新建一个仓库并将 `ReplayRadioAndroid` 目录推送到 `main` 分支。
2. 打开仓库的 **Actions → Build Android APK**，等待约 2~4 分钟。
3. 在运行结果的 **Artifacts** 中下载 `ReplayRadio-Android-Debug-APK`，解压后即可在手机安装。

### 方式二：本机 Android Studio 编译

1. 安装 **Android Studio**（自带 JDK 17 与 Android SDK 35）。
2. 选择 **Open** 打开 `ReplayRadioAndroid` 目录，等待 Gradle 8.9 同步完成。
3. 点击 **Build → Build Bundle(s) / APK(s) → Build APK(s)**。
