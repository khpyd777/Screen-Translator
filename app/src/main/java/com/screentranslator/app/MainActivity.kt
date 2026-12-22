package com.screentranslator.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.media.projection.MediaProjectionManager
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
import androidx.compose.material3.darkColorScheme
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

private val Ink = Color(0xFFF3FAFF)
private val Muted = Color(0xFF9EB4C8)
private val WaterBlue = Color(0xFF76BDF4)
private val WaterCyan = Color(0xFF72E2D7)
private val WaterViolet = Color(0xFF9AABF5)
private val DeepWater = Color(0xFF06111D)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(6, 17, 29)
        window.navigationBarColor = android.graphics.Color.rgb(6, 17, 29)
        window.decorView.systemUiVisibility = 0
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
            if (chineseModelReady && japaneseModelReady) {
                status = "发现已安装模型，正在验证英译中与日译中…"
                try {
                    modelEngine.verifyOfflineTranslations { message -> status = message }
                    offlineModelsReady = true
                    status = "离线模型已安装，英译中与日译中试译均通过"
                } catch (error: Exception) {
                    offlineModelsReady = false
                    status = "模型存在，但离线试译未通过：" + (error.message ?: error.javaClass.simpleName).take(240)
                }
            } else {
                offlineModelsReady = false
                status = "尚未安装完整离线模型：请安装中文目标模型与日语源模型"
            }
            prefs.edit().putBoolean("offline_models_ready", offlineModelsReady).apply()
        } catch (error: Exception) {
            offlineModelsReady = false
            chineseModelReady = false
            japaneseModelReady = false
            prefs.edit().putBoolean("offline_models_ready", false).apply()
            status = "模型检查失败：" + (error.message ?: error.javaClass.simpleName)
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
            status = if (online) "悬浮翻译已启动 · 在线" else "悬浮翻译已启动 · 离线"
        } else {
            status = "未授予屏幕录制权限"
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = WaterCyan,
            secondary = WaterBlue,
            background = DeepWater,
            surface = Color(0xFF102438),
            onSurface = Ink
        )
    ) {
        val backgroundMotion = rememberInfiniteTransition(label = "water-background")
        val waterDrift by backgroundMotion.animateFloat(
            initialValue = -28f,
            targetValue = 30f,
            animationSpec = infiniteRepeatable(
                animation = tween(5200, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "water-drift"
        )

        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF071522), Color(0xFF0B2030), Color(0xFF10263A), Color(0xFF07131F))
                    )
                )
        ) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 78.dp, y = (waterDrift - 80f).dp)
                    .size(260.dp)
                    .background(
                        Brush.radialGradient(listOf(Color(0x665ECBE0), Color(0x2257A8C8), Color.Transparent)),
                        CircleShape
                    )
            )
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = (-100).dp, y = (waterDrift + 70f).dp)
                    .size(300.dp)
                    .background(
                        Brush.radialGradient(listOf(Color(0x555A9FE0), Color(0x194F83B6), Color.Transparent)),
                        CircleShape
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 17.dp, vertical = 17.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "FLOW GLASS  /  SCREEN TRANSLATOR",
                            color = WaterCyan.copy(alpha = 0.9f),
                            fontSize = 9.sp,
                            letterSpacing = 1.7.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(7.dp))
                        Text("屏幕译流", color = Ink, fontSize = 29.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("让屏幕上的英文与日文，自然流成中文。", color = Muted, fontSize = 11.sp)
                    }
                    Box(
                        Modifier
                            .size(70.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(listOf(Color(0xAA9BF6F0), Color(0x6657BFD0), Color(0x223A7899)))
                            )
                            .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Bolt, null, tint = Color(0xFFE4FFFF), modifier = Modifier.size(31.dp))
                    }
                }

                FlowGlassPanel {
                    Column {
                        FlowSectionTitle("识别方向", "LANGUAGE FLOW")
                        Spacer(Modifier.height(13.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            FlowLanguagePill("EN", "英文  →  中文", Modifier.weight(1f))
                            FlowLanguagePill("JA", "日文  →  中文", Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(11.dp))
                        Text(
                            "画面变化检测约 10 次/秒；检测到内容变化后才启动文字识别与翻译。",
                            color = Muted,
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                FlowGlassPanel {
                    Column {
                        FlowSectionTitle("翻译模式", "CHOOSE YOUR CURRENT")
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            FlowModeTile(
                                title = "在线翻译",
                                subtitle = "需要网络",
                                selected = online,
                                accent = WaterBlue,
                                modifier = Modifier.weight(1f)
                            ) {
                                online = true
                                prefs.edit().putBoolean("online_mode", true).apply()
                                status = "已切换在线翻译"
                            }
                            FlowModeTile(
                                title = "离线翻译",
                                subtitle = "模型验证后使用",
                                selected = !online,
                                accent = WaterCyan,
                                modifier = Modifier.weight(1f)
                            ) {
                                online = false
                                prefs.edit().putBoolean("online_mode", false).apply()
                                status = if (offlineModelsReady) {
                                    "已切换离线翻译：两种语言试译已通过"
                                } else {
                                    "离线模型尚未通过验证，请先安装并测试"
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (online) "在线模式：翻译请求通过网络服务发送。"
                            else "离线模式：只使用本机已安装并通过试译的模型，不会偷偷切换到在线服务。",
                            color = Muted,
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                FlowGlassPanel {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                FlowSectionTitle("离线语言模型", "DOWNLOAD  ·  INSTALL  ·  TEST")
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    "下载完成后会真实执行英译中、日译中试译；两项都通过才显示可用。",
                                    color = Muted,
                                    fontSize = 10.sp,
                                    lineHeight = 15.sp
                                )
                            }
                            Box(
                                Modifier.size(42.dp).clip(CircleShape).background(Color(0x223CCFC0)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.CloudDownload,
                                    null,
                                    tint = if (offlineModelsReady) WaterCyan else Muted,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(13.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FlowStatusPill("中文目标模型", chineseModelReady)
                            FlowStatusPill("日文源模型", japaneseModelReady)
                        }
                        Spacer(Modifier.height(12.dp))
                        FlowGlassButton(
                            modifier = Modifier.fillMaxWidth().height(53.dp),
                            tint = WaterViolet,
                            enabled = !downloadingModels && !checkingModels,
                            onClick = {
                                downloadingModels = true
                                offlineModelsReady = false
                                status = "开始检查网络与 Google Play 服务…"
                                uiScope.launch {
                                    val modelEngine = TranslatorEngine(false)
                                    try {
                                        modelEngine.downloadRequiredModels(activity) { message ->
                                            activity.runOnUiThread { status = message }
                                        }
                                        val modelStates = modelEngine.requiredModelStates()
                                        chineseModelReady = modelStates.first
                                        japaneseModelReady = modelStates.second
                                        offlineModelsReady = chineseModelReady && japaneseModelReady
                                        if (!offlineModelsReady) {
                                            throw IllegalStateException("下载流程结束，但模型管理器未检测到完整模型")
                                        }
                                        prefs.edit().putBoolean("offline_models_ready", true).apply()
                                        status = "安装成功：英译中与日译中离线试译均通过"
                                    } catch (error: Exception) {
                                        val modelStates = runCatching { modelEngine.requiredModelStates() }.getOrNull()
                                        chineseModelReady = modelStates?.first == true
                                        japaneseModelReady = modelStates?.second == true
                                        offlineModelsReady = false
                                        prefs.edit().putBoolean("offline_models_ready", false).apply()
                                        val details = generateSequence(error as Throwable?) { it.cause }
                                            .mapNotNull { cause ->
                                                cause.message?.let { cause.javaClass.simpleName + ": " + it }
                                            }
                                            .joinToString(" → ")
                                        status = details.ifBlank { error.javaClass.simpleName }.take(420)
                                    } finally {
                                        modelEngine.close()
                                        downloadingModels = false
                                    }
                                }
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (downloadingModels) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(17.dp),
                                        color = Color.White,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(9.dp))
                                    Text("正在安装并测试…", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                } else {
                                    Icon(Icons.Default.CloudDownload, null, tint = Ink, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        when {
                                            checkingModels -> "正在检查模型…"
                                            offlineModelsReady -> "重新检查并测试离线模型"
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
                                checkingModels -> "正在读取设备模型状态…"
                                downloadingModels -> status
                                offlineModelsReady -> "验证通过：中文目标模型与日文源模型可实际翻译。"
                                else -> status.ifBlank { "点击安装按钮开始。" }
                            },
                            color = if (downloadingModels || offlineModelsReady) WaterCyan else Muted,
                            fontSize = 10.sp,
                            lineHeight = 15.sp,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!downloadingModels && !checkingModels && !offlineModelsReady) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "说明：ML Kit 翻译模型不能从普通 ZIP 手动导入；必须通过其官方模型管理接口安装。",
                                color = Muted.copy(alpha = 0.78f),
                                fontSize = 9.sp,
                                lineHeight = 14.sp
                            )
                        }
                    }
                }

                FlowGlassPanel {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FlowSectionTitle("译文外观", "FLOATING GLASS")
                            Spacer(Modifier.weight(1f))
                            Text(
                                (opacity * 100).toInt().toString() + "%",
                                color = WaterCyan,
                                fontSize = 15.sp,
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
                        Text(
                            "悬浮翻译框保持半透明玻璃效果；左上角手柄负责移动，右下角负责缩放。",
                            color = Muted,
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                FlowGlassButton(
                    modifier = Modifier.fillMaxWidth().height(60.dp),
                    tint = WaterCyan,
                    onClick = {
                        if (!online && !offlineModelsReady) {
                            status = "离线模型尚未通过真实试译，请先安装并测试"
                        } else if (!Settings.canDrawOverlays(activity)) {
                            activity.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + activity.packageName)
                                )
                            )
                            status = "请先允许显示在其他应用上层，再返回开始"
                        } else {
                            val manager = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            captureLauncher.launch(manager.createScreenCaptureIntent())
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.PlayArrow, null, tint = Color(0xFF05202A), modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("开始实时翻译", color = Color(0xFF05202A), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Spacer(Modifier.width(9.dp))
                        Text("· 变化触发", color = Color(0xFF14464D), fontSize = 10.sp)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    FlowUtilityAction("暂停", Icons.Default.Pause, Modifier.weight(1f)) {
                        activity.startService(
                            Intent(activity, ScreenTranslateService::class.java)
                                .setAction(ScreenTranslateService.ACTION_PAUSE)
                        )
                        status = "翻译已暂停"
                    }
                    FlowUtilityAction("继续", Icons.Default.PlayArrow, Modifier.weight(1f)) {
                        activity.startService(
                            Intent(activity, ScreenTranslateService::class.java)
                                .setAction(ScreenTranslateService.ACTION_RESUME)
                        )
                        status = "翻译已继续"
                    }
                    FlowUtilityAction("停止", Icons.Default.Stop, Modifier.weight(1f), danger = true) {
                        activity.startService(
                            Intent(activity, ScreenTranslateService::class.java)
                                .setAction(ScreenTranslateService.ACTION_STOP)
                        )
                        status = "悬浮框已关闭"
                    }
                }

                FlowGlassPanel {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            Icons.Default.CheckCircle,
                            null,
                            tint = if (offlineModelsReady) WaterCyan else WaterBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f)) {
                            Text("运行状态", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                status,
                                color = Muted,
                                fontSize = 10.sp,
                                lineHeight = 15.sp,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Text(
                    "SCREEN TRANSLATOR  ·  FLOW GLASS  ·  V1.5.0",
                    modifier = Modifier.fillMaxWidth().padding(top = 1.dp, bottom = 12.dp),
                    color = Muted.copy(alpha = 0.55f),
                    fontSize = 9.sp,
                    letterSpacing = 1.1.sp
                )
            }
        }
    }
}

@Composable
private fun FlowGlassPanel(content: @Composable ColumnScope.() -> Unit) {
    val transition = rememberInfiniteTransition(label = "liquid-panel")
    val drift by transition.animateFloat(
        initialValue = -14f,
        targetValue = 18f,
        animationSpec = infiniteRepeatable(
            animation = tween(4200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "panel-water-drift"
    )
    val shape = RoundedCornerShape(25.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .shadow(17.dp, shape)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xB32B526B), Color(0xAA17364D), Color(0xC20C2234))))
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(Color(0xD9F2FFFF), Color(0x8873D9E1), Color(0x5587AFC8), Color(0xA9FFFFFF))
                ),
                shape
            )
    ) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset(x = 36.dp, y = drift.dp)
                .size(142.dp)
                .background(
                    Brush.radialGradient(listOf(Color(0x557BE7F3), Color(0x2267C1D8), Color.Transparent)),
                    CircleShape
                )
        )
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .offset(x = (-38).dp, y = (-drift * 0.65f).dp)
                .size(118.dp)
                .background(
                    Brush.radialGradient(listOf(Color(0x446CA9E6), Color(0x1660C1CB), Color.Transparent)),
                    CircleShape
                )
        )
        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0x18FFFFFF), Color.Transparent, Color(0x0DFFFFFF))))
                .padding(horizontal = 17.dp, vertical = 16.dp),
            content = content
        )
    }
}

