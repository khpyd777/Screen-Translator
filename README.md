# 屏幕实时翻译器（Screen Translator）

Android 原生 Kotlin 屏幕翻译应用。通过可自由移动、缩放的悬浮区域识别屏幕内英文或日文，并将简体中文译文覆盖回对应文字位置。

当前版本：**v1.3.5**（versionCode 10）

## v1.3.5 更新

- **Liquid Glass 主界面**：重新设计全部选项和卡片布局，采用深色半透明玻璃面板、细亮边、柔和渐变反射、圆角分层和更清楚的状态层级。
- **悬浮框位置标签**：把“调整位置”改为贴合翻译框右上边缘的短矩形控制条，不再使用长椭圆造型；右下角保留缩放手柄。
- **拖动不再被刷新打断**：两秒截屏时仅隐藏译文层，不再隐藏位置控制条；翻译层重绘不会销毁或重置拖动控件。缩放时位置标签也会跟随框体调整。
- **离线下载改用官方 Translator API**：使用 `Translator.downloadModelIfNeeded()` 下载英文→中文、日文→中文所需模型，并用 `RemoteModelManager` 检查设备中的中文和日语模型状态。
- **下载前网络诊断**：先检查 Android 是否识别到已验证的互联网连接；无网络或网络未验证时立即显示原因。
- **下载等待有上限**：每个模型最多等待 2 分钟，成功后再次验证是否安装；失败、超时会显示可操作的错误原因，不再无限显示“正在下载”。
- **不再伪造下载百分比**：ML Kit Android 翻译模型下载任务没有提供可直接用于应用界面的真实字节百分比/速度回调，因此界面显示当前模型阶段和任务状态，而不显示虚假的进度数字。

## 使用步骤

1. 安装 APK，允许“显示在其他应用上层”。
2. 选择在线或离线翻译。首次离线使用时，点击“下载中文 + 日语模型”。
3. 下载前请确认当前网络在 Android 设置中显示为可访问互联网；Wi-Fi 或移动数据均可。
4. 点击开始翻译，并允许系统屏幕录制。
5. 拖动翻译框右上边缘的“调整位置”控制条移动区域；拖动右下角箭头调整识别范围。
6. 在主界面调整译文透明度，或使用暂停、继续和停止控制。

## 离线模型说明

英语模型是 ML Kit 内置模型。离线英文→中文和日文→中文需要中文目标模型与日语源模型。它们由 ML Kit 按需下载并安装，应用不能把这些模型当作公开 ZIP 文件直接写入 APK。

本应用采用 Google 官方 Android 翻译 API 的 `downloadModelIfNeeded()`，并在下载前检查 Android 网络连通性。ML Kit Android API 不提供可用于显示真实下载字节速度的进度回调；因此本应用显示模型下载阶段，单个模型等待超过 2 分钟会停止并给出原因。

官方文档：
- https://developers.google.com/ml-kit/language/translation/android
- https://developers.google.com/android/reference/com/google/mlkit/nl/translate/Translator
- https://developers.google.com/android/reference/com/google/mlkit/common/model/RemoteModelManager

若设备长期无法连通 Google 模型服务，即使浏览器能打开普通网页，ML Kit 的模型请求也可能超时。可检查 Google Play 服务是否启用/更新、VPN/私人 DNS、数据节省模式和当前网络限制。应用不会使用来历不明的模型直链。

## 在线 / 离线模式

在线模式需要网络，当前依次尝试 Google 公共翻译端点和 MyMemory；公共服务可能限流。离线模式只使用已安装的本地 ML Kit 模型。首次下载需要联网，完成后可离线运行。

## GitHub Actions 构建

提交到 `main` 分支后会自动运行 **Build Android APK**。构建成功后，在对应 Actions 运行记录的 Artifacts 中下载 `ScreenTranslator-debug-apk`。

## 技术限制

Android 悬浮窗不能直接修改其他应用的真实像素。项目通过屏幕截图、OCR 坐标、背景颜色采样和独立悬浮文字层模拟原位覆盖。复杂纹理背景无法保证无痕。2 秒是目标扫描节奏；当当前翻译轮次尚未完成时会跳过新帧，避免并发轮次互相覆盖，因此网络慢时实际刷新可能延后。
