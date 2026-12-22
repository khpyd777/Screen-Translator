package com.screentranslator.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch

private val Ink = Color(0xFFF5F7FF)
private val Muted = Color(0xFFAAB5CC)
private val GlassBlue = Color(0xFF8EBBFF)
private val GlassCyan = Color(0xFF7DE6E9)
private val GlassViolet = Color(0xFFB2A2FF)
private val DeepNight = Color(0xFF080D19)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 13, 25)
        window.navigationBarColor = android.graphics.Color.rgb(8, 13, 25)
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
            offlineModelsReady = chineseModelReady && japaneseModelReady
            prefs.edit().putBoolean("offline_models_ready", offlineModelsReady).apply()
            status = if (offlineModelsReady) {
                "离线资源已验证，可以离线使用"
            } else {
                "尚未检测到完整离线资源"
            }
        } catch (error: Exception) {
            offlineModelsReady = false
            chineseModelReady = false
            japaneseModelReady = false
            prefs.edit().putBoolean("offline_models_ready", false).apply()
            status = "模型检查失败：${error.message ?: error.javaClass.simpleName}"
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
            status = if (online) "悬浮框已启动 · 在线翻译" else "悬浮框已启动 · 严格离线翻译"
        } else {
            status = "未授予屏幕录制权限"
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = GlassBlue,
            secondary = GlassCyan,
            background = DeepNight,
            surface = Color(0xFF17243A),
            onSurface = Ink
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF080D19),
                            Color(0xFF121A30),
                            Color(0xFF14263A),
                            Color(0xFF0A1322),
                            Color(0xFF080D19)
                        )
                    )
                )
        ) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 88.dp, y = (-54).dp)
                    .size(250.dp)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0x665F73D6), Color(0x225F73D6), Color.Transparent)
                        ),
                        CircleShape
                    )
            )
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = (-92).dp, y = 70.dp)
                    .size(270.dp)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0x5540B9C9), Color(0x1940B9C9), Color.Transparent)
                        ),
                        CircleShape
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 19.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 5.dp, bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF8D9BFF), Color(0xFF57D7DE), Color(0xFF759CFF))
                                ),
                                RoundedCornerShape(18.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Translate,
                            contentDescription = null,
                            tint = Color(0xFF091321),
                            modifier = Modifier.size(27.dp)
                        )
                    }
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "屏幕实时翻译器",
                            color = Ink,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "SCREEN TRANSLATOR  ·  1.3.9",
                            color = GlassCyan,
                            fontSize = 9.sp,
                            letterSpacing = 1.35.sp
                        )
                    }
                    GlassTag("LIVE GLASS")
                }

                GlassPanel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("屏幕内容，实时变成中文", color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(5.dp))
                            Text("自动识别英文与日文，只翻译选框范围", color = Muted, fontSize = 12.sp)
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .background(
                                    Brush.linearGradient(listOf(Color(0x445E8DFF), Color(0x3350D8D4))),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Bolt, null, tint = GlassCyan, modifier = Modifier.size(25.dp))
                        }
                    }
                    Spacer(Modifier.height(17.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        InfoCapsule("EN", "英语 → 中文", Modifier.weight(1f))
                        InfoCapsule("JA", "日语 → 中文", Modifier.weight(1f))
                    }
                }

                GlassPanel {
                    PanelHeading("翻译模式", "TRANSLATION MODE")
                    Spacer(Modifier.height(13.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ModeTile(
                            title = "在线翻译",
                            subtitle = "需要互联网",
                            selected = online,
                            accent = GlassBlue,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                online = true
                                prefs.edit().putBoolean("online_mode", true).apply()
                                status = "已切换在线翻译"
                            }
                        )
                        ModeTile(
                            title = "离线翻译",
                            subtitle = "模型下载后使用",
                            selected = !online,
                            accent = GlassCyan,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                online = false
                                prefs.edit().putBoolean("online_mode", false).apply()
                                status = if (offlineModelsReady) {
                                    "已切换严格离线模式，不会回退到在线接口"
                                } else {
                                    "已切换严格离线模式，请先下载中文目标与日语源模型"
                                }
                            }
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (online) {
                            "当前为在线模式，翻译请求会通过网络服务发送。"
                        } else {
                            "当前为严格离线模式。缺少模型会明确报错，不会自动回退到在线翻译。"
                        },
                        color = Muted,
                        fontSize = 11.sp,
                        lineHeight = 17.sp
                    )
                }

                GlassPanel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            PanelHeading("离线语言模型", "ON-DEVICE LANGUAGE PACKS")
                            Spacer(Modifier.height(5.dp))
                            Text(
                                "中文目标模型 + 日语源模型；英语源模型为 ML Kit 内置模型",
                                color = Muted,
                                fontSize = 11.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .background(Color(0x2258DCCF), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.CloudDownload,
                                null,
                                tint = if (offlineModelsReady) GlassCyan else Muted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModelStatePill("中文目标模型", chineseModelReady)
                        ModelStatePill("日语源模型", japaneseModelReady)
                    }
                    Spacer(Modifier.height(13.dp))
                    Button(
                        enabled = !downloadingModels && !checkingModels,
                        onClick = {
                            downloadingModels = true
                            status = "正在检查网络与 Google Play 服务…"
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
                                        throw IllegalStateException("下载结束，但中文目标模型或日语源模型未完成安装")
                                    }
                                    prefs.edit().putBoolean("offline_models_ready", true).apply()
                                    status = "中文目标模型与日语源模型已下载并验证"
                                } catch (error: Exception) {
                                    val modelStates = runCatching { modelEngine.requiredModelStates() }.getOrNull()
                                    chineseModelReady = modelStates?.first == true
                                    japaneseModelReady = modelStates?.second == true
                                    offlineModelsReady = chineseModelReady && japaneseModelReady
                                    prefs.edit().putBoolean("offline_models_ready", offlineModelsReady).apply()
                                    val details = generateSequence(error as Throwable?) { it.cause }
                                        .mapNotNull { cause ->
                                            cause.message?.let { "${cause.javaClass.simpleName}: $it" }
                                        }
                                        .joinToString(" → ")
                                    status = details.ifBlank { error.javaClass.simpleName }.take(420)
                                } finally {
                                    modelEngine.close()
                                    downloadingModels = false
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF647CE6),
                            contentColor = Color.White,
                            disabledContainerColor = Color(0xFF3E4D70),
                            disabledContentColor = Muted
                        ),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp)
                    ) {
                        if (downloadingModels) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(17.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("正在下载模型…", fontWeight = FontWeight.SemiBold)
                        } else {
                            Icon(Icons.Default.CloudDownload, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when {
                                    checkingModels -> "正在检查模型…"
                                    offlineModelsReady -> "重新检查 / 下载模型"
                                    else -> "安装 / 修复离线模型"
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Spacer(Modifier.height(9.dp))
                    Text(
                        when {
                            checkingModels -> "正在读取设备上的模型安装状态…"
                            downloadingModels -> status
                            offlineModelsReady -> "中文目标与日语源模型均已安装，可断网使用离线翻译。"
                            else -> status.ifBlank { "点击上方按钮开始下载。" }
                        },
                        color = if (downloadingModels) GlassCyan else Muted,
                        fontSize = 11.sp,
                        lineHeight = 17.sp,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!downloadingModels && !checkingModels && !offlineModelsReady) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "使用 Google 官方模型管理服务安装；ML Kit 不支持将外部 ZIP 模型包导入其模型库。",
                            color = Muted.copy(alpha = 0.76f),
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                GlassPanel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PanelHeading("译文外观", "OVERLAY APPEARANCE")
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${(opacity * 100).toInt()}%",
                            color = GlassCyan,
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
                        "调整透明度。左上角眼睛按钮可以收起移动标签；眼睛会保留，方便再次展开。",
                        color = Muted,
                        fontSize = 11.sp,
                        lineHeight = 17.sp
                    )
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .shadow(12.dp, RoundedCornerShape(19.dp))
                        .clickable {
                            if (!online && !offlineModelsReady) {
                                status = "离线资源未就绪：请下载中文目标模型和日语源模型"
                            } else if (!Settings.canDrawOverlays(activity)) {
                                activity.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${activity.packageName}")
                                    )
                                )
                                status = "请先允许显示在其他应用上层，再返回开始翻译"
                            } else {
                                val manager = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                captureLauncher.launch(manager.createScreenCaptureIntent())
                            }
                        },
                    shape = RoundedCornerShape(19.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.23f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF8498FF), Color(0xFF5F9FD8), Color(0xFF46C5C5))
                                ),
                                RoundedCornerShape(19.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.PlayArrow, null, tint = Color(0xFF071321))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "开始实时翻译",
                                color = Color(0xFF071321),
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("·  1 秒检测变化", color = Color(0xFF142942), fontSize = 11.sp)
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    UtilityAction("暂停", Icons.Default.Pause, Modifier.weight(1f)) {
                        activity.startService(
                            Intent(activity, ScreenTranslateService::class.java)
                                .setAction(ScreenTranslateService.ACTION_PAUSE)
                        )
                        status = "翻译已暂停"
                    }
                    UtilityAction("继续", Icons.Default.PlayArrow, Modifier.weight(1f)) {
                        activity.startService(
                            Intent(activity, ScreenTranslateService::class.java)
                                .setAction(ScreenTranslateService.ACTION_RESUME)
                        )
                        status = "翻译已继续"
                    }
                    UtilityAction("停止", Icons.Default.Stop, Modifier.weight(1f), danger = true) {
                        activity.startService(
                            Intent(activity, ScreenTranslateService::class.java)
                                .setAction(ScreenTranslateService.ACTION_STOP)
                        )
                        status = "悬浮框已关闭"
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0x55202D46),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.11f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            null,
                            tint = if (offlineModelsReady) GlassCyan else GlassBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(9.dp))
                        Text(
                            status,
                            color = Ink,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Text(
                    "SCREEN TRANSLATOR  ·  PRIVATE BUILD  ·  V1.3.9",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 14.dp),
                    color = Muted.copy(alpha = 0.55f),
                    fontSize = 9.sp,
                    letterSpacing = 1.1.sp
                )
            }
        }
    }
}

