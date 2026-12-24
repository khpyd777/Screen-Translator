# 屏幕翻译器 Glasmio 特别版（Screen Translator Glasmio Edition）

这是与正式版并行安装的独立特别版，基于 v2.7.2 建立于分支 `special/glasmio-3.0.0`。此分支不会合并或覆盖正式版 `main`。

当前版本：**v3.0.0**（versionCode 300）

特别版使用独立 applicationId：`com.screentranslator.app.glasmio`，因此可以与正式版 `com.screentranslator.app` 同时安装。主界面继续使用 Glasmio；悬浮翻译框保留原生透明边框，左上移动和右下缩放三角按键单独使用 Glasmio GlassSurface 与按压高光。

基础移动／缩放及 v2.7.2 的屏幕绝对坐标同步、OCR、语言识别和在线翻译流程均沿用分支起点。该版本专门用于验证 Glasmio 悬浮窗口材质与 Compose 生命周期，不代表已通过实机稳定性验证。

## 构建

- Android applicationId：`com.screentranslator.app.glasmio`
- versionName：`3.0.0`
- versionCode：`300`
- 分支：`special/glasmio-3.0.0`
- 最低 Android：14（API 34）
- 构建：JDK 21、Gradle 9.6.0、Android SDK 37.1
- Release 使用仓库现有永久签名 secrets。

