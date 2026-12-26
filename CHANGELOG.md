## v1.0.1 透明度灵敏度调整与设置精简（versionCode 111）

- 三角按键透明度响应强度提高到原来的 3 倍；边框透明度提高到 2 倍；译文白底覆盖透明度提高到 3 倍。
- 透明度使用有界、单调的全行程响应曲线：保留当前保存值作为中性点，灵敏度在该点达到指定倍数；滑杆 0 对应完全透明、1 对应完全不透明，不会提前进入零值平台。
- 删除“液态玻璃透明度”调节项及其动态状态；液态玻璃外观固定保留原默认 85% 透明度。
- 边框透明度只影响最外侧边框；三角按键透明度独立控制左上角移动和右下角缩放按键。
- “开始实时翻译”和“关闭”通过 GlasmioToolbarContactRow 与分离式 ToolbarActionGroup 实现动态接触融合：静止分开时是两个独立玻璃轮廓，按压形变使其靠近时边缘平滑融合，距离拉开后恢复独立；点击区域和按压反馈始终各自独立。
- OCR、在线翻译、全屏捕获和悬浮框移动／缩放手势逻辑未改动。
- versionName 1.0.1，versionCode 111；最低 Android 15（API 35）。

## v1.1.12 Glasmio 相邻融合与透明度调节增强（versionCode 112）

- 使用 Glasmio 0.1.7 的 GlasmioToolbarActionGroup（Merged）将“开始实时翻译”和“关闭”合并为相邻共享材质的玻璃操作组，点击区域仍然独立。
- 顶部大标题随当前页面切换，分别显示“主页”“调节”“关于”。
- “当前状态”及其上方的“关闭翻译框可在顶上状态栏中关闭。”提示仅显示于主页。
- 关于页将 Glasmio 标题改为“液态玻璃使用于Glasmio。”，并增加“点击前往”按钮，链接至 Glasmio 官方 GitHub 项目。
- 三个透明度调节控件改为围绕启动时已保存的设置值提供 1.8 倍响应；保持已有偏好值和启动外观，显示值反映实际生效透明度。
- 保留 OCR、在线翻译、画面定时复查、全屏捕获、悬浮框移动／缩放与后台服务实现，不修改服务/OCR/翻译源文件。
- versionName 1.1.12，versionCode 112；最低 Android 15（API 35）。

## v1.1.11 Glasmio 液态玻璃界面（versionCode 111）

- 基于用户提供的 Glasmio 源码，接入 Glasmio 0.1.7 原生 Liquid Glass Compose 控件。
- 将外观切换、开始／关闭、定时复查开关、语言分段选择和后台保护操作统一改为 Glasmio 控件；保留现有三条 Glasmio 滑块。
- 主界面整理为“主页 / 调节 / 关于”三个页签，采用 Glasmio 原生液态玻璃底部导航栏。
- 保留 v1.1.10 的 OCR、段落处理、在线翻译、全屏捕获、画面定时复查、悬浮框移动／缩放和横竖屏服务逻辑，不修改翻译与后台服务算法。
- versionName 1.1.11，versionCode 111；最低 Android 15（API 35）。

## v1.1.10（versionCode 110）

- 完整恢复 v3.1.34 的源码与功能基线。
- 在主界面新增“画面定时复查”开关，默认开启；横屏每 8 秒、竖屏每 12 秒进行额外复查。
- 关闭开关只停用定时深度复查；40ms（约 25Hz）普通画面变化检测继续运行，真实画面变化仍会触发 OCR 与在线翻译。
- 保留 v3.1.34 的 OCR、段落处理、译文显示、横竖屏适配、边框、移动和缩放实现；不带入 v3.1.35 之后的其他代码修改。
- 应用版本名称改为 1.1.10，versionCode 改为 110；最低系统版本保持 Android 15（API 35）。

## v3.1.34 译文显示稳定性修复（versionCode 344）

- 将译文 View key 改为语言＋标准化原文＋重复项序号，移除坐标依赖；OCR 坐标轻微抖动时复用相同 TextView，只更新其布局位置。
- 原文内容变化改为逐项清理失效标签，保留当前 OCR 结果中仍然存在的未变化译文，不再无条件清空整个译文层。
- 渐进翻译清理时使用完整 OCR 候选集合计算保留标签，避免尚未返回翻译结果的项目被误当成过期标签。
- 只在实际 z-order 不一致时调整译文 View 层级，避免每轮渲染反复调用 bringChildToFront。
- 新增翻译标签稳定身份及重复相同文字区分的单元测试。
- 保留 v3.1.33 双 OCR 和翻译调度；不修改竖屏／横屏方向、坐标映射、边框大小调整、移动或缩放实现。

## v3.1.33 双 OCR 全屏段落结构判断（versionCode 343）

- 在现有框内 OCR 之外增加一次性全屏结构 OCR；框内 OCR 仍然是唯一翻译内容来源，全屏 OCR 只分析文本块、换行和行文字长度。
- 全屏分析由框内 OCR 的原文内容签名触发：首次识别或文字内容真正变化时执行一次；文字不变、只改变位置时复用已缓存的结构提示。
- 对全屏识别到的多行长段落，框内匹配内容使用整段作为一个翻译单位，不再按句号／标点拆句；短标题和独立 UI 单词维持分开。
- 使用每行实质文字长度辅助过滤短菜单项目，避免把一排按钮标签误判为文章段落。
- 增加英文／日文长段落、短菜单标题、独立单词及整屏文本匹配的单元测试。
- 全屏 OCR 失败时使用原有框内分段流程继续翻译。
- 不修改竖屏／横屏方向分流、坐标映射、边框绘制、移动／缩放处理，也不更换原 OCR 识别器或在线翻译服务。

## v3.1.32 原文内容检测与译文位置同步（versionCode 342）

- 保留 40ms（25Hz）轻量画面采样与 120ms 稳定截图等待；采样、OCR 和在线翻译分离，网络请求不会阻塞画面变化检测。
- 将识别签名改为仅比较语言和标准化原文内容，排除屏幕坐标与 OCR 返回顺序；相同文字滚动／移动时只更新译文位置，不重复翻译。
- 原文内容确认改变后立即清除旧译文，再显示当前内容已有的缓存译文并异步翻译未命中的文字。
- 翻译进行期间继续使用最新一轮 OCR 坐标渲染结果，避免翻译完成时把译文画回旧位置；缓存译文刷新时同步清理旧位置标签。
- Google 首轮请求增加独立 2 秒上限，失败或超时后立即尝试 MyMemory；保留 MyMemory 原连接／读取阈值、6 路并发和每段 7.5 秒整体上限。
- 不修改竖屏／横屏方向分流、截图坐标换算、边框绘制、边框移动或缩放实现，也不修改 OCR 识别器和语言分段逻辑。

## v3.1.31 在线翻译连接复用与白底贴字（versionCode 341）

- 在线翻译改用共享 OkHttp 连接池，复用 Google／MyMemory 的网络连接，减少连续翻译多段短文字时反复建立连接的额外等待。
- 固定保留 6 路请求并发、Google 优先／MyMemory 备用流程和既有超时阈值；不采用动态扩容或更短的整体请求超时。
- 横屏与竖屏的译文标签均改为按译文文字实际测量宽高自适应，最大宽度仍受自由框剩余空间限制，不再强制填满原文段落宽度／高度。
- 译文白底内边距由 6dp／4dp 缩小至四边 1dp，使背景更贴近文字边缘。
- 不修改 OCR 识别器、英文／日文识别和分段、翻译文本、横竖屏坐标换算或悬浮框移动／缩放逻辑。

## v3.1.30 译文刷新防闪烁（versionCode 340）

- OCR 确认源文字变化时，不再立即清空整页旧译文；上一轮已完成的标签会持续显示，新的段落译文返回后逐项覆盖。
- 增加译文标签的延迟清理策略：只有当前识别结果的译文全部就绪后才移除过期标签；缓存立即完整命中时仍会立即完成替换。
- 优化增量显示：仅在文字、字号、背景、宽度或位置确实变化时更新 TextView，避免每段网络请求完成后重复设置整页标签及布局参数。
- 将周期性深度扫描间隔从横屏 2 秒／竖屏 5 秒调整为横屏 8 秒／竖屏 12 秒；真实可见画面变化仍使用原有快速检测。
- 保留 v3.1.29 的方向快照、截图同步和横竖屏处理；不修改 OCR 识别器、文字分段、在线翻译引擎、请求并发、坐标换算或悬浮框移动／缩放逻辑。

## v3.1.29 横竖屏自动分流与旋转期间截图保护（versionCode 339）

