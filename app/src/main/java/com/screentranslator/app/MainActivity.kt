package com.screentranslator.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.media.projection.MediaProjectionManager
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Ink = Color(0xFF101418)
private val Muted = Color(0xFF35424A)
private val Aqua = Color(0xFF3FBFC0)
private val Sky = Color(0xFF66AEE8)
private val Lavender = Color(0xFF9B98E8)
private val CanvasWhite = Color(0xFFF4F9FC)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(244, 249, 252)
        window.navigationBarColor = android.graphics.Color.rgb(244, 249, 252)
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        setContent { TranslatorHome(this) }
    }
}

@Composable
private fun TranslatorHome(activity: MainActivity) {
    val prefs = remember { activity.getSharedPreferences("translator_setup", Context.MODE_PRIVATE) }
    var online by remember { mutableStateOf(prefs.getBoolean("online_mode", false)) }
    var selectedJapaneseSource by remember {
        mutableStateOf(prefs.getBoolean("source_is_japanese", false))
    }
    var opacity by remember { mutableFloatStateOf(prefs.getFloat("overlay_opacity", 0.88f)) }
    var status by remember { mutableStateOf("准备就绪") }
    var offlineModelsReady by remember { mutableStateOf(false) }
    var chineseModelReady by remember { mutableStateOf(false) }
    var englishModelReady by remember { mutableStateOf(false) }
    var japaneseModelReady by remember { mutableStateOf(false) }
    var checkingModels by remember { mutableStateOf(true) }
    var downloadingModels by remember { mutableStateOf(false) }
    var importingModels by remember { mutableStateOf(false) }
    val uiScope = rememberCoroutineScope()
    val modelImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            importingModels = true
            offlineModelsReady = false
            uiScope.launch {
                try {
                    NllbModelManager(activity).importModelDirectory(
                        treeUri,
                        activity.contentResolver
                    ) { message -> activity.runOnUiThread { status = message } }
                    val verifier = TranslatorEngine(false, activity)
                    try {
                        verifier.verifyOfflineTranslations { message ->
                            activity.runOnUiThread { status = message }
                        }
                    } finally {
                        verifier.close()
                    }
                    chineseModelReady = true
                    englishModelReady = true
                    japaneseModelReady = true
                    offlineModelsReady = true
                    prefs.edit().putBoolean("offline_models_ready", true).apply()
                    status = "模型导入并验证成功：英文→中文、日文→中文均可离线翻译"
                } catch (error: Exception) {
                    val ready = NllbModelManager(activity).isModelReady()
                    chineseModelReady = ready
                    englishModelReady = ready
                    japaneseModelReady = ready
                    offlineModelsReady = false
                    prefs.edit().putBoolean("offline_models_ready", false).apply()
                    status = "导入失败：" + describeError(error)
                } finally {
                    importingModels = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        val modelEngine = TranslatorEngine(false, activity)
        try {
            val modelStates = modelEngine.requiredModelStates()
            chineseModelReady = modelStates.first
            japaneseModelReady = modelStates.second
            englishModelReady = modelStates.third
            if (chineseModelReady && japaneseModelReady && englishModelReady) {
                status = "NLLB 模型文件已找到，正在进行本地双语试译…"
                try {
                    modelEngine.verifyOfflineTranslations { message -> status = message }
                    offlineModelsReady = true
                    status = "离线验证通过：英文→中文、日文→中文均成功"
                } catch (error: Exception) {
                    offlineModelsReady = false
                    status = "模型文件存在，但离线试译失败：" + describeError(error)
                }
            } else {
                offlineModelsReady = false
                status = "尚未安装完整的 NLLB 模型（约 658 MB）"
            }
            prefs.edit().putBoolean("offline_models_ready", offlineModelsReady).apply()
        } catch (error: Exception) {
            offlineModelsReady = false
            chineseModelReady = false
            englishModelReady = false
            japaneseModelReady = false
            prefs.edit().putBoolean("offline_models_ready", false).apply()
            status = "模型检测失败：" + describeError(error)
        } finally {
            modelEngine.close()
            checkingModels = false
        }
    }

    val captureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val service = Intent(activity, ScreenTranslateService::class.java).apply {
                action = ScreenTranslateService.ACTION_START
                putExtra(ScreenTranslateService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenTranslateService.EXTRA_DATA, result.data)
                putExtra(ScreenTranslateService.EXTRA_ONLINE, online)
                putExtra(ScreenTranslateService.EXTRA_SOURCE_JAPANESE, selectedJapaneseSource)
                putExtra(ScreenTranslateService.EXTRA_OPACITY, opacity)
            }
            ContextCompat.startForegroundService(activity, service)
            status = "悬浮翻译已启动 · " + (if (selectedJapaneseSource) "日文→中文" else "英文→中文") + (if (online) " · 在线" else " · 离线")
        } else {
            status = "未授予屏幕录制权限"
        }
    }

    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Aqua,
            secondary = Sky,
            background = CanvasWhite,
            surface = Color.White,
            onSurface = Ink
        )
    ) {
        val motion = rememberInfiniteTransition(label = "white-liquid-glass")
        val drift by motion.animateFloat(
            initialValue = -22f,
            targetValue = 24f,
            animationSpec = infiniteRepeatable(
                animation = tween(5600, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "water-flow"
        )
        val highlight by motion.animateFloat(
            initialValue = 0.18f,
            targetValue = 0.42f,
            animationSpec = infiniteRepeatable(
                animation = tween(2400, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "glass-highlight"
        )

        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFFFBFEFF), Color(0xFFF1F8FC), Color(0xFFEAF5F8), Color(0xFFF8FBFD))
                    )
                )
        ) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 76.dp, y = (drift - 76f).dp)
                    .size(270.dp)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0x6676D7DE), Color(0x337FC7E9), Color.Transparent)
                        ),
                        CircleShape
                    )
            )
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = (-100).dp, y = (drift + 78f).dp)
                    .size(310.dp)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0x5576BAE8), Color(0x2287D4CB), Color.Transparent)
                        ),
                        CircleShape
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 17.dp, vertical = 15.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "SCREEN TRANSLATOR  /  LIQUID GLASS",
                            color = Ink,
                            fontSize = 8.sp,
                            letterSpacing = 1.35.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(7.dp))
                        Text("屏幕译流", color = Ink, fontSize = 29.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("识别到文字变化，再即时翻译成中文。", color = Muted, fontSize = 11.sp)
                    }
                }

                LiquidGlassPanel(glow = highlight) {
                    Column {
                        SectionTitle("识别系统", "TEXT DETECTION")
                        Spacer(Modifier.height(11.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LanguageChip("EN", "英文 → 中文", Modifier.weight(1f))
                            LanguageChip("JA", "日文 → 中文", Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LiveDot()
                            Spacer(Modifier.width(7.dp))
                            Text("画面轻量检测目标：每秒约 20 次", color = Muted, fontSize = 10.sp)
                        }
                        Text(
                            "只有 OCR 确认识别文字发生变化，才会启动翻译；画面动画不重复翻译。",
                            color = Muted,
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                LiquidGlassPanel(glow = highlight * 0.85f) {
                    Column {
                        SectionTitle("翻译系统", "TRANSLATION ENGINE")
                        Spacer(Modifier.height(11.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            LiquidModeButton(
                                title = "在线翻译",
                                detail = "网络翻译",
                                selected = online,
                                tint = Sky,
                                modifier = Modifier.weight(1f)
                            ) {
                                online = true
                                prefs.edit().putBoolean("online_mode", true).apply()
                                status = "已切换在线翻译"
                            }
                            LiquidModeButton(
                                title = "离线翻译",
                                detail = "本机模型",
                                selected = !online,
                                tint = Aqua,
                                modifier = Modifier.weight(1f)
                            ) {
                                online = false
                                prefs.edit().putBoolean("online_mode", false).apply()
                                status = if (offlineModelsReady) {
                                    "离线双向试译已通过"
                                } else {
                                    "离线模型尚未通过双向试译"
                                }
                            }
                        }
                        Spacer(Modifier.height(9.dp))
                        Text(
                            if (online) "在线模式：每段新文字单独发起翻译。" else "离线模式：只使用已安装并通过试译的本地模型。",
                            color = Muted,
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                LiquidGlassPanel(glow = highlight) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                SectionTitle("离线模型", "INSTALL  /  VERIFY")
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "同一套 NLLB 多语言模型同时支持英文→中文和日文→中文；安装后会分别进行真实试译。",
                                    color = Muted,
                                    fontSize = 10.sp,
                                    lineHeight = 15.sp
                                )
                            }
                            Icon(
                                Icons.Default.CloudDownload,
                                null,
                                tint = if (offlineModelsReady) Aqua else Sky,
                                modifier = Modifier.size(25.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        ModelPill(
                            "NLLB 多语言模型（英译中 + 日译中）",
                            chineseModelReady && englishModelReady && japaneseModelReady
                        )
                        Spacer(Modifier.height(11.dp))
                        LiquidActionButton(
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            tint = Lavender,
                            enabled = !downloadingModels && !importingModels && !checkingModels,
                            onClick = {
                                downloadingModels = true
                                offlineModelsReady = false
                                status = "正在检查下载环境…"
                                uiScope.launch {
                                    val modelEngine = TranslatorEngine(false, activity)
                                    try {
                                        modelEngine.downloadRequiredModels(activity) { message ->
                                            activity.runOnUiThread { status = message }
                                        }
                                        val modelStates = modelEngine.requiredModelStates()
                                        chineseModelReady = modelStates.first
                                        japaneseModelReady = modelStates.second
                                        englishModelReady = modelStates.third
                                        if (!chineseModelReady || !japaneseModelReady || !englishModelReady) {
                                            throw IllegalStateException(
                                                "模型未完整安装（中文目标=" + chineseModelReady +
                                                    "，英语源=" + englishModelReady +
                                                    "，日语源=" + japaneseModelReady + "）"
                                            )
                                        }
                                        offlineModelsReady = true
                                        prefs.edit().putBoolean("offline_models_ready", true).apply()
                                        status = "验证成功：英译中与日译中均可离线翻译"
                                    } catch (error: Exception) {
                                        val modelStates = runCatching { modelEngine.requiredModelStates() }.getOrNull()
                                        chineseModelReady = modelStates?.first == true
                                        japaneseModelReady = modelStates?.second == true
                                        englishModelReady = modelStates?.third == true
                                        offlineModelsReady = false
                                        prefs.edit().putBoolean("offline_models_ready", false).apply()
                                        status = describeError(error)
                                    } finally {
                                        modelEngine.close()
                                        downloadingModels = false
                                    }
                                }
                            }
                        ) {
                            Row(
                                Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (downloadingModels || importingModels) {
                                    CircularProgressIndicator(
                                        Modifier.size(17.dp),
                                        color = Aqua,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(9.dp))
                                    Text(if (importingModels) "导入并校验中…" else "下载并实测中…", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                } else {
                                    Icon(Icons.Default.CloudDownload, null, tint = Ink, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        when {
                                            checkingModels -> "正在检查模型…"
                                            offlineModelsReady -> "重新验证离线模型"
                                            else -> "安装并测试离线模型"
                                        },
                                        color = Ink,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        LiquidActionButton(
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                            tint = Aqua,
                            enabled = !downloadingModels && !importingModels && !checkingModels,
                            onClick = { modelImportLauncher.launch(null) }
                        ) {
                            Row(
                                Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("导入已下载的模型文件夹", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Spacer(Modifier.height(9.dp))
                        Text(
                            when {
                                checkingModels -> "正在检查设备上的模型与翻译能力…"
                                downloadingModels || importingModels -> status
                                offlineModelsReady -> "两个方向的离线实测都已通过。"
                                else -> status
                            },
                            color = Ink,
                            fontSize = 10.sp,
                            lineHeight = 15.sp,
                            maxLines = 7,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!downloadingModels && !importingModels && !checkingModels && !offlineModelsReady) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                "也可以先下载全部 6 个 NLLB 文件放入同一文件夹，再点上方导入；导入时会逐个校验 SHA-256。",
                                color = Muted.copy(alpha = 0.82f),
                                fontSize = 9.sp,
                                lineHeight = 14.sp
                            )
                        }
                        Text(
                            "打开 NLLB 官方模型文件页（658 MB）",
                            color = Aqua,
                            fontSize = 10.sp,
                            modifier = Modifier.clickable {
                                activity.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://huggingface.co/ADPer/nllb-200-distilled-600M-mobile/tree/c998583de40ac4331dce8e8d7254d4456696133a"))
                                )
                            }.padding(top = 5.dp)
                        )
                    }
                }

                LiquidGlassPanel(glow = highlight * 0.7f) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle("译文外观", "TRANSLATION APPEARANCE")
                            Spacer(Modifier.weight(1f))
                            Text(
                                (opacity * 100).toInt().toString() + "%",
                                color = Ink,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Slider(
                            value = opacity,
                            onValueChange = {
                                opacity = it
                                prefs.edit().putFloat("overlay_opacity", it).apply()
                            },
                            valueRange = 0.45f..0.95f
                        )
                        Text("调整浮层透明度；翻译框使用单道柔和光边。", color = Muted, fontSize = 10.sp)
                    }
                }

                LiquidGlassPanel(glow = highlight) {
                    Column {
                        SectionTitle("选择原文语言", "SOURCE LANGUAGE")
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            LiquidModeButton(
                                title = "英文",
                                detail = "English → 中文",
                                selected = !selectedJapaneseSource,
                                tint = Sky,
                                modifier = Modifier.weight(1f)
                            ) {
                                selectedJapaneseSource = false
                                prefs.edit().putBoolean("source_is_japanese", false).apply()
                                status = "已选择英文→中文"
                            }
                            LiquidModeButton(
                                title = "日文",
                                detail = "日本語 → 中文",
                                selected = selectedJapaneseSource,
                                tint = Aqua,
                                modifier = Modifier.weight(1f)
                            ) {
                                selectedJapaneseSource = true
                                prefs.edit().putBoolean("source_is_japanese", true).apply()
                                status = "已选择日文→中文"
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            "开始后只识别所选语言，不再自动判断英文或日文。",
                            color = Ink,
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                LiquidActionButton(
                    modifier = Modifier.fillMaxWidth().height(58.dp),
                    tint = Aqua,
                    shape = RoundedCornerShape(22.dp),
                    onClick = {
                        if (!online && !offlineModelsReady) {
                            status = "离线模型尚未通过英译中、日译中实测"
                        } else if (!Settings.canDrawOverlays(activity)) {
                            activity.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + activity.packageName)
                                )
                            )
                            status = "请先允许显示在其他应用上层"
                        } else {
                            val manager = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            captureLauncher.launch(manager.createScreenCaptureIntent())
                        }
                    }
                ) {
                    Row(
                        Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.PlayArrow, null, tint = Ink, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("开始实时翻译", color = Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Spacer(Modifier.width(8.dp))
                        Text("· " + (if (selectedJapaneseSource) "日文变化触发" else "英文变化触发"), color = Ink, fontSize = 10.sp)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidUtilityButton("暂停", Icons.Default.Pause, Modifier.weight(1f)) {
                        activity.startService(
                            Intent(activity, ScreenTranslateService::class.java)
                                .setAction(ScreenTranslateService.ACTION_PAUSE)
                        )
                        status = "翻译已暂停"
                    }
                    LiquidUtilityButton("继续", Icons.Default.PlayArrow, Modifier.weight(1f)) {
                        activity.startService(
                            Intent(activity, ScreenTranslateService::class.java)
                                .setAction(ScreenTranslateService.ACTION_RESUME)
                        )
                        status = "翻译已继续"
                    }
                    LiquidUtilityButton("停止", Icons.Default.Stop, Modifier.weight(1f), danger = true) {
                        activity.startService(
                            Intent(activity, ScreenTranslateService::class.java)
                                .setAction(ScreenTranslateService.ACTION_STOP)
                        )
                        status = "悬浮框已关闭"
                    }
                }

                LiquidGlassPanel(glow = highlight) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            Icons.Default.CheckCircle,
                            null,
                            tint = if (offlineModelsReady) Aqua else Sky,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f)) {
                            Text("当前状态", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                status,
                                color = Muted,
                                fontSize = 10.sp,
                                lineHeight = 15.sp,
                                maxLines = 7,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Text(
                    "SCREEN TRANSLATOR  ·  WHITE LIQUID GLASS  ·  V1.8.1",
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp),
                    color = Muted.copy(alpha = 0.65f),
                    fontSize = 8.sp,
                    letterSpacing = 1.05.sp
                )
            }
        }
    }
}

private fun describeError(error: Throwable): String {
    val chain = generateSequence(error) { it.cause }.take(5).map { cause ->
        val code = runCatching {
            cause.javaClass.methods.firstOrNull { it.name == "getErrorCode" && it.parameterTypes.isEmpty() }
                ?.invoke(cause)?.toString()
        }.getOrNull()
        val label = cause.javaClass.simpleName + (code?.let { " (code " + it + ")" } ?: "")
        label + ": " + (cause.message ?: "无详细描述")
    }.joinToString(" → ")
    return chain.take(520)
}

@Composable
private fun LiquidGlassPanel(
    glow: Float,
    content: @Composable ColumnScope.() -> Unit
) {
    val driftMotion = rememberInfiniteTransition(label = "glass-panel-flow")
    val drift by driftMotion.animateFloat(
        initialValue = -11f,
        targetValue = 15f,
        animationSpec = infiniteRepeatable(
            animation = tween(4300, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "panel-drift"
    )
    val shape = RoundedCornerShape(24.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .shadow(14.dp, shape)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xF9FFFFFF), Color(0xEAF7FCFF), Color(0xDDEAF5F7))
                )
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(Color.White, Color(0xC5B8E7E9), Color(0x8FA6CAD8), Color.White)
                ),
                shape
            )
    ) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset(x = 40.dp, y = drift.dp)
                .size(132.dp)
                .background(
                    Brush.radialGradient(
                        listOf(Color(0x557ADFE0).copy(alpha = glow), Color(0x2286C6E6), Color.Transparent)
                    ),
                    CircleShape
                )
        )
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .offset(x = (-38).dp, y = (-drift * 0.7f).dp)
                .size(115.dp)
                .background(
                    Brush.radialGradient(listOf(Color(0x337FBDE7), Color(0x1981D7CE), Color.Transparent)),
                    CircleShape
                )
        )
        Column(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0x3DFFFFFF), Color.Transparent, Color(0x14FFFFFF))
                    )
                )
                .padding(horizontal = 16.dp, vertical = 15.dp),
            content = content
        )
    }
}

