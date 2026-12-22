# 屏幕实时翻译器（Screen Translator）

Android 原生 Kotlin 屏幕翻译应用。通过可自由移动、缩放的悬浮区域识别屏幕内英文或日文，并将简体中文译文覆盖回对应文字位置。

当前版本：**v1.5.0**（versionCode 16）

## v1.5.0 更新

- **水流玻璃主界面**：重做首页信息层级与卡片布局，使用漂移水光、圆润玻璃面和自绘裁切按钮；交互控件不再叠加 Material 方形底板。
- **高频变化检测**：每 100 毫秒轻量采样一次选框画面（理论约 10 次/秒），只在画面变化时进行 OCR；不再使用固定 1 秒或 12 秒的周期性全量识别。
- **文字变化判断**：将 OCR 的文本、语言和段落位置组成签名；背景动画变化但识别文字与位置未变时，跳过重复翻译。
- **降低采样开销**：未变化时直接从 ImageReader 像素缓冲区采样，不创建整屏 Bitmap；只有检测到变化后才裁切图片并运行 OCR。
- **离线安装后实测**：通过官方 Translator downloadModelIfNeeded() 安装所需模型，确认模型状态后，实际执行英语→中文和日语→中文测试句。两个方向都返回有效中文才标记离线可用。
- **保留实际错误**：展示连接类型、系统联网验证状态、Google Play 服务版本及下载/试译的异常链，便于定位设备上的失败原因。

## 使用步骤

1. 安装 APK，允许“显示在其他应用上层”。
2. 首次使用离线模式时，点击“安装并测试离线模型”。应用会下载后执行英译中、日译中两项本地试译。
3. 两项测试均通过后，离线模式才会标记可用；若失败，状态区域会保留实际错误信息。
4. 点击开始翻译，并允许系统屏幕录制。
5. 左上角眼睛 /“调整位置”控件用于移动翻译框；右下角手柄用于改变识别范围。
6. 主界面可调整译文透明度，也可暂停、继续或停止。

## 离线模型说明

英语源语言模型由 ML Kit 内置。日语→中文需要日语源模型和中文目标模型。ML Kit Android 翻译只提供动态模型下载路径，下载与管理必须通过 ML Kit 的 Translator / RemoteModelManager API 完成；它不提供将任意外部 ZIP 文件手动导入其模型仓库的接口。因此本版本没有伪造“导入 ZIP”功能，而是在设备端下载后立即执行双语试译验证。官方文档说明翻译模型约 30 MB，建议使用稳定网络。若下载失败，界面会显示底层错误、网络状态和 Google Play 服务版本。

官方文档：
- https://developers.google.com/ml-kit/language/translation/android
- https://developers.google.com/android/reference/com/google/mlkit/common/model/RemoteModelManager
- https://developers.google.com/ml-kit/tips/installation-paths

## 高频识别的实际行为

- 画面采样频率目标约 10 Hz（每秒 10 次），不是每秒做 10 次完整 OCR。
- OCR 只在画面采样值变化时启动；相同文字与位置会被签名比对，背景变化不重复翻译。
- OCR / 翻译任务尚未结束时会跳过新帧，避免多个识别轮次互相覆盖。因此快速连续变化时，实际识别速度仍取决于设备 OCR 与翻译耗时。

## 在线 / 离线模式

在线模式需要网络，当前依次尝试 Google 公共翻译端点和 MyMemory；公共服务可能限流。离线模式只使用已安装并通过本地试译的 ML Kit 模型，不会回退到在线接口。

## GitHub Actions 构建

提交到 main 分支后会自动运行 Build Android APK。构建成功后，在对应 Actions 运行记录的 Artifacts 中下载 ScreenTranslator-debug-apk。