- 新增统一屏幕方向分流层，根据当前物理显示尺寸自动选择竖屏或横屏处理路径，不再依赖翻译服务启动时的方向。
- 每张截图绑定不可变方向快照，包含显示方向、显示尺寸、截图缓冲区尺寸、显示旋转角度和几何版本号；截图处理、横屏旋转及译文布局全程使用同一快照。
- 屏幕尺寸／方向变化或截图缓冲区尚未同步时，作废旧帧并自动重新获取；竖屏等待旧横屏缓冲区替换后再继续 OCR。
- 横屏保留设备自然竖屏缓冲区的兼容路径，但只在显示旋转角度确认为 90°／270° 时执行旋转归一化。
- 增加方向检测、过期快照、截图缓冲区切换和横屏自然方向缓冲区的单元测试。
- 以 v3.1.27 为代码基线；不修改 OCR 引擎、识别语言、文字分段、在线翻译接口与并发、译文布局规则、悬浮框边框及移动／缩放手势。

## v3.1.27 横屏在线翻译稳定性与三角按钮修正（versionCode 337）

- 保留连续翻译工作队列与长文本连续分块，不再按整批任务等待慢请求。
- 在线请求恢复 v3.1.25 已验证的 HttpURLConnection 实现、连接／读取超时及固定最多 6 路并发，撤销 v3.1.26 新增的 OkHttp 整体请求短超时和 4～8 路动态扩容，降低较慢网络下整段译文失败的概率。
- 三角按钮改为单层半透明渐变玻璃面与单一外轮廓，不再使用会产生内部弧形高光的 GlassSurface 材质层；保留圆角三角形、贴边位置和按压缩放。
- 不改动 OCR 识别器、英文／日文分段、横竖屏截图裁剪与坐标换算、译文布局、稳定截图等待和移动／缩放触控逻辑。

## v3.1.26 翻译队列与网络连接提速（versionCode 336）

- 候选译文改为持续工作队列，最多 8 个段落工作线程持续取任务；不再按每 32 段等待整批全部完成后才启动下一批，哪段先完成就先显示哪段。
- 同一轮识别中，按语言和标准化空白后的原文去重；相同文字只请求一次，译文会回填到屏幕上每个对应位置。
- 跨识别帧的译文缓存也使用相同的空白规范化键，减少重复网络请求；保留英文／日文来源隔离和原文大小写。
- 网络请求统一改用共享 OkHttp 客户端，启用连接池复用，Google 与 MyMemory 请求可重用 keep-alive 连接。
- 增加动态请求并发控制：初始 6 路，稳定快速成功后逐步升至最多 8 路；失败或耗时较长时自动降至最低 4 路。不会强制中断正在执行的请求。
- 长段落分块也改为持续队列工作线程，结果按原文块顺序拼接；不再等待慢块完成后才开始下一批。
- 新增缓存键和动态并发策略单元测试。
- 保持原有 400 字符分块规则、Google 优先／MyMemory 备用、网络超时阈值和翻译失败重试。
- 不修改 OCR 识别器、英文／日文识别与分段规则、120ms 稳定截图等待、横竖屏截图坐标、译文定位布局、悬浮框双层结构及移动／缩放手势。

## v3.1.25 代码维护与边缘布局保护（versionCode 335）

- 修正译文标签宽度计算：无论横屏或竖屏，标签宽度都不会超过自由框右侧剩余区域，避免靠近右边缘的文字产生越界背景。
- 删除确认未使用的旧版悬浮框绘制、文字背景取色和主界面按钮辅助代码；保留仍被 OCR、翻译和界面实际引用的工具函数。
- 补充 .gitignore，避免本地 Gradle 缓存、构建输出、本机 SDK 路径及签名文件被误提交。
- GitHub Actions 清理 Artifact 时只处理名称以 ScreenTranslator 开头的本项目文件，避免误删其他工作流的 Artifact。
- 正式 APK 上传前增加独立 apksigner 验证，检查 Release APK 签名是否有效并输出证书摘要。
- 增加译文宽度边界单元测试；更新主页面版本标识。
- 不修改 OCR 识别器、英文／日文分段规则、在线翻译请求行为、横竖屏截图坐标、悬浮框双层结构、边框外观及拖动／缩放手势。

## v3.1.24 在线翻译提速（versionCode 334）

- 同时在线翻译请求由 4 路提高至 6 路。
- 长段落按最多 400 字符分块，块内请求改为并行执行；全局 Semaphore 限制最多 6 个网络请求同时进行，结果按原顺序拼接。
- 拼接译文时保留分块边界处原文的空格和换行，避免相邻英文单词黏连。
- 单个分块的超时上限从 9 秒降至 7.5 秒；Google 连接／读取超时调整为 1.5／1.8 秒，MyMemory 调整为 1.2／1.8 秒。
- 增加单段翻译耗时日志，记录原文字数、分块数和总耗时，方便后续按实际网络表现继续调优。
- 保持 25Hz 画面轻量检测和 120ms 稳定帧等待，不通过增加轮询频率换取速度。
- 不修改 OCR 引擎、英文／日文识别与分段规则、缓存、横竖屏截图坐标、译文布局、悬浮框双层结构、边框、三角按键及移动／缩放手势。

## v3.1.23 翻译流程可靠性更新（versionCode 333）

- 横竖屏增加独立的低频深度复核：横屏维持 2 秒；竖屏每 5 秒复核一次；竖屏裁剪图哈希提高至与横屏相同的 72×48 采样密度。
- OCR 候选不再固定截断到 32 条；全部有效候选进入待翻译列表，在线请求按每批 32 条处理，最多 4 路并行，避免密集画面尾部文字被直接丢弃。
- 在线翻译引擎将超过 400 字符的长文本按句末／短语边界拆分，每块均可尝试 Google 与 MyMemory，所有部分成功后按原顺序合并；任一部分失败则保留重试机制，不显示不完整译文。
- 英文分句、跨 OCR 行句末判断和日文长文本分块均保护小数点、常见缩写与姓名首字母，减少错误拆句或切断数字。
- 竖屏所有译文标签先测量实际高度，再按内容区域底部边界定位；过高时逐步缩小字号。
- 横竖屏连续两次 OCR 为空后均会安排低频自动复核，避免偶发空识别后停止检查。
- 状态通知每次刷新都会保留点击返回主界面的 PendingIntent。
- 主界面在线翻译说明中补充原文会发送给 Google Translate，备用情况下可能发送给 MyMemory。
- 主界面底部版本文字更新为 v3.1.23。
- 新增文字工具单元测试；GitHub Actions 在正式 APK 打包前执行单元测试，并在构建前删除旧 Actions Artifacts，仅保留本次新构建（1 天保留期）。
- 不修改悬浮框双层结构、边框、三角控制按键、移动／缩放手势及其触摸区域。

## v3.1.22 统一横屏 OCR／翻译流程并加强切换应用后的持续运行（versionCode 332）

- 横屏和竖屏使用完全相同的单次 ML Kit OCR、候选分组、缓存与在线翻译请求流程；移除仅横屏触发的对比度二次 OCR 分支。
- 保留横屏必需的截图旋转、自由框裁剪、MediaProjection 缓冲区坐标映射和横屏译文坐标渲染；竖屏截图、坐标及译文显示逻辑不变。
- Android 14+ 屏幕录制授权明确指定整个默认显示屏，不再允许只共享单个应用窗口；切换到其他应用时继续捕获完整显示屏。
- 主界面增加系统电池优化豁免入口；常驻通知可点击返回应用，并显式标记 MediaProjection 前台服务类型。
- 保留 START_NOT_STICKY：MediaProjection 授权令牌与单次会话绑定，进程结束后不能静默复用；若系统或用户终止录屏会话，仍需用户重新授权。
- 不更换 OCR 引擎、在线翻译接口或缓存；不修改横竖屏翻译框外观、边框、移动／缩放与触摸区域。

## v3.1.21 修复段落译文重叠与横屏稀疏 OCR 复核（versionCode 331）

- 同一视觉段落继续按完整句子分别请求在线翻译，但所有句子的译文合并到一个段落显示标签；固定使用原段落宽度，完整返回后保留至少原文段落高度，避免相邻句子标签互相侵入及原文未被白底覆盖的区域断裂。
- 同一段内的句子候选不再因 bounding box 局部重叠而互相去重，避免跨行句子共享一行时漏掉其中一句。
- 横屏首次 OCR 若只识别到 3 行或更少，使用同一个已选 ML Kit 识别器对同尺寸增强对比度的裁剪图进行一次补充识别，并合并原始与补充结果；坐标不缩放，避免引入新的坐标换算误差。
- 独立词汇列表仍分别显示；保留最多 4 路在线翻译并行与逐段返回。
- 不更换 OCR 引擎或版本；不修改在线翻译服务、翻译缓存、横屏截图坐标、竖屏坐标、浮动框边框、移动／缩放和触摸区域。

## v3.1.20 按完整句子并行翻译以改善速度（versionCode 330）

- 英文与日文的连续长段落先按各自的句末标点切分为完整句子请求；跨 OCR 行但尚未结束的句子继续合并，不会按每个 OCR 行或单词拆开。
- 每个句子保留对应原文行与字符范围的估算坐标；多个句子继续使用现有最多 4 路并行翻译、逐段返回与缓存机制。
- 独立词汇列表仍按 v3.1.19 的自动分类逻辑分别翻译；没有句末标点的连贯多行短句仍作为同一个请求。
- 不修改 OCR 引擎、InputImage／截图、识别语言选择、在线翻译接口、网络超时、翻译缓存上限、竖横屏坐标与译文布局、悬浮框及控制按键。

