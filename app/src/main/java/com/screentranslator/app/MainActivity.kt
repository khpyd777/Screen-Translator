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
import androidx.compose.material.icons.filled.Bolt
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch

private val Ink = Color(0xFF183449)
private val Muted = Color(0xFF718A9A)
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
    var opacity by remember { mutableFloatStateOf(prefs.getFloat("overlay_opacity", 0.88f)) }
    var status by remember { mutableStateOf("准备就绪") }
    var offlineModelsReady by remember { mutableStateOf(false) }
    var chineseModelReady by remember { mutableStateOf(false) }
    var englishModelReady by remember { mutableStateOf(false) }
    var japaneseModelReady by remember { mutableStateOf(false) }
    var checkingModels by remember { mutableStateOf(true) }
    var downloadingModels by remember { mutableStateOf(false) }
    val uiScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val modelEngine = TranslatorEngine(false)
        try {
            val modelStates = modelEngine.requiredModelStates()
            chineseModelReady = modelStates.first
            japaneseModelReady = modelStates.second
            englishModelReady = modelStates.third
            if (chineseModelReady && japaneseModelReady && englishModelReady) {
                status = "模型文件已找到，正在进行两种语言的真实离线试译…"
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
                status = "模型不完整：需要中文目标、英文源、日文源三个模型"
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
                putExtra(ScreenTranslateService.EXTRA_OPACITY, opacity)
            }
            ContextCompat.startForegroundService(activity, service)
            status = if (online) "悬浮翻译已启动 · 在线模式" else "悬浮翻译已启动 · 本地离线模式"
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
                            color = Aqua,
                            fontSize = 8.sp,
                            letterSpacing = 1.35.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(7.dp))
                        Text("屏幕译流", color = Ink, fontSize = 29.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("识别到文字变化，再即时翻译成中文。", color = Muted, fontSize = 11.sp)
                    }
                    Box(
                        Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(Color(0xE6FFFFFF), Color(0xB9DDF6F5), Color(0x6695C9DE))
                                )
                            )
                            .border(1.dp, Color.White.copy(alpha = 0.95f), CircleShape)
                            .shadow(12.dp, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Bolt, null, tint = Aqua, modifier = Modifier.size(29.dp))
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
                                    "安装后会真实翻译英文与日文测试句，不再只看文件是否存在。",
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
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ModelPill("中文目标", chineseModelReady)
                            ModelPill("英文源", englishModelReady)
                            ModelPill("日文源", japaneseModelReady)
                        }
                        Spacer(Modifier.height(11.dp))
                        LiquidActionButton(
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            tint = Lavender,
                            enabled = !downloadingModels && !checkingModels,
                            onClick = {
                                downloadingModels = true
                                offlineModelsReady = false
                                status = "正在检查下载环境…"
                                uiScope.launch {
                                    val modelEngine = TranslatorEngine(false)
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
                                if (downloadingModels) {
                                    CircularProgressIndicator(
                                        Modifier.size(17.dp),
                                        color = Aqua,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(9.dp))
                                    Text("安装并实测中…", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
                        Spacer(Modifier.height(9.dp))
                        Text(
                            when {
                                checkingModels -> "正在检查设备上的模型与翻译能力…"
                                downloadingModels -> status
                                offlineModelsReady -> "两个方向的离线实测都已通过。"
                                else -> status
                            },
                            color = if (offlineModelsReady) Aqua else Muted,
                            fontSize = 10.sp,
                            lineHeight = 15.sp,
                            maxLines = 7,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!downloadingModels && !checkingModels && !offlineModelsReady) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                "ML Kit 模型必须由官方模型接口安装，不能直接导入普通 ZIP。",
                                color = Muted.copy(alpha = 0.82f),
                                fontSize = 9.sp,
                                lineHeight = 14.sp
                            )
                        }
                    }
                }

                LiquidGlassPanel(glow = highlight * 0.7f) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle("译文外观", "TRANSLATION APPEARANCE")
                            Spacer(Modifier.weight(1f))
                            Text(
                                (opacity * 100).toInt().toString() + "%",
                                color = Aqua,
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
                        Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("开始实时翻译", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Spacer(Modifier.width(8.dp))
                        Text("· 文字变化触发", color = Color(0xFFF1FFFF), fontSize = 10.sp)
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
                    "SCREEN TRANSLATOR  ·  WHITE LIQUID GLASS  ·  V1.6.0",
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
            color = Aqua,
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
        Text(code, color = Aqua, fontSize = 10.sp, fontWeight = FontWeight.Bold)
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
                Text(detail, color = Muted, fontSize = 9.sp)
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
        Text(label, color = if (ready) Aqua else Muted, fontSize = 9.sp)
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
            Text(label, color = if (danger) Color(0xFFD86E7B) else Ink, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Quick tap feedback starts on ACTION_DOWN; the glass surface squashes and rebounds like a droplet. */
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
    val scaleX by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = 650f),
        label = "liquid-squash-x"
    )
    val scaleY by animateFloatAsState(
        targetValue = if (pressed) 1.045f else 1f,
        animationSpec = spring(dampingRatio = 0.38f, stiffness = 620f),
        label = "liquid-squash-y"
    )
    val pressedGlow by animateFloatAsState(
        targetValue = if (pressed) 0.72f else 0f,
        animationSpec = tween(durationMillis = 95),
        label = "liquid-press-glow"
    )
    val rim = if (pressed || selected) tint.copy(alpha = 0.74f) else Color.White.copy(alpha = 0.96f)
    Box(
        modifier
            .graphicsLayer {
                this.scaleX = scaleX
                this.scaleY = scaleY
                this.shadowElevation = if (pressed) 2.dp.toPx() else 8.dp.toPx()
                this.shape = shape
                this.clip = true
            }
            .background(
                Brush.linearGradient(
                    when {
                        pressed -> listOf(tint.copy(alpha = 0.32f), Color.White, tint.copy(alpha = 0.22f))
                        selected -> listOf(Color.White, tint.copy(alpha = 0.17f), Color(0xE8FFFFFF))
                        else -> listOf(Color(0xF5FFFFFF), Color(0xDAF1F8FA), Color(0xEEFFFFFF))
                    }
                ),
                shape
            )
            .border(
                if (pressed) 1.6.dp else 1.dp,
                Brush.linearGradient(
                    if (pressed) listOf(Color.White, tint, Color.White)
                    else listOf(Color.White, rim, Color(0xB6D2E6EA))
                ),
                shape
            )
            .clickable(
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
    ) {
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.82f),
                            Color.Transparent,
                            tint.copy(alpha = 0.035f + pressedGlow * 0.12f)
                        )
                    )
                )
        )
        Box(
            Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth(0.54f)
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = 0.96f), Color.Transparent)
                    )
                )
        )
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .width(2.dp)
                .height(27.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = 0.65f + pressedGlow * 0.3f), Color.Transparent)
                    )
                )
        )
        if (pressed) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(88.dp)
                    .background(
                        Brush.radialGradient(
                            listOf(tint.copy(alpha = 0.18f + pressedGlow * 0.20f), Color.Transparent)
                        ),
                        CircleShape
                    )
            )
        }
        content()
    }
}
