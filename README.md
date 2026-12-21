# 屏幕实时翻译器（Screen Translator）

Android 原生 Kotlin 项目。第一版实现屏幕录制授权、可拖动/缩放的自由悬浮框、OCR 文字识别、英文/日文到简体中文的 ML Kit 离线翻译，以及 GitHub Actions 自动构建 Debug APK。

## 构建

- Android Studio：打开项目根目录，等待 Gradle Sync，运行 `:app:assembleDebug`。
- GitHub：上传整个项目到仓库，在 Actions 中运行 `Build Android APK`。构建完成后下载 `ScreenTranslator-debug-apk` artifact。

## 使用

1. 安装 APK，允许“显示在其他应用上层”。
2. 点击“开始翻译”，允许系统屏幕录制。
3. 在其他应用上拖动蓝色翻译框顶部移动；拖动右下角调整大小。
4. 暂停、继续和停止可在主界面操作。

## 重要限制与后续工作

- Android 的 MediaProjection 会显示系统录屏提示，且部分安全窗口/DRM 内容无法读取。
- 覆盖层是在 OCR 文字区域绘制浅色底和中文，并非真正修改底层应用画面；背景复杂时可能看得到遮盖痕迹。
- 在线模式使用 MyMemory 公共翻译接口（有请求频率和服务可用性限制）；网络不可用或接口失败时自动回退到 ML Kit 离线模型。不要将其视为高 SLA 商用接口。
- OCR 采用英文/日文双识别器的结果比较策略，复杂混合语言、竖排日文、动态游戏画面和低帧率场景仍需进一步优化。
- 当前为首个可扩展版本，需在真实设备上验证 Android 版本、厂商悬浮窗行为和性能后再发布正式版。


## GitHub Actions 工作流位置
确保文件位于 `.github/workflows/build-apk.yml`。推送到 main/master 或在 Actions 中手动运行即可触发编译。