## v3.1.19 自动判断英文／日文段落、句子与独立词汇（versionCode 329）

- 英文：改用主语／限定词、谓语及连接词组合判断句子结构；OCR 将一段文字拆成多行时，符合连续句式的短行会合并翻译，真正的短词汇列表仍保持独立。
- 日文：新增基于助词、常见谓语结尾、假名／汉字组合和行数的句子判断；没有句末标点但连续成句的多行文字会合并，带有明显列表结构的短词条仍分开。
- 对英文和日文分别使用语言规则，不以“每行字符短”作为词汇列表的唯一依据。
- 只调整 OCR 结果之后的候选分组、句子／词汇分类与合并判断；不更换 OCR 引擎，不修改截图／InputImage、识别器初始化、在线翻译接口和缓存。
- 竖屏与横屏截图坐标、译文定位和显示、翻译框外观、边框、移动／缩放、按键及触摸区域保持不变。

## v3.1.18 修正英文短句被拆成单词（versionCode 328）

- 英文短句即使较短、没有句末标点，若 OCR 将其换成 2–4 行且包含常见句子结构词，也会保留为一个译文段落。
- 单行英文只有在单词框之间存在明显大于普通词间距的视觉空隙时才拆为独立词条；常见英文短句保持整句翻译。
- 继续保留真正独立排列的词汇列表分开显示。
- 只调整英文候选分组与拆分判断；不更换 OCR 识别器、不改 InputImage／截图坐标、不改日文分段、在线翻译和译文布局。
- 竖屏显示、横屏坐标、翻译框外观、边框、移动／缩放、按键与触摸区域保持不变。

## v3.1.17 修正横屏底部译文显示不完整（versionCode 327）

- 横屏译文标签先按实际换行宽度测量完整高度，再决定最终显示纵坐标。
- 译文比原文区域更高且靠近屏幕底部时，向上移动到可完整显示的位置；极端窄高区域会逐步缩小字号，避免文字或白底被屏幕底边裁掉。
- 只调整横屏译文标签的测量与显示位置；不更改截图、OCR 识别器、原文候选、文字分段或在线翻译流程。
- 竖屏译文、横竖屏浮动框、边框、移动／缩放、按键和触摸区域保持不变。

## v3.1.16 修正横屏深度复扫计时被持续画面变化重置（versionCode 326）

- 横屏深度复扫计时只在真正执行深度复扫时更新，不再因普通像素变化而重置。
- 光标闪烁、动画或其他持续画面变化不会再无限推迟揭开旧译文层后的清洁截图与 OCR 检查。
- 保留横屏每 2 秒强制深扫、72×48 裁剪哈希与译文缓存机制。
- 不修改 OCR 识别器、InputImage、英文／日文识别与分段规则、在线翻译接口及缓存算法。
- 竖屏截图与译文显示、浮动框、边框、移动／缩放、三角按键和触摸区域全部保持不变。

## v3.1.15 修复横屏只扫描一次及后续内容漏检（versionCode 325）

- 横屏快速截图哈希改为只采样翻译框区域，不再对整张屏幕做稀疏采样，减少框内文字变化未被检测到的情况。
- 横屏 OCR 裁剪区域在归一化后的整帧坐标中保持绝对 left/top，译文仍按该绝对裁剪原点映射回原文位置。
- 横屏裁剪 Bitmap 使用更密集的 72×48 采样哈希；竖屏原有哈希算法不变。
- 新增横屏 2 秒一次的深度复扫，主动揭开旧译文白底后重新检查原文，避免后续内容变化被旧译文层遮住而永远不触发 OCR；相同文字继续复用译文缓存。
- 不修改 OCR 识别器、InputImage、英文／日文识别与分段规则、在线翻译接口。
- 竖屏截图与译文渲染、框体外观、边框、移动／缩放、三角按键及触摸区域保持不变。

## v3.1.14 重做横屏方向归一化与框内 OCR 输入（versionCode 324）

- 横屏截图先从 ImageReader 完整帧还原 Bitmap；若实际缓冲区仍为竖向，则按当前 Display rotation 旋转到横向方向。
- 在归一化后的 Bitmap 坐标系中，根据翻译框真实屏幕位置计算框内区域，再直接裁出框内图像交给原有 ML Kit OCR；不再对整屏 OCR 的逐行边界框做二次筛选。
- 将横屏裁剪在完整归一化截图中的 left/top/width/height 随 OCR 结果传递，译文位置按裁剪原点映射回原屏幕位置。
- OCR 引擎、InputImage.fromBitmap、英文／日文文字分段、在线翻译接口和缓存保持原实现。
- 竖屏截图与译文显示、边框、玻璃按键、移动／缩放、触摸区域和屏幕边界代码保持不变。

## v3.1.13 重做横屏整屏识别与框内译文定位（versionCode 323）

- 横屏改为把当前 MediaProjection 完整截图帧直接送入 OCR，不再先裁剪翻译框区域，避免坐标、缓冲区尺寸或边缘取整错误导致 OCR 收到空白区域。
- OCR 完成后，再按截图帧尺寸与翻译框实际屏幕位置筛选框内文字；框外识别结果不进入在线翻译。
- 横屏译文坐标统一从整屏截图像素映射到物理显示坐标，再映射到译文内容视图局部坐标；截图和显示使用同一份几何元数据。
- 增加横屏整帧尺寸、截图方向、框内 OCR 范围及候选数量日志；通知状态明确显示横屏截图与识别阶段。
- 英文／日文 OCR 引擎、InputImage 识别调用、候选分段规则、在线翻译服务与缓存继续共用原实现，不修改 OCR 算法或翻译算法。
- 竖屏截图、竖屏译文渲染、浮动框、边框、移动／缩放及三角按键代码保持不变。

## v3.1.12 修正横屏截图区域与译文坐标映射（versionCode 322）

- 竖屏截图坐标函数与竖屏译文渲染函数保持 v3.1.11 原样，不改竖屏表现。
- 横屏截图裁剪改用当前实际 Image 帧的宽高，避免缓冲区尺寸缓存与真实截图帧不一致。
- 将横屏裁剪区域原点、显示尺寸、缓冲区尺寸和输出视图实际屏幕范围随截图传递到译文显示阶段。
- 横屏译文坐标按“裁剪像素 → 截图缓冲区 → 物理显示坐标 → 译文输出视图局部坐标”逐轴换算，支持截图边缘裁切及非整数缩放，修正译文相对原文偏移。
- OCR 引擎、InputImage 输入、识别流程、文字分组／分段及在线翻译接口共用原实现，没有修改 OCR 或翻译算法。
- 不改移动、缩放、边框、三角按键、触摸区域和屏幕边界代码。

## v3.1.11 横屏独立坐标与译文布局；主页面操作按钮合并（versionCode 321）

- 竖屏截图坐标与译文显示函数保留 v3.1.10 原实现，不调整竖屏行为。
- 横屏单独将物理屏幕坐标换算为 MediaProjection 截图缓冲区坐标，并按截图裁剪尺寸与译文输出视图尺寸分别换算 X/Y 轴，修正横屏译文位置偏移。
- 横竖屏共用原有 OCR 引擎、文字识别、段落分组／分段及在线翻译流程；没有修改 OCR 与翻译算法。
- 主页面移除底部“暂停”“继续”按钮；“开始实时翻译”置于左侧，“关闭”置于右侧并排显示。

## v3.1.10 以 v3.1.8 为基线修复拖动闪现和触摸位置漂移（versionCode 320）

- 回到 v3.1.8 的翻译与识别流程，不加入“移动时删除译文”功能；拖动和缩放期间保留现有译文，并继续使用 v3.1.8 的暂停截图／OCR／翻译机制。
- 移动过程中只更新译文层与边框层的平移变换，松手后保留最终位置，不再在预览位置与新布局位置之间切换。
- 缩放过程中只更新视觉缩放预览，不在每个触摸事件中重新布局；松手时一次性提交实际宽高，在下一次绘制前复位缩放并重新对齐两个三角触摸窗口，避免译文字体、白底和按钮尺寸被永久拉伸。
- 两个触摸窗口按变换后的实际屏幕位置及提交后的逻辑宽高同步，修正松手后再次点击命中位置偏移。
- 截图区域按缩放后的实际可见宽高换算；不修改 OCR 识别、分段、英文／日文翻译、译文缓存或译文排版。

## v3.1.8 拖动期间冻结截图与识别，松手后再恢复（versionCode 318）

- 移动或缩放按键一按下就暂停截图、OCR 和翻译；拖动期间仅让边框层与译文层同步跟随手指，不重新识别、不隐藏或清除现有译文。
- 修正截图回调顺序：手势暂停优先于待处理的“隐藏译文后获取干净截图”流程，防止旧截图任务在拖动时造成闪现。
- 拖动开始时取消尚未完成的截图、复核和重试任务，并使已经开始的 OCR 结果失效；手势提交与触摸窗口同步完成后才恢复识别。
- 不修改屏幕边界规则、框体样式、三角按键外观和触摸区域，也不修改 OCR 识别／分段算法、英文日文翻译和译文排版。