@Composable
private fun SectionTitle(title: String, caption: String) {
    Column {
        Text(title, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(3.dp))
        Text(
            caption,
            color = Ink,
            fontSize = 8.sp,
            letterSpacing = 1.2.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun LiveDot() {
    val transition = rememberInfiniteTransition(label = "recognition-status")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot-pulse"
    )
    Box(
        Modifier
            .size(7.dp)
            .graphicsLayer(alpha = alpha)
            .clip(CircleShape)
            .background(Aqua)
    )
}

@Composable
private fun LanguageChip(code: String, label: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .clip(shape)
            .background(Color(0x88FFFFFF))
            .border(1.dp, Color.White, shape)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(code, color = Ink, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(7.dp))
        Text(label, color = Ink, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun LiquidModeButton(
    title: String,
    detail: String,
    selected: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    LiquidActionButton(
        modifier = modifier.height(70.dp),
        tint = tint,
        selected = selected,
        onClick = onClick
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 9.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = if (selected) 0.18f else 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(Icons.Default.CheckCircle, null, tint = tint, modifier = Modifier.size(17.dp))
                } else {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(tint))
                }
            }
            Spacer(Modifier.width(7.dp))
            Column {
                Text(title, color = Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(detail, color = Ink, fontSize = 9.sp)
            }
        }
    }
}

@Composable
private fun ModelPill(label: String, ready: Boolean) {
    val shape = RoundedCornerShape(30.dp)
    Row(
        Modifier
            .clip(shape)
            .background(if (ready) Color(0x2A58C9BD) else Color(0x70FFFFFF))
            .border(
                1.dp,
                if (ready) Aqua.copy(alpha = 0.40f) else Color.White,
                shape
            )
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (ready) Aqua else Color(0xFFB4C4CF))
        )
        Spacer(Modifier.width(6.dp))
        Text(label, color = Ink, fontSize = 9.sp)
    }
}