@Composable
private fun GlassPanel(content: @Composable ColumnScope.() -> Unit) {
    val reflection = rememberInfiniteTransition(label = "glass-surface")
    val shine by reflection.animateFloat(
        initialValue = -0.85f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6200, easing = LinearEasing)
        ),
        label = "glass-sheen"
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(18.dp, RoundedCornerShape(25.dp))
            .clip(RoundedCornerShape(25.dp)),
        shape = RoundedCornerShape(25.dp),
        color = Color(0x70445F7A),
        border = BorderStroke(
            1.dp,
            Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = 0.44f),
                    Color(0x7CBCE0F2),
                    Color(0x44FFFFFF),
                    Color(0x4487B6D1)
                )
            )
        )
    ) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(25.dp))) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color(0x38FFFFFF),
                                Color(0x172D4562),
                                Color(0x208AC3DC),
                                Color(0x0BFFFFFF)
                            )
                        )
                    )
            )
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .offset(x = (shine * 290f).dp, y = (-38).dp)
                    .size(width = 78.dp, height = 190.dp)
                    .graphicsLayer(rotationZ = 17f, alpha = 0.15f)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.86f),
                                GlassCyan.copy(alpha = 0.24f),
                                Color.Transparent
                            )
                        )
                    )
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.5.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.92f),
                                GlassCyan.copy(alpha = 0.48f),
                                Color.Transparent
                            )
                        )
                    )
                    .align(Alignment.TopCenter)
            )
            Column(
                modifier = Modifier
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0x18FFFFFF), Color(0x06233852), Color(0x12FFFFFF))
                        )
                    )
                    .padding(horizontal = 18.dp, vertical = 17.dp),
                content = content
            )
        }
    }
}