## v3.1.7 修复悬浮窗口与物理屏幕坐标原点不一致（versionCode 317）

- 明确将全屏悬浮根窗口、左上移动触摸窗口、右下缩放触摸窗口设置为完整显示区域坐标，并允许窗口布局进入显示切口区域。
- 物理屏幕宽高、raw 触摸坐标、根窗口内边距坐标及两个触摸窗口位置统一使用屏幕左上角为原点，修复松手提交后框体可能偏移到顶部边界外的问题。
- 保持竖屏顶部状态栏／挖孔限位、左右与底部物理边缘规则；横屏仍按完整屏幕宽高适配且不做位置限位。
- 仅修正窗口坐标配置，不修改 OCR、英文／日文识别、在线翻译、译文显示、玻璃边框、按键外观或触摸区域。

## v3.1.6 分离横竖屏限位规则（versionCode 316）

- 以 v3.1.2 的源码为功能基准，不叠加 v3.1.3–v3.1.5 的边界实现；版本号递增至 3.1.6 / 316，避免 Android 覆盖安装降级。
- 竖屏只读取顶部状态栏与显示挖孔的顶部安全距离；左右边界直接使用屏幕最左／最右，底部直接使用屏幕最底端。
- 横屏直接按当前方向读取的完整屏幕宽度与高度计算框体尺寸和位置；不再套用状态栏、侧边挖孔、导航栏、圆角或手势区域限位。
- 移动与缩放在 ACTION_UP 时按最后一次手指坐标提交，避免只使用上一帧 MOVE 坐标。
- 不改动 OCR、英文／日文识别与在线翻译核心、译文排版和显示、玻璃边框、三角按键外观及触摸区域。

## v3.1.2 修正横屏框体可用区域计算（versionCode 312）

- 横屏框体限位不再把系统边缘手势避让区当作实体屏幕边界，避免框体过早停住并留下额外空隙。
- 仍按系统栏、显示刘海和屏幕圆角计算实际安全区域。
- 首次横屏显示及旋转进入横屏时，等系统返回当前方向的安全区域后，再计算框体尺寸和居中位置，避免沿用竖屏或旧方向的边界数据。
- 不改动两个三角按键的触摸区域、拖动算法、视觉样式、OCR 与翻译流程。

## v3.1.1 修复横屏安全边界更新时两个控制按键失灵（versionCode 311）

- 将系统 WindowInsets 的边界计算与悬浮框布局更新分离；不再在系统派发 Insets 的同一轮里调用 WindowManager 更新窗口。
- 边界变化后延后应用框体限位，并等待控制层完成新布局，再同步移动键和缩放键的独立触摸窗口。
- 若边界更新发生在按键手势期间，先保持当前触摸窗口不动，手势结束后再应用限位，避免中断当前触摸序列。
- 保留横屏系统栏、刘海、手势区与圆角边界自动检测；竖屏几何、OCR、翻译方向、译文样式和按键外观不变。

## v3.1.0 横屏安全边界自动识别并减少拖动闪现（versionCode 310）

- 不再固定隐藏译文层 64ms；隐藏后等待 View 完成绘制，再在 MediaProjection 的下一张干净帧到达时立即恢复译文层，保留干净 OCR 截图，不再固定空白等待。
- 读取系统窗口实际提供的系统栏、显示刘海、系统手势／强制手势区域与屏幕圆角信息，自动计算横屏安全矩形。
- 横屏初始框体位置、拖动边界和缩放最大范围统一受设备安全矩形限制；系统方向或安全边缘变化后重新计算并校正框体。
- 竖屏原有大小、位置和 24dp 底部留白保持不变。
- 不修改 OCR 候选规则、英文／日文→简体中文翻译接口、译文样式、边框外观和三角按键命中路径。

## v3.0.9 修复横屏 OCR 偶发空白、短句拆词与底部留白（versionCode 309）

- 将悬浮框屏幕坐标按当前 MediaProjection 实际输出尺寸换算为截图坐标，避免显示尺寸与截图缓冲区尺寸不一致时裁剪到错误区域。
- 横屏连续两次没有 OCR 候选后，清除旧译文并定时重新打开截图检测，避免静态画面一直停留在空白状态；英文和日文共用此复扫流程。
- 收紧英文／日文按文字间距拆分候选的条件：需要多个明显大于普通字间距的视觉空隙才拆分，减少把正常短句拆成单词。
- 横屏拖动和缩放不再预留底部 24dp 空间，可将框体移到屏幕底边；竖屏保留原有 24dp 安全间距。
- 在线翻译失败后持续自动重试，间隔依次延长并封顶 30 秒，避免临时网络故障后静态画面长期没有译文。
- 不修改 OCR 引擎、语言方向、翻译接口、译文样式、按键外观与命中路径、v3.0.8 的旋转后触摸窗口同步修复和永久 Release 签名。

## v3.0.8 修复横屏切换后控制按键触摸区域不同步（versionCode 308）

- 屏幕方向切换后，等待控制层完成新布局，再于绘制前同步两个独立按键触摸窗口，避免在布局更新前读取旧坐标导致按键视觉位置与实际触摸区域错位。
- 不改变横竖屏框体尺寸策略、三角按键外观与圆角命中路径、OCR、英文／日文→简体中文翻译、译文显示、边框透明度和永久 Release 签名。

## v3.0.7 恢复 v3.0.5 翻译流程并新增悬浮框透明度（versionCode 307）

- 将屏幕采样与清洁帧截图、手势期间暂停识别、OCR 候选处理、翻译任务调度、译文坐标与渲染恢复到 v3.0.5 的原始实现；不沿用 v3.0.6 对移动／缩放期间持续 OCR、翻译及译文动态映射的改动。
- 保留 v3.0.5 的内容层／边框控制层分离、移动缩放预览与布局提交处理。
- 新增独立的悬浮框边框透明度设置，默认 40%；外框与两个玻璃三角按键共用同一透明度，滑杆越往右越透明。
- 边框透明度不影响译文白底覆盖透明度、OCR、英文／日文→简体中文翻译和在线翻译接口。

## v3.0.6 移动／缩放时持续翻译并移除截图闪烁等待（versionCode 306）

- 移除 120ms 画面稳定等待与隐藏译文层后再等待 64ms 的截图流程；直接将用于画面变化检测的同一帧交给 OCR，避免截图阶段切换悬浮层可见状态。
- 移动／缩放手势期间不再暂停画面采样、OCR 与翻译；开始手势时只作废旧位置的处理中任务，并立即重新开放识别。
- 手势期间的识别签名不再依赖不断变化的裁剪坐标，避免同一段文字因框体移动而反复取消在线翻译。
- 缩放预览时按内容层实时 scale 计算截图区域；译文坐标依据截图时的屏幕位置与当前内容层变换映射，保持译文跟随两层框体。
- 手势期间保留已有译文，避免 OCR 暂时未识别到文字时清空整个译文层；手势完成后重新检查最终位置。
- 保留英文／日文 OCR 引擎、在线翻译接口、语言方向、现有译文样式和永久 Release 签名配置。

## v3.0.5 修复移动／缩放松手后的画面跳位（versionCode 305）

- 修正移动／缩放手势结束时的提交顺序：先写入新的布局边界，但暂时保留手势预览用的 translation／scale。
- 将两层预览变换的清除移动到新布局完成后的 OnPreDraw 回调；在同一绘制帧内清除变换、恢复内容层与边框层的最终几何，并重新同步两个按键触摸窗口。
- 触摸窗口位置同步改为在预览变换清除后执行，避免使用旧位置或叠加后的临时位置。
- 不修改横屏尺寸策略、按键命中范围、OCR、语言识别、英文／日文→简体中文翻译、译文布局和永久 Release 签名配置。

## v3.0.4 横屏适配与三角控制范围收窄（versionCode 304）

- 新增统一悬浮框几何计算：横屏使用安全可用高度的 76%，宽度保持屏幕可用宽度的 84%，水平和垂直居中；竖屏沿用原先 84% 宽、46% 高及原位置策略。
- 初次启动和设备从竖屏／横屏切换时使用同一套几何参数，旋转后同步更新译文内容层、边框控制层与两个角落触摸窗口。
- 将两个触摸窗口从 48dp 方框缩小到与 64dp 玻璃按键内 42% 三角形可见范围相符的约 28.4dp 边界。
- 触摸命中检测复用可见按键的边缘内缩、12dp 外角圆弧和4dp内侧圆角路径，不再把整个矩形窗口当成有效按键区域。
- 按压高光位置映射回原 64dp 玻璃视觉按键，保持手指位置与玻璃反馈一致。
- 不修改 OCR、识别、英文／日文→简体中文翻译、译文布局、双层职责、移动／缩放手势算法与永久 Release 签名配置。