@Composable
private fun LiquidUtilityButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    LiquidActionButton(
        modifier = modifier.height(45.dp),
        tint = if (danger) Color(0xFFE48B98) else Sky,
        onClick = onClick
    ) {
        Row(
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = if (danger) Color(0xFFD86E7B) else Sky, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, color = Ink, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Tap and press states are drawn inside one clipped shape; no rectangular Material surface is layered underneath. */
@Composable
private fun LiquidActionButton(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(17.dp),
    tint: Color = Sky,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    var tapPulse by remember { mutableStateOf(false) }

    val scaleX by animateFloatAsState(
        targetValue = when {
            pressed -> 0.84f
            tapPulse -> 0.94f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.28f, stiffness = 430f),
        label = "liquid-tap-squash-x"
    )
    val scaleY by animateFloatAsState(
        targetValue = when {
            pressed -> 1.14f
            tapPulse -> 1.06f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.30f, stiffness = 390f),
        label = "liquid-tap-squash-y"
    )
    val waterSpread by animateFloatAsState(
        targetValue = when {
            pressed -> 0.52f
            tapPulse -> 1.28f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.42f, stiffness = 250f),
        label = "liquid-water-spread"
    )
    val glow = if (pressed || tapPulse) 1f else 0f
    LaunchedEffect(tapPulse) {
        if (tapPulse) {
            delay(250L)
            tapPulse = false
        }
    }

    Box(
        modifier
            .graphicsLayer {
                this.scaleX = scaleX
                this.scaleY = scaleY
                this.shadowElevation = if (pressed) 2.dp.toPx() else 7.dp.toPx()
                this.shape = shape
                this.clip = true
            }
            .clip(shape)
            .drawBehind {
                val corner = CornerRadius(18.dp.toPx(), 18.dp.toPx())
                val fill = when {
                    pressed || tapPulse -> Brush.linearGradient(
                        listOf(tint.copy(alpha = 0.30f), Color.White, tint.copy(alpha = 0.22f))
                    )
                    selected -> Brush.linearGradient(
                        listOf(Color.White, tint.copy(alpha = 0.16f), Color(0xFFF4FAFC))
                    )
                    else -> Brush.linearGradient(
                        listOf(Color(0xFFFDFEFF), Color(0xFFEAF3F6), Color(0xFFF9FCFD))
                    )
                }
                drawRoundRect(brush = fill, cornerRadius = corner)
                drawRoundRect(
                    brush = Brush.linearGradient(
                        if (pressed || tapPulse) listOf(Color(0xFF8FCBD1), tint, Color.White)
                        else listOf(Color.White, Color(0xFFBDD7DF), Color.White)
                    ),
                    cornerRadius = corner,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = if (pressed || tapPulse) 2.1.dp.toPx() else 1.dp.toPx()
                    )
                )
                if (waterSpread > 0f) {
                    val center = androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.5f)
                    val radius = size.minDimension * (0.20f + waterSpread * 0.52f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(Color.White.copy(alpha = 0.60f), tint.copy(alpha = 0.22f), Color.Transparent),
                            center = center,
                            radius = radius
                        ),
                        radius = radius,
                        center = center
                    )
                }
                if (glow > 0f) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(tint.copy(alpha = 0.30f), tint.copy(alpha = 0.05f), Color.Transparent)
                        ),
                        radius = size.minDimension * 0.62f,
                        center = androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.5f)
                    )
                }
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = 0.98f), Color.Transparent)
                    ),
                    start = androidx.compose.ui.geometry.Offset(size.width * 0.12f, 1.dp.toPx()),
                    end = androidx.compose.ui.geometry.Offset(size.width * 0.66f, 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .clickable(
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                onClick = {
                    tapPulse = true
                    onClick()
                }
            )
    ) {
        content()
    }
}