@Composable
private fun FlowSectionTitle(title: String, caption: String) {
    Column {
        Text(title, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(3.dp))
        Text(
            caption,
            color = WaterCyan.copy(alpha = 0.84f),
            fontSize = 8.sp,
            letterSpacing = 1.35.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun FlowLanguagePill(code: String, label: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(15.dp)
    Row(
        modifier
            .clip(shape)
            .background(Color(0x365B9CB4))
            .border(1.dp, Color.White.copy(alpha = 0.15f), shape)
            .padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(code, color = WaterCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(7.dp))
        Text(label, color = Ink, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun FlowModeTile(
    title: String,
    subtitle: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    FlowGlassButton(
        modifier = modifier.height(75.dp),
        tint = accent,
        selected = selected,
        onClick = onClick
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(29.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = if (selected) 0.24f else 0.10f)),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(Icons.Default.CheckCircle, null, tint = accent, modifier = Modifier.size(17.dp))
                } else {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(accent.copy(alpha = 0.75f)))
                }
            }
            Spacer(Modifier.width(8.dp))
            Column {
                Text(title, color = Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(subtitle, color = Muted, fontSize = 9.sp)
            }
        }
    }
}

@Composable
private fun FlowStatusPill(title: String, ready: Boolean) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .clip(shape)
            .background(if (ready) Color(0x253FC5B6) else Color(0x1FFFFFFF))
            .border(1.dp, if (ready) WaterCyan.copy(alpha = 0.46f) else Color.White.copy(alpha = 0.13f), shape)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (ready) WaterCyan else Muted))
        Spacer(Modifier.width(6.dp))
        Text(title, color = if (ready) WaterCyan else Muted, fontSize = 9.sp)
    }
}