## v3.0.3 玻璃按键轮廓与三角长度修正（versionCode 303）

- 移除 Glasmio GlassSurface 外层重复的 Compose `.clip(shape)`；玻璃材质本身已经按相同 shape 裁切，避免重复抗锯齿边缘形成内侧额外弧线。
- 将边框与玻璃按键外角统一为 12dp 圆角及 1.5dp 边线内缩，玻璃按键外角与最外层边框重合，不再出现平行的第二道内弧。
- 将三角形沿边长度从容器的 56% 缩短至 42%；两个内侧尖端保留较小的 4dp 圆角，外侧贴框圆角保持 12dp。
- 仅修改悬浮框玻璃按键的形状、裁切与边框几何常量；不修改移动／缩放手势、双层结构、触摸窗口、OCR、识别、英文／日文→简体中文翻译和永久 Release 签名配置。

## v3.0.2 分离译文内容层与边框控制层（versionCode 302）

- 将翻译内容层与边框控制层拆为两个独立同级视图：内容层仅包含译文输出；边框层仅负责原生外框、Glasmio 玻璃三角视觉及移动／缩放控制。
- 移动和缩放触摸监听只安装在边框控制层对应的两个角落输入目标上；翻译内容层不处理任何移动或缩放手势。
- 边框移动／缩放时，控制层作为几何来源，译文内容层被动镜像相同的 translation、scale、位置和尺寸。
- 拖动期间不移动正在接收当前 MotionEvent 的小型输入窗口，避免中途取消手势；松手后等两层完成实际布局，再从边框控制层的屏幕绝对坐标同步两个输入窗口，确保下一次触摸命中正确位置。
- 两个可触摸输入窗口恢复为非零 alpha 并缩小为 48dp；全屏视觉窗口继续遵守系统遮挡透明度阈值。
- 保留 Glasmio 按压反馈、三角形外观、OCR、识别、英文／日文→简体中文翻译和永久 Release 签名配置。

## v3.0.1 触摸穿透与手柄同步修复（versionCode 301）

- 修正全屏 `FLAG_NOT_TOUCHABLE` 悬浮窗口固定使用 `alpha=0.78` 的问题；Android 12+ 改为读取设备 `InputManager.getMaximumObscuringOpacityForTouch()`，并留出透明度余量，避免设备阈值较低时底层应用全屏触摸被系统拦截。
- 左上与右下透明触摸窗口改为 `alpha=0` 的输入专用窗口；玻璃三角形仍由全屏视觉层中的 Glasmio 绘制，避免多层窗口透明度叠加。
- 恢复触摸 View 的非 clickable 状态，移除无实际点击动作的 `performClick()` 调用；移动和缩放手势仍由自定义触摸监听处理。
- 移动／缩放结束后，等外框下一次真实布局完成，再读取屏幕绝对坐标同步两个触摸窗口，避免在布局尚未完成时读取旧坐标。
- OCR、语言识别、英文／日文→简体中文翻译、译文布局与永久 Release 签名配置不变。

## v3.0.0 Glasmio 主版本（versionCode 300）

- 将 Glasmio 特别版的悬浮框方案提升为主要版本，正式 applicationId 恢复为 `com.screentranslator.app`，可覆盖升级原正式版；版本号为 3.0.0，versionCode 为 300。
- 保留 Glasmio GlassSurface 与 GlassPressHighlight 作为左上移动键和右下缩放键的材质与按压反馈；外框仍使用原生 Canvas 单线绘制。
- 缩短三角形沿边长度，并加大贴框外角圆弧；可见三角形与透明触摸命中区域使用同一比例。
- 移动和缩放改用 Android 系统触摸阈值；手势期间不再移动正在接收触摸事件的 WindowManager 控件窗口，手势结束后再按外框实际屏幕坐标同步两个触摸窗口。
- 普通轻点会执行标准 performClick；拖动仍由原生透明触摸窗口处理。
- 不修改 OCR、语言识别、英文／日文→简体中文翻译、译文布局、长期 Release 签名配置。

## v3.0.0 Glasmio 特别版分支初始记录（versionCode 300）

- 从正式版 v2.7.2 的 main 提交 `47f89e6a0b5e79cf50f02942c036c89203cd89b4` 单独复制到分支 `special/glasmio-3.0.0`；不修改或覆盖 main。
- 左上移动键和右下缩放键恢复使用 Glasmio GlassSurface、圆角三角裁切及 GlassPressHighlight 按压反馈。
- 外框单线继续使用原生 Android Canvas 绘制；两个独立原生触摸窗口继续负责拖动与缩放事件。
- 保留 v2.7.2 按屏幕绝对坐标同步两个触摸窗口的实现。
- 使用独立 applicationId `com.screentranslator.app.glasmio`，可与正式版同时安装；不修改 OCR、语言识别、英文／日文→中文翻译逻辑。
- Android versionName 为 3.0.0，versionCode 为 300。

## v2.7.2 (versionCode 68)

- 修复上一版移动时按键向左偏移的问题：移动和缩放预览不再把外框局部布局坐标当作全屏坐标；每帧直接读取外框 View 的 getLocationOnScreen()，以屏幕绝对坐标更新两个独立触摸窗口。
- 初始定位、移动预览、缩放预览、手势结束和屏幕旋转统一使用外框实测屏幕位置；三角形与外框角落继续共用相同的 12dp 圆角弧线和边线中心。
- 不修改 OCR、语言识别、英文／日文→中文翻译、译文布局、应用包名或长期 Release 签名配置。
- Android versionName 更新为 2.7.2，versionCode 更新至 68。

## v2.7.1 (versionCode 67)

- 修复移动翻译框时两个角落按键的触摸窗口滞后：移动和缩放预览期间，每个 MOVE 事件都按外框实际位置更新 WindowManager 控件窗口，使可见三角形和触摸区域同步跟随。
- 三角形尖角改为与外框 12dp 圆角边框共用同一条四分之一圆弧，并统一 1.5dp 边线中心位置；按压缩放以角点为固定锚点。
- 保持原有移动、缩放计算方式；不修改 OCR、语言识别、英文／日文→中文翻译、译文布局、应用包名或长期 Release 签名配置。
- Android versionName 更新为 2.7.1，versionCode 更新至 67。

## v2.7.0 (versionCode 66)

- 从 v2.6.0 稳定基线重新制作悬浮框控制柄：玻璃三角形由原生 Android View 绘制并接收触摸，不再把 ComposeView 嵌入独立控制窗口。
- 左上角移动柄与右下角缩放柄使用同一套圆角三角形几何；触摸范围跟随可见三角形并留有小幅容差，按压时显示柔和扩散高光。
- 外框改为原生 Canvas 单线绘制，线条完全收在边界内；外框随翻译层硬件移动／缩放变换实时更新，中心保持透明。
- 仅调整悬浮框外观与拖动／缩放触摸控件；不修改 OCR、语言识别、英文／日文→中文翻译、译文布局、应用包名或长期 Release 签名配置。
- Android versionName 更新为 2.7.0，versionCode 更新至 66。

## v2.6.0 (versionCode 65)

- 边框改为与翻译框外层同尺寸的单条半透明边线，移除外扩、模糊层、泛光和渐变；中心完全透明。
- 左上角移动键与右下角缩放键改为 Glasmio GlassSurface，并以圆润三角形自定义 Shape 裁切材质与按压高光；不采样屏幕截图、不使用圆形底座或内部图标。
- 透明触摸窗口保持固定尺寸，不再做非等比缩放；按压反馈由对应三角玻璃面驱动。触摸窗口设为非模态，避免拦截窗口外触摸。
- 设置页滑块在非拖动数值跳转时使用弹性过渡；手指拖动时即时跟手，百分比显示同步动画。
- 不修改 OCR、语言识别、翻译调用、译文布局与包名；Android versionName 更新为 2.6.0，versionCode 更新至 65。

## v2.5.0 (versionCode 64)

- 移除角落三角按钮的屏幕截图贴图采样，避免底层画面被拉伸成斜纹；按钮本体只绘制为圆润三角形半透明玻璃，不包含圆形底座或内部图标。
- 边框取消背景镜像／折射采样，中心保持完全透明；只保留最外侧单圈边线，并在同一路径上增加未被裁掉的柔和泛光。
- 移除仅供边框装饰的屏幕截图采样流程；拖动／缩放期间仍暂停 OCR，保留原有移动、缩放、OCR、翻译与译文布局。
- Android versionName 更新为 2.5.0，versionCode 更新至 64；保持包名与长期 Release 签名配置不变。

## v2.4.0 (versionCode 63)

- 移除角落控件中的圆形玻璃底座与内部图标，改为真正的圆角三角形按钮本体；两条直角边贴合边框角落，斜边朝向翻译框内部。
- 边框改为中心完全透明的单圈细边，移除会产生镜像感的背景折射；在同一条边缘下增加柔和泛光，不再绘制额外内框。
- 三角按钮从底层屏幕背景取样并保持原始方向，不做镜像翻转；保留原有移动、缩放触摸目标与手势逻辑。
- Android versionName 更新为 2.4.0，versionCode 更新至 63；不修改 OCR、翻译、译文布局、包名与长期 Release 签名配置。

