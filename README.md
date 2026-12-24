# 屏幕翻译器（Screen Translator）

Android Kotlin 屏幕翻译应用。仅保留在线翻译，支持英文→简体中文与日文→简体中文。

当前主要版本：**v3.0.1**（versionCode 301）

v3.0.0 将原 Glasmio 特别版的悬浮框玻璃三角按键正式作为主要版本使用。此版本使用正式应用包名 `com.screentranslator.app`，可直接覆盖升级原正式版；原 `special/glasmio-3.0.0` 分支保留为最初特别版存档。v3.0.1 修正全屏透传窗口的设备透明度阈值与按键触摸窗口同步。

## 运行要求

- 最低 Android 版本：Android 14（API 34）。
- 编译环境：JDK 21、Gradle 9.6.0、Android SDK 37.1。

## 功能

- 只使用在线翻译，Google 轻量翻译接口优先，MyMemory 作为备用；网络请求失败时会在画面不变的情况下自动重试最多 3 次。
- 主界面继续使用 Glasmio 0.1.7 液态玻璃框架。
- 悬浮翻译框中心完全透明，外框只绘制一条收在边界内的半透明细线。
- 左上移动键和右下缩放键使用 Glasmio GlassSurface 与 GlassPressHighlight；只有两个三角按键使用玻璃材质，外框仍为原生单线。
- 三角按键缩短并调整贴框外角弧度，使其更贴合外框圆角；透明触摸区域与可见三角形采用相同几何比例。
- 移动和缩放时，玻璃按键视觉随框体实时变化；手势结束并完成实际布局后，再同步两个纯透明触摸窗口的位置，避免中途移动正在接收事件的窗口。
- 全屏不可触摸窗口按设备实时报告的遮挡透明度阈值设置 alpha；两个输入专用触摸窗口保持完全透明，避免组合透明度导致系统阻断整屏触摸。
- 移动/缩放启动阈值采用 Android 系统触摸阈值，减少轻微手指抖动被误判为拖动。
- 不修改 OCR、语言识别、英文／日文→简体中文翻译、译文排版和显示逻辑。

## 使用步骤

1. 安装 APK，允许“显示在其他应用上层”。
2. 选择英文或日文作为原文语言。
3. 确保手机有网络连接。
4. 点击“开始实时翻译”，并允许系统屏幕录制。
5. 拖动左上角圆角玻璃三角形移动翻译框；拖动右下角三角形调整大小。
6. 使用“译文白底覆盖透明度”滑杆调整译文下方白色背景的可见度。

## GitHub Actions 构建

仅提交到 `main` 分支会自动运行 Build Android APK。构建使用 JDK 21、Gradle 9.6.0 与 Android SDK 37.1，并且必须使用仓库中配置的长期 Release 签名密钥。缺少任一签名 Secret 时构建会直接失败，不会生成未签名或临时 Debug APK。

在 GitHub 仓库 Settings → Secrets and variables → Actions 中配置以下 Repository secrets：

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

正式包始终使用同一长期签名密钥；不要把 JKS 或密码提交到仓库。

## 桌面图标

桌面图标原始素材位于 `app/src/main/res/drawable-nodpi/ic_launcher.png`。
