# 屏幕翻译器（Screen Translator）

Android Kotlin 屏幕翻译应用。仅保留在线翻译，支持英文→简体中文与日文→简体中文。

当前开发版本：**v3.1.24**（versionCode 334）  
唯一保留的回退版本：**v3.1.22**（versionCode 332）。

## v3.1.24 在线翻译提速

- 同时在线翻译请求由 4 路提高至 6 路，全局请求仍有并发上限。
- 400 字符分块的长段落改为最多 6 块并行请求，按原文顺序拼回，并保留分块之间的空格／换行。
- 单块请求超时从 9 秒调整为 7.5 秒。
- Google 与 MyMemory 的连接／读取超时收紧，加快网络失败后的回退。
- 增加翻译耗时日志，记录字符数、分块数和本次耗时。
- 不修改 ML Kit OCR、文字分段规则、画面检测频率、横竖屏坐标或悬浮框双层结构及手势。

## 使用要求

- 最低 Android 版本：Android 14（API 34）。
- 编译环境：JDK 21、Gradle 9.6.0、Android SDK 37.1。
- 需要网络连接、悬浮窗权限和屏幕录制授权。
- 在线翻译优先使用 Google Translate，失败时尝试 MyMemory。

## 回退

如 v3.1.24 出现回归，请使用唯一回退版本 v3.1.22。  
[打开 v3.1.22 Release](https://github.com/khpyd777/Screen-Translator/releases/tag/v3.1.22)。