## v2.3.0 (versionCode 62)

- 将玻璃边框独立为与翻译内容区域同尺寸的顶层透明装饰层；中心完全透明，只在最外围保留单圈实时玻璃反射与折射效果，不改变原有翻译内容及范围。
- 将左上角移动柄与右下角缩放柄改为贴合边框角落的圆润三角形玻璃按键；保留原有触摸目标、移动和缩放行为。
- Android versionName 更新为 2.3.0，versionCode 更新至 62；保持翻译逻辑、语言方向、应用包名与长期 Release 签名配置不变。

## v2.2.0 (versionCode 61)

- 将液态玻璃背景采样从 OCR 工作流中独立出来；移动与缩放翻译框时，持续以约 30 FPS 刷新玻璃背景，不在手势期间运行 OCR 或翻译。
- 按效果示意图重做左上与右下的大弧形角落玻璃控制片，分别加入白色移动／缩放标记；不再使用圆形或三角形按钮。
- 恢复 Glasmio Clear 材质的默认折射与微雾参数，并缩窄透明边框内缘，使中央区域保持透明、外缘呈现连续玻璃反射。
- Android versionName 更新为 2.2.0，versionCode 更新至 61；保持应用包名、语言方向、翻译流程与长期 Release 签名配置不变。

## v1.3.0 (versionCode 52)

- 将悬浮翻译框外观升级为 C 风格液态玻璃：利用现有 MediaProjection 帧生成低分辨率背景样本，AGSL 在圆角边缘执行局部采样偏移和折射高光；内部保持透明。
- 左上移动柄与右下缩放柄改为圆角三角形，形状全部位于翻译框内侧，沿翻译框圆角和边线贴合，不再凸出边界。
- 将翻译框本体改为全屏透明、不可触摸的宿主窗口，实际玻璃框作为其内部子视图；窗口本身不随手势反复改尺寸。
- 移动时使用子视图平移和控制柄平移，放大／缩小时使用硬件缩放预览；手势结束才提交真实尺寸并更新必要的手柄窗口位置。
- 缩放预览期间不重新测量所有译文 TextView，也不在每个 MOVE 事件中调用多次 WindowManager.updateViewLayout。
- Android versionName 更新为 1.3.0，versionCode 更新至 52；保留应用包名、翻译服务、OCR 和长期 Release 签名配置。

## v1.2.1 (versionCode 51)

- 主页面右上角增加 Glasmio 风格太阳／月亮按钮，在纯黑深色与纯白浅色背景之间切换，并将选择保存到本地设置。
- GlasmioTheme 与玻璃材质按当前明暗主题切换；状态栏、导航栏及文字语义颜色同步调整。
- OCR 先按视觉行距识别自然段：连续换行的文章段落保持为一个译文块；普通短句按句末标点独立拆分；明显拉开间距的词条逐个独立翻译。
- 英文与日文均适用；日文原有符号级位置定位保留。每帧 OCR 候选上限提高至 32，以容纳更多独立词条。
- 原文语言选择按钮的高亮参数保持不变，本版暂不调整。
- Android versionName 更新为 1.2.1，versionCode 更新至 51。

## v1.2.0 (versionCode 50)

- 主界面接入 Glasmio 0.1.7：使用 GlasmioBackdropHost 背景采样层、GlassSurface 玻璃材质与 GlasmioSlider；背景渐变和环境光效由玻璃材质统一采样，启用完整 AGSL 折射与着色器效果。
- 最低 Android 版本提高至 Android 14（API 34），不再为 Android 13 及以下设备提供简化材质路径。
- 升级构建工具链至 JDK 21、Gradle 9.6.0、Android Gradle Plugin 9.4.1，并使用 Android SDK 37.1。
- 保留原有 applicationId、英文／日文 OCR 与在线翻译逻辑、屏幕翻译悬浮服务及长期 Release 签名配置。
- Android versionName 更新为 1.2.0，versionCode 更新至 50；v1.1.0（versionCode 49）稳定回退提交保持不变。

## v1.1.0 (versionCode 49)

- 统一前台通知名称，启动和状态更新时均显示“屏幕翻译器正在运行”。
- 译文白底透明度滑杆改为即时生效；翻译运行中调整时，已有译文背景会立即同步变化，无需重启服务。
- GitHub Actions 自动构建仅监听 main 分支；移除旧 master 与过期修复分支触发条件。
- Release 构建强制要求仓库长期签名 Secrets；缺少任一密钥配置时直接失败，不再回退生成临时 Debug APK。
- Android versionName 更新为 1.1.0，versionCode 更新至 49。

## v1.0.0 (versionCode 48)

- 修复短译文白底横向延伸至翻译框右侧的问题：译文块改为内容自适应宽度，长句仍按剩余可用宽度换行；英文与日文共用显示修复，不更改 OCR 和翻译流程。
- Android versionCode 递增至 48，应用显示版本继续为 v1.0.0。

## v1.0.0 (versionCode 47)

- 日文 OCR 改为逐行处理，并进一步按 `。！？!?．` 拆分同一行中的完整句子。
- 使用 ML Kit 字符级边界定位每个句子，避免同一行多个日文译文块重叠。
- 放宽日文单字短句过滤，并将每帧日文候选上限提高至 24；英文识别与翻译路径保持不变。

- 将 OCR 识别到的每个段落独立显示为一个中文译文块，不再把所有段落连接成一条连续文字。
- 每个译文块保留原识别位置、独立圆角白底和现有透明度设置；英文、日文均适用。
- Android versionCode 递增至 46，应用显示版本继续为 v1.0.0。

- 修复横屏适配：监听显示尺寸变化，并在方向切换后重新定位悬浮框、移动柄和缩放柄。
- 同步调整 MediaProjection 虚拟屏幕与 ImageReader 输出尺寸，避免横屏截图区域错位。
- 修正移动与缩放边界，让悬浮框在横屏短边尺寸下保持完整可操作。
- 常驻通知名称统一为“屏幕翻译器”；应用显示版本保持为 v1.0.0，长期签名配置保持不变。
- 生成专用长期 Android APK 签名密钥，并配置 release 签名；密钥文件不提交到 GitHub 仓库。
- GitHub Actions 改为优先使用固定密钥构建可覆盖安装的 release APK；尚未配置仓库 Secrets 时仅生成临时 debug APK，并明确提示不可用于无缝升级。

## v1.0.11

- 接入用户上传的单张桌面图标原图（582×659 PNG），统一素材路径为 `app/src/main/res/drawable-nodpi/ic_launcher.png`。
- 新增 Android 自适应桌面图标（普通与圆形图标入口），按原图比例加入安全边距，减少圆形/圆角遮罩裁切主体或图片变形。
- Manifest 的 `android:icon` 与 `android:roundIcon` 已绑定自适应图标资源。
- Android versionCode 递增至 40，版本名称更新为 v1.0.11。

## v1.0.10

- 移除所有液态玻璃功能卡片顶部中央的横向高光线，避免部分设备上将该高光异常渲染为黑色横条。
- 保留卡片原有的半透明渐变底色、斜向玻璃反射带、圆角边缘和边缘反光；不修改按钮与悬浮翻译框。
- 预留单张桌面图标原图素材目录；暂不绑定 AndroidManifest 图标，等待用户放入图片后再接入。
- Android versionCode 递增至 39，版本名称更新为 v1.0.10。

## v1.0.9

- 修复按钮快速点击时史莱姆动效不明显的问题：在松手触发点击后增加短暂形变脉冲，确保轻点也能看见整体摊开与回缩。
- 长按期间继续保持按压形变；手指松开后，短按与长按均通过水滴弹性动效回到原形。
- 不增加按钮内部圆圈、长条、亮线或装饰形状；只变形整个玻璃按钮并保留玻璃外缘反射。
- Android versionCode 递增至 38，版本名称更新为 v1.0.9。

## v1.0.8

- 移除按钮内部装饰性圆圈、斜向长条、横向亮线和按压时出现的内部圆角块。
- 按下或长按时整颗玻璃按钮横向摊开并轻微压扁；松开后用低阻尼弹簧动画像水滴一样弹性回缩。
- 保留玻璃按钮外缘的渐变反射高光，不再在按钮内部绘制任何按压装饰图案。
- Android versionCode 递增至 37，版本名称更新为 v1.0.8。

## v1.0.7

- 修复 v1.0.6 主界面 Kotlin 编译失败：补齐 TranslatorHome 作用域闭合，并移除无效的 matchParentSize 顶层导入，反射装饰层改用 fillMaxSize。
- 保留 v1.0.6 的透明流光液态玻璃、85% 默认透明度滑杆、镜面反射和史莱姆按钮动效。
- Android versionCode 递增至 36，版本名称更新为 v1.0.7。

## v1.0.6