@Composable
private fun PanelHeading(title: String, caption: String) {
    Column {
        Text(title, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(3.dp))
        Text(caption, color = GlassCyan.copy(alpha = 0.8f), fontSize = 8.sp, letterSpacing = 1.25.sp)
    }
}

@Composable
private fun GlassTag(text: String) {
    Surface(
        color = Color(0x334E75A8),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.15f))
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
            color = GlassBlue,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp
        )
    }
}

@Composable
private fun InfoCapsule(number: String, label: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = Color(0x382F4968),
        shape = RoundedCornerShape(11.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(number, color = GlassCyan, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(5.dp))
            Text(label, color = Ink, fontSize = 10.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun ModeTile(
    title: String,
    subtitle: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(74.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) accent.copy(alpha = 0.16f) else Color(0x22263248),
        border = BorderStroke(
            1.dp,
            if (selected) accent.copy(alpha = 0.58f) else Color.White.copy(alpha = 0.11f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(29.dp)
                    .background(accent.copy(alpha = if (selected) 0.20f else 0.09f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(Icons.Default.CheckCircle, null, tint = accent, modifier = Modifier.size(17.dp))
                } else {
                    Box(Modifier.size(7.dp).background(accent.copy(alpha = 0.65f), CircleShape))
                }
            }
            Spacer(Modifier.width(9.dp))
            Column {
                Text(title, color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(subtitle, color = Muted, fontSize = 9.sp)
            }
        }
    }
}

@Composable
private fun ModelStatePill(title: String, ready: Boolean) {
    Surface(
        color = if (ready) Color(0x223CCEBE) else Color(0x22FFFFFF),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(
            1.dp,
            if (ready) GlassCyan.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.12f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .background(if (ready) GlassCyan else Muted, CircleShape)
            )
            Spacer(Modifier.width(6.dp))
            Text(title, color = if (ready) GlassCyan else Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun UtilityAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (danger) Color(0xFFFFA1AA) else GlassBlue
    Surface(
        modifier = modifier
            .height(48.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = Color(0x44233048),
        border = BorderStroke(
            1.dp,
            if (danger) tint.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.13f)
        )
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text(label, color = if (danger) tint else Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