@Composable
private fun FlowUtilityAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (danger) Color(0xFFFF9EA8) else WaterBlue
    FlowGlassButton(modifier = modifier.height(47.dp), tint = tint, onClick = onClick) {
        Row(
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, color = if (danger) tint else Ink, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Clipped custom glass control: no Material Surface or rectangular ripple remains underneath. */
@Composable
private fun FlowGlassButton(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    tint: Color = WaterBlue,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.965f else 1f,
        animationSpec = tween(if (pressed) 65 else 160),
        label = "water-button-press"
    )
    val rim = when {
        pressed -> Color.White.copy(alpha = 0.96f)
        selected -> tint.copy(alpha = 0.85f)
        else -> Color.White.copy(alpha = 0.28f)
    }
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationY = if (pressed) 1.5f else 0f
            }
            .clip(shape)
            .background(
                Brush.linearGradient(
                    when {
                        pressed -> listOf(tint.copy(alpha = 0.55f), Color(0xCC183D51), tint.copy(alpha = 0.28f))
                        selected -> listOf(tint.copy(alpha = 0.24f), Color(0xA52A5369), Color(0xA51A3B50))
                        else -> listOf(Color(0x9B426A82), Color(0xA41B4057), Color(0xB20D293C))
                    }
                )
            )
            .border(
                if (pressed) 1.7.dp else 1.dp,
                Brush.linearGradient(
                    if (pressed) listOf(Color.White, tint, Color.White.copy(alpha = 0.82f))
                    else listOf(rim, Color.White.copy(alpha = 0.24f), tint.copy(alpha = 0.34f))
                ),
                shape
            )
            .clickable(interactionSource = interactions, indication = null, enabled = enabled, onClick = onClick)
    ) {
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (pressed) 0.21f else 0.13f),
                            Color.Transparent,
                            tint.copy(alpha = if (pressed) 0.12f else 0.035f)
                        )
                    )
                )
        )
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .width(2.dp)
                .height(32.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = if (pressed) 0.92f else 0.46f), Color.Transparent)
                    )
                )
        )
        content()
    }
}