- 主界面采用高透明度流光液态玻璃材质：透明渐层面板、晶透边缘、斜向镜面反射和顶部高光。
- 新增“液态玻璃透明度”滑杆，默认 85%，实时同步影响所有主界面玻璃面板、语言标签和按钮；独立保留译文白底覆盖透明度 70%。
- 重做按钮按压反馈：按下时横向摊开、纵向压缩，释放后通过弹性回弹恢复；反射高光随玻璃表面保持可见。
- Android versionCode 递增至 35，版本名称更新为 v1.0.6。

## v1.0.5

- 修复拖动或反复调整翻译框大小时，几何变化回调立即清空译文并触发多轮 OCR，造成字幕闪烁或消失的问题。
- 移动/缩放手势期间暂停画面变化采样与过期 OCR 结果渲染，但保留当前有效译文。
- 手势结束并应用最后一次窗口布局后，恢复画面检测并只触发一次新的画面比对。
- Android versionCode 递增至 34，版本名称更新为 v1.0.5。

## v1.0.4

- 将屏幕画面变化采样间隔从 80ms 缩短至 40ms（目标约 25 次/秒），变化稳定等待从 1,000ms 缩短至 120ms。
- OCR 确认原文内容变化后立即清除上一页旧译文，避免新页面出现后旧中文继续残留。
- 将所有 OCR 文字区域按从上到下、从左到右排序，合并为一个连续译文块；区域之间不额外插入空格或段落空隙。
- 在连续译文下方增加白色半透明背景，默认不透明度 70%；主页面滑杆改为“译文白底覆盖透明度”，不再影响悬浮框边框。
- Android versionCode 递增至 33，版本名称更新为 v1.0.4。

## v1.0.2

- 修复译文覆盖原文后，下一轮 OCR 因坐标重叠过滤误删原文，导致译文闪现后被清空的问题。
- OCR 正式截图时仅短暂隐藏译文字层，保留透明边框；恢复译文后继续扫描完整画面。
- 移除整块坐标重叠过滤和对译文区域的哈希遮罩，避免漏掉被译文覆盖区域的画面变化。
- Android versionCode 递增至 29，版本名称更新为 v1.0.2。

## v1.0.1

- 修复正式截图帧获取失败后未重置画面哈希的问题，避免画面静止时永久跳过 OCR。
- 为截图读取失败、截图区域无效及 OCR 复核取帧失败增加延迟重试；不改动悬浮框外观。
- Android versionCode 递增至 28，版本名称更新为 v1.0.1。

## v1.0.0

- 修复在线翻译失败后的自动重试：重试时同时清空外层屏幕帧哈希与内部裁剪图哈希，避免相同画面在 OCR 前被第二层哈希拦截。
- 同步修复恢复服务、帧快速采样失败、OCR 引擎启动/识别失败及处理看门狗恢复时的哈希重置，避免扫描在相同画面上停滞。
- 版本名称重新设为 v1.0.0；Android 内部 versionCode 递增至 27，确保可以覆盖升级安装此前版本。

## v1.9.5

- 修复在线翻译回退链总超时过短的问题：Google 失败后为 MyMemory 备用接口预留完整请求时间，整体超时提高至 9 秒，放宽移动网络连接/读取超时。
- MyMemory 备用接口增加 responseStatus 与 quotaFinished 检查，避免将服务端限额或错误内容误当作译文。
- 新增静态画面翻译失败自动重试：2 秒、4 秒、8 秒退避，最多 3 次；无需用户手动改变屏幕内容。部分段落失败时只重试缺失内容，并复用已缓存的成功译文。
- 恢复翻译时触发一次新识别；停止服务时移除待处理的重试任务。
- 版本升级至 v1.9.5（versionCode 26）。

## v1.9.4

- 重做所有可点击按钮的触摸反馈：触碰时圆角胶囊轻微横向舒展、纵向压缩，并出现柔和高光扩散，随后以弹性动效回位；覆盖语言选择、开始、暂停、继续、停止等按钮。
- 主界面功能面板移除渐变反射 Canvas、顶部越界高光和多层绘制，改为无投影、单描边的纯净白色圆角面板，针对截图中的黑色弧形横条进行根因处理。
- 悬浮翻译框边缘取消粗光晕、内外双线和高亮渐变，只保留一条细薄浅色边线；移动/缩放角标同步减弱亮度并缩小尺寸，保留圆角贴合几何。
- 版本升级至 v1.9.4（versionCode 25）。

## v1.9.3

- 移除所有主界面卡片和操作按钮的投射阴影，避免设备上渲染成卡片顶部黑色横条。
- 英文/日文原文语言选择改为完全透明的点击区域，移除白色渐变底板、矩形边框和水波底板，只保留圆形选择标记与文字。
- 版本升级至 v1.9.3（versionCode 24）。

## v1.9.2

- 主界面重新设计为白色底色，并加入柔和的环境反射光晕；各功能分区改为轻薄液态玻璃面板。
- 主要操作按钮、语言选择按钮、暂停/继续/停止按钮采用白色半透明玻璃渐层、圆角裁切、镜面反射高光和轻微悬浮阴影。
- 按钮按下时保留柔和弹性缩放与高光扩散，所有高光和渐层都严格裁切在圆角形状内，避免方形亮块。
- 悬浮翻译框内部依旧完全透明；外框从暗色线改为白色/浅青色亮边，增加柔和青白外发光与内侧高光线。
- 左上角移动三角形与右下角缩放三角形采用液态玻璃微反射材质；三角外侧弧线直接复用翻译框相同的圆角几何，避免直角或尖锐外角。
- 版本升级至 v1.9.2（versionCode 23）。

## v1.9.1

- 主界面改为透明布局：移除整页渐变底色、装饰光斑、信息卡片填充、按钮白色渐变填充和阴影。
- 按钮只保留透明触控区域与细轮廓线；按下仍有轻微缩放反馈，不再显示矩形亮块或方格底色。
- “当前状态”不再放进卡片容器，改为紧凑文字行，按内容高度显示，不再预留大片空白。
- 悬浮翻译框内部完全透明，仅保留一圈较深的静态圆角边框。
- 译文文字本身不再绘制底色矩形，只有文字与轻微阴影。
- 左上角移动和右下角缩放三角形均改为透明填充、深色圆角轮廓。
- 透明度滑杆只影响悬浮框内容与轮廓的可见度，不会给框内增加底色。
- 版本升级至 v1.9.1（versionCode 22）。

## v1.9.0

- 完全移除离线翻译：删除离线模式选择、模型下载/导入界面、NLLB 模型管理器、分词器、ONNX 推理代码及相关依赖。应用只保留在线翻译。
- 在线翻译继续支持英文→简体中文与日文→简体中文；Google 轻量接口优先，MyMemory 作为备用，并将单段网络请求总超时收紧至 2.8 秒。
- 屏幕变化检测改为短暂稳定后再触发 OCR；截图时不再隐藏/显示译文层，避免反复截图引起的高频闪烁。
- 变化检测会忽略已经绘制的译文区域，OCR 也过滤与自身译文位置重叠的文字块，避免译文反复触发新一轮 OCR。
- 新文字按最多 4 段并行请求在线翻译，哪个结果先返回就先显示哪个；新译文准备期间保留原有稳定文本，避免整块闪没。
- 放宽 OCR 位置签名与视图键的几何容差，减少识别框轻微抖动导致的重复清空和重绘。
- 翻译文字背景和悬浮框底色加深；左上角移动柄与右下角缩放柄改为贴合边框的圆角三角形。
- 主界面按钮改用统一形状裁切的背景/边框层，移除容易留下内部矩形亮块的旧自绘背景；保留明显按压回弹与圆形水波扩散反馈。
- 版本升级至 v1.9.0（versionCode 21）。

## v1.8.1

- 删除主界面标题右上角多余的闪电图标，并将页脚版本号修正为 v1.8.0。
- 明确离线包为一套 NLLB 多语言模型：英文使用 `eng_Latn`、日文使用 `jpn_Jpan`，两者都固定翻译到简体中文 `zho_Hans`；启动时仍由用户选择识别语言。
- 离线翻译改为逐段执行、逐段显示译文，并在状态通知中显示已完成段数，避免等待整屏全部翻译后才出现内容。
- 悬浮框移动和缩放改为以显示帧为节奏合并窗口布局更新；拖动时使用相对按下位置的绝对位移，减少连续窗口更新造成的抖动。
- 移动或缩放框体时立即取消过期翻译并清除旧译文，防止旧位置文字残留。
- 悬浮控制柄改为更完整的不透明液态玻璃底色，降低视频画面透过半透明按钮形成格纹的情况。
- 主界面按钮使用与实际圆角形状一致的绘制边界；按下压缩幅度加大，松开时弹性回弹，并加入扩散后收回的水波高光。
- ONNX 翻译会话增加同步推理/关闭保护与关闭状态检查；服务销毁时先使过期任务失效，再在后台安全释放模型会话，降低推理与资源释放竞争引发的闪退风险。

## v1.7.0

- 页面文字统一改为黑色/深灰色，白色玻璃背景保留。
- 按钮改为单个圆角裁切绘制层，移除内部方形高光块；按下和点击结束后都有液态回弹反馈。
- 增加开始前原文语言选择（英文/日文），只启动用户所选 OCR 引擎，不再自动判断语种。
- 文字签名加入 OCR 位置与尺寸，内容/位置变化时取消旧翻译并先清除译文，避免旧译文残留或堆叠。
- 自身译文层造成的额外 OCR 通过文字/位置签名去重，不会重复发起翻译，也不会跳过紧接着发生的真实页面变化。
- 悬浮控制柄静止透明度从 30% 调至 50%。
- 离线模型下载增加阶段提示、网络验证检查和 180 秒总超时，超时显示卡住阶段；继续验证三个模型和双向真实试译。

## v1.6.0

- 主界面重做为白色液态玻璃；所有交互按钮在轻点时立即触发软弹性挤压与回弹。
- 识别与翻译完全解耦：OCR 完成后释放识别锁，翻译在独立任务和代次控制下执行。
- 画面检测采样提升至 50ms（约 20 Hz），使用 ImageReader RGBA 像素缓冲区轻量采样，不再保留 1 秒刷新或周期性全量 OCR。
- OCR 文本签名只比较语言和实际文字；识别内容改变时立即删除旧译文，忽略过期翻译结果。
- 本地翻译客户端预热，单段离线翻译超时设为 2 秒，最多 3 段并行。
- 悬浮框边框简化为单道动态光线；左右控制柄减小至约一半、静止透明度 30%，按下时史莱姆式压缩回弹。
- 离线模型检查扩展为中文目标、英文源、日文源三种模型；安装后必须通过英译中与日译中真实试译。

## v1.5.0

- 全面重做主界面为水流玻璃布局，所有交互按钮使用裁切玻璃自绘层，避免 Material 方形底板残留。
- 选框画面改为每 100 毫秒轻量采样，约 10 Hz；移除固定 1 秒检查及 12 秒强制全量扫描，只在采样检测到变化后运行 OCR。
- 增加 OCR 文本签名比对；识别文字与位置未变化时跳过重复翻译，背景动画不再持续刷新译文。
- 未变化时直接从 ImageReader 像素缓冲区取样，避免反复生成整屏 Bitmap。
- 离线模型通过 Translator 官方下载 API 安装，下载后执行英译中、日译中真实试译；双向测试通过后才标记可用。
- 下载失败时显示网络连接类型、系统联网验证状态、Google Play 服务版本与异常原因。

## v1.4.0 - Rebuilt animated glass interface, integrated overlay controls and low-flicker rendering
- Remove the main-screen title row and replace the former moving diagonal light sweep with clipped ambient radial corner reflections and a softly breathing glass rim.
- Give mode tiles, model installation, start, pause, resume and stop actions a shared tactile press response: slight inset/scale, brightened glass border and a side specular highlight.
- Combine the upper-left eye toggle and move label in one interactive floating-glass capsule. The label expands from left to right when opened and collapses in reverse; dragging the capsule moves the frame.
- Rework the bottom-right resize grip with the same translucent reflective glass treatment and restore readable opacity and touch feedback.
- Reduce the clean-capture hide interval to one display frame; retain the previous translation when OCR or a translation request briefly fails.
- Reuse translation TextViews by language and approximate screen position, smooth small OCR-bound changes and prune only blocks no longer present in the current OCR candidate set.
- Bump app version to 1.4.0 (versionCode 15).

## v1.3.9 - Faster incremental refresh, refined glass controls and model install diagnostics
- Start OCR immediately after a real screen change instead of waiting for the next scan interval; sample lightweight frame changes every second.
- Stream translated paragraphs to the overlay as each request completes and keep keyed TextViews stable to reduce text blinking while the remaining blocks translate.
- Replace the opaque move label and resize tile with small translucent corner grips integrated into the top-left and bottom-right frame corners.
- Refine translated labels with softer translucent surfaces, rounded edges and restrained highlights; clip animated Liquid Glass reflections to the card shape.
- Install the Chinese target and Japanese source models one-by-one with RemoteModelManager.download(), verify each installation and preserve the complete underlying ML Kit error chain. Remove the Android validated-network precondition so VPN/private-DNS connections are not rejected before the actual model request.
- Avoid a redundant Google Play model-state query on the first live offline translation; the home screen has already checked model availability.
- Bump app version to 1.3.9 (versionCode 14).

## v1.3.8 - OCR isolation, timeout recovery and glass overlay controls
- Fix the appearance opacity readout so Kotlin string interpolation renders a numeric percentage instead of literal source text; correct the package URI interpolation used by the overlay permission shortcut.
- Keep English and Japanese OCR candidates separate by language cues and recognizer preference, deduplicate overlapping recognizer results, and ignore numeric-noise blocks.
- Render each Chinese paragraph at its own OCR rectangle instead of concatenating unrelated screen regions into one text flow, preventing distant right-side blocks from being mixed into a single overlay.
- Add a 40-second per-frame watchdog. A stalled OCR/translation round now releases the processing gate, invalidates stale callbacks, resets the frame hash and resumes scanning.
- Limit each frame to 12 paragraphs and three concurrent translations to bound load on slower phones.
- Rework the floating frame, move/eye handle and resize grip with a lightly tinted glass surface, layered translucent gradients, animated specular reflections and brighter glass edges.

# 更新记录

## v1.3.7 - Strict offline translation, paragraph OCR and reflective glass controls
- Correct source/target model checks: English is built in; English-to-Chinese needs the Chinese target, while Japanese-to-Chinese additionally needs the Japanese source model.
- Persist the chosen translation mode and default new installs to strict offline mode. Missing offline models now produce an explicit error instead of a hidden download or online fallback.
- Translate complete OCR text blocks instead of disconnected lines to preserve sentence context and avoid concatenating unrelated word fragments.
- Keep all translated paragraphs in one flowing surface, with paragraph breaks only between distinct OCR blocks.
- Put the move handle flush against the frame's top-left vertex and add an eye control that collapses the drag label while remaining available to reopen it.
- Add native Android cross-window blur behind floating controls where supported, plus a slow moving specular reflection and luminous glass rim in the app panels.

## v1.3.6 - Stable text flow, change-aware refresh and bounded model checks
- Moved the floating-frame move grip to the upper-left corner and kept it aligned there while moving or resizing.
- Inspect the visible frame before hiding translated text; unchanged frames skip OCR and translation refresh, with a periodic clean scan to detect changes behind translated areas.
- Reuse one translation TextView and flow all translated lines continuously from the first source line's top-left position, wrapping naturally without gaps between OCR fragments.
- Preserve the previous translation when a refresh temporarily fails, and clear it only when the clean frame contains no detectable text.
- Added a 15-second timeout around RemoteModelManager model-state checks, which previously could wait forever before the two-minute download timeout began.
- Corrected model management: English and Japanese are source languages, while simplified Chinese is the only target language; download and verify only the Chinese target model instead of waiting for an unnecessary Japanese target model.
- Check whether Google Play services is installed and enabled before requesting ML Kit models; show actionable errors when the service or network is unavailable.

## v1.3.5 - Liquid Glass refresh, reliable model requests and persistent drag handle
- Rebuilt the complete app screen with layered translucent panels, subtle highlight strokes, navy glass surfaces and blue-violet-cyan reflections inspired by Apple's Liquid Glass direction.
- Replaced the oval move control with a compact rectangular “调整位置” grip attached to the translation frame's upper-right edge; it follows the frame when moved or resized.
- Stopped hiding the move grip during screenshot refresh. The OCR/translation layer alone is hidden briefly, so a refresh no longer cancels an in-progress drag gesture.
- Changed offline model requests to the official Translator.downloadModelIfNeeded API; verify Chinese and Japanese models with RemoteModelManager afterward.
- Added Android validated-network checks before downloads, per-model 2-minute timeouts, and clear errors when Google model services cannot be reached.
- Removed misleading download percentage presentation; the Android ML Kit task API does not expose a true byte-progress callback to the app.

## v1.3.4 - Refined overlay, verified offline models and atomic refresh
- Replaced the main screen styling with a midnight-navy palette and violet/cyan accents.
- Removed the wide live-status bar above the translation frame and added compact position/resize controls.
- Added ML Kit RemoteModelManager model verification and atomic translation replacement.

## v1.3.3 - Offline models, overlay opacity and glass UI
- Added an in-app download step for ML Kit translation models.
- Connected the translation overlay opacity slider to the overlay window alpha.
- Rendered translated labels at OCR text-box coordinates.
- Kept online and on-device offline translation as explicit modes.

## v1.3.1 - Translation response and restrained glass UI
- Online and offline translation are explicit modes. Online failure no longer starts a potentially slow offline model download.
- Online requests are bounded to about 4.8 seconds and try Google then MyMemory.
- One-line offline translation is bounded to 8 seconds.
- Reduced translation concurrency to mitigate public endpoint throttling.

## v1.3.0 - Translation stability
- Added time limits for public translation endpoints and ML Kit model preparation.
- Improved translated-label width to reduce clipping.
