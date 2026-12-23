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
import androidx.compose.foundation.layout.matchParentSize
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
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap

private val Ink = Color(0xFFF7FBFF)
private val Muted = Color(0xFFD5E6F5)
private val Aqua = Color(0xFF6FE8F1)
private val Sky = Color(0xFF83C8FF)
private val LocalGlassTransparency = staticCompositionLocalOf { 0.85f }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(24, 55, 92)
        window.navigationBarColor = android.graphics.Color.rgb(20, 45, 78)
        window.decorView.systemUiVisibility = 0
        setContent { TranslatorHome(this) }
    }
}

@Composable
private fun TranslatorHome(activity: MainActivity) {
    val prefs = remember { activity.getSharedPreferences("translator_setup", Context.MODE_PRIVATE) }
    var selectedJapaneseSource by remember {
        mutableStateOf(prefs.getBoolean("source_is_japanese", false))
    }
    var translationBackgroundOpacity by remember {
        mutableFloatStateOf(prefs.getFloat("translation_background_opacity", 0.70f))
    }
    var glassTransparency by remember {
        mutableFloatStateOf(prefs.getFloat("liquid_glass_transparency", 0.85f))
    }
    var status by remember { mutableStateOf("准备就绪 · 在线翻译") }

    // Remove the legacy private NLLB cache after moving to the online-only release.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            File(activity.filesDir, "models/nllb-200-distilled-600M-mobile").deleteRecursively()
            File(activity.filesDir, "models/nllb-import-staging").deleteRecursively()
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
                putExtra(ScreenTranslateService.EXTRA_SOURCE_JAPANESE, selectedJapaneseSource)
                putExtra(
                    ScreenTranslateService.EXTRA_TRANSLATION_BACKGROUND_OPACITY,
                    translationBackgroundOpacity
                )
            }
            ContextCompat.startForegroundService(activity, service)
            status = "悬浮翻译已启动 · " +
                (if (selectedJapaneseSource) "日文→中文" else "英文→中文") + " · 在线"
        } else {
            status = "未授予屏幕录制权限"
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Aqua,
            secondary = Sky,
            background = Color(0xFF183A63),
            surface = Color(0xFF234B74),
            onSurface = Ink
        )
    ) {
      CompositionLocalProvider(LocalGlassTransparency provides glassTransparency) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF15345C), Color(0xFF367BB5), Color(0xFF1B416B))
                    )
                )
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val glow1 = Offset(size.width * 0.88f, size.height * 0.10f)
                val glow2 = Offset(size.width * 0.08f, size.height * 0.72f)
                val glow3 = Offset(size.width * 0.78f, size.height * 0.56f)
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0xAA77D8FF), Color(0x4471BFF2), Color.Transparent),
                        center = glow1,
                        radius = size.minDimension * 0.72f
                    ),
                    center = glow1,
                    radius = size.minDimension * 0.72f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0x668DEBFA), Color(0x2278D8EF), Color.Transparent),
                        center = glow2,
                        radius = size.minDimension * 0.66f
                    ),
                    center = glow2,
                    radius = size.minDimension * 0.66f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0x5587AFFF), Color.Transparent),
                        center = glow3,
                        radius = size.minDimension * 0.48f
                    ),
                    center = glow3,
                    radius = size.minDimension * 0.48f
                )
                val lightShaft = Path().apply {
                    moveTo(size.width * 0.70f, 0f)
                    lineTo(size.width * 0.84f, 0f)
                    lineTo(size.width * 0.30f, size.height)
                    lineTo(size.width * 0.18f, size.height)
                    close()
                }
                drawPath(
                    lightShaft,
                    Brush.linearGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = 0.12f), Color.Transparent),
                        start = Offset(size.width * 0.72f, 0f),
                        end = Offset(size.width * 0.25f, size.height)
                    )
                )
            }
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
                        Text("英文 / 日文在线翻译 · 清透液态玻璃界面。", color = Muted, fontSize = 11.sp)
                    }
                }

                LiquidGlassPanel {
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
                            Text("画面轻量检测目标：每秒约 25 次", color = Muted, fontSize = 10.sp)
                        }
                        Text(
                            "只有 OCR 确认识别文字发生变化，才会启动翻译；画面动画不重复翻译。",
                            color = Muted,
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                LiquidGlassPanel {
                    Column {
                        SectionTitle("在线翻译", "ONLINE TRANSLATION")
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "仅使用网络翻译服务，支持英文→中文与日文→中文。识别到新文字后并行请求，并按阅读顺序合并为连续译文块。",
                            color = Muted,
                            fontSize = 11.sp,
                            lineHeight = 17.sp
                        )
                    }
                }

                LiquidGlassPanel {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle("译文白底覆盖透明度", "TRANSLATION BACKGROUND OPACITY")
                            Spacer(Modifier.weight(1f))
                            Text(
                                (translationBackgroundOpacity * 100).toInt().toString() + "%",
                                color = Ink,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Slider(
                            value = translationBackgroundOpacity,
                            onValueChange = {
                                translationBackgroundOpacity = it
                                prefs.edit().putFloat("translation_background_opacity", it).apply()
                            },
                            valueRange = 0f..1f
                        )
                        Text("调整译文下方白色底层的不透明度；默认 70%，不影响悬浮框边框。", color = Muted, fontSize = 10.sp)
                    }
                }

                LiquidGlassPanel {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle("液态玻璃透明度", "LIQUID GLASS TRANSPARENCY")
                            Spacer(Modifier.weight(1f))
                            Text(
                                (glassTransparency * 100).toInt().toString() + "%",
                                color = Ink,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Slider(
                            value = glassTransparency,
                            onValueChange = {
                                glassTransparency = it
                                prefs.edit().putFloat("liquid_glass_transparency", it).apply()
                            },
                            valueRange = 0f..1f
                        )
                        Text(
                            "数值越高，玻璃底色越透明；边缘反射、折射和镜面高光始终保留。",
                            color = Muted,
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                LiquidGlassPanel {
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
                        if (!Settings.canDrawOverlays(activity)) {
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

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.CheckCircle, null, tint = Aqua, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("当前状态", color = Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            status,
                            color = Muted,
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Text(
                    "SCREEN TRANSLATOR  ·  LIQUID GLASS  ·  V1.0.6",
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp),
                    color = Muted.copy(alpha = 0.65f),
                    fontSize = 8.sp,
                    letterSpacing = 1.05.sp
                )
            }
        }
    }
}

@Composable
private fun LiquidGlassPanel(
    content: @Composable ColumnScope.() -> Unit
) {
    val transparency = LocalGlassTransparency.current.coerceIn(0f, 1f)
    val tintAlpha = (0.31f - transparency * 0.22f).coerceIn(0.08f, 0.31f)
    val shape = RoundedCornerShape(24.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = tintAlpha + 0.055f),
                        Color(0xFF9DDFFF).copy(alpha = tintAlpha * 0.78f),
                        Color(0xFFB5E6FF).copy(alpha = tintAlpha * 0.66f)
                    )
                ),
                shape
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.98f),
                        Color(0xFFB8F0FF).copy(alpha = 0.68f),
                        Color.White.copy(alpha = 0.26f),
                        Color(0xFFDAF7FF).copy(alpha = 0.92f)
                    )
                ),
                shape
            )
    ) {
        Canvas(Modifier.matchParentSize()) {
            val band = Path().apply {
                moveTo(size.width * 0.66f, 0f)
                lineTo(size.width * 0.82f, 0f)
                lineTo(size.width * 0.48f, size.height)
                lineTo(size.width * 0.36f, size.height)
                close()
            }
            drawPath(
                band,
                Brush.linearGradient(
                    listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.20f),
                        Color.White.copy(alpha = 0.055f),
                        Color.Transparent
                    ),
                    start = Offset(size.width * 0.78f, 0f),
                    end = Offset(size.width * 0.40f, size.height)
                )
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.18f),
                topLeft = Offset(1.2.dp.toPx(), 1.2.dp.toPx()),
                size = Size(size.width - 2.4.dp.toPx(), size.height - 2.4.dp.toPx()),
                cornerRadius = CornerRadius(23.dp.toPx()),
                style = Stroke(width = 0.65.dp.toPx())
            )
            drawLine(
                Brush.horizontalGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.52f), Color.Transparent)
                ),
                start = Offset(size.width * 0.12f, 1.5.dp.toPx()),
                end = Offset(size.width * 0.88f, 1.5.dp.toPx()),
                strokeWidth = 1.1.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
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
            .border(1.dp, Aqua, CircleShape)
    )
}

@Composable
private fun LanguageChip(code: String, label: String, modifier: Modifier = Modifier) {
    val transparency = LocalGlassTransparency.current
    val tintAlpha = (0.29f - transparency * 0.20f).coerceIn(0.07f, 0.29f)
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = tintAlpha + 0.06f),
                        Color(0xFF9FDFFF).copy(alpha = tintAlpha * 0.82f)
                    )
                ),
                shape
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.96f), Color(0xFFB9EDFF).copy(alpha = 0.54f), Color.White.copy(alpha = 0.78f))
                ),
                shape
            )
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawLine(
                Brush.horizontalGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.48f), Color.Transparent)
                ),
                Offset(size.width * 0.16f, 1.dp.toPx()),
                Offset(size.width * 0.84f, 1.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(code, color = Ink, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(7.dp))
            Text(label, color = Ink, fontSize = 10.sp, fontWeight = FontWeight.Medium)
        }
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
    // Transparent at rest. A soft rounded pill briefly expands and rebounds on every tap.
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    var tapPulse by remember { mutableStateOf(false) }
    val motion by animateFloatAsState(
        targetValue = when {
            pressed -> 1f
            tapPulse -> 0.82f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.34f, stiffness = 420f),
        label = "mode-button-pill"
    )
    val transparency = LocalGlassTransparency.current
    val tintAlpha = (0.30f - transparency * 0.21f).coerceIn(0.08f, 0.30f)

    LaunchedEffect(tapPulse) {
        if (tapPulse) {
            delay(220L)
            tapPulse = false
        }
    }

    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .height(70.dp)
            .graphicsLayer {
                scaleX = 1f + motion * 0.060f
                scaleY = 1f - motion * 0.075f
            }
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = tintAlpha + 0.07f + motion * 0.08f),
                        tint.copy(alpha = tintAlpha * 0.82f + motion * 0.08f),
                        Color(0xFFB9E8FF).copy(alpha = tintAlpha * 0.72f)
                    )
                ),
                shape
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.98f), tint.copy(alpha = 0.72f), Color.White.copy(alpha = 0.78f))
                ),
                shape
            )
            .clickable(
                interactionSource = interactions,
                indication = null,
                onClick = {
                    tapPulse = true
                    onClick()
                }
            )
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val shine = Path().apply {
                moveTo(size.width * 0.64f, 0f)
                lineTo(size.width * 0.78f, 0f)
                lineTo(size.width * 0.48f, size.height)
                lineTo(size.width * 0.36f, size.height)
                close()
            }
            drawPath(
                shine,
                Brush.linearGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.22f), Color.Transparent),
                    start = Offset(size.width * 0.76f, 0f),
                    end = Offset(size.width * 0.38f, size.height)
                )
            )
            drawLine(
                Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.64f), Color.Transparent)),
                Offset(size.width * 0.12f, 1.2.dp.toPx()),
                Offset(size.width * 0.88f, 1.2.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
                cap = StrokeCap.Round
            )
            if (motion > 0.001f) {
                val insetX = size.width * 0.025f
                val insetY = size.height * 0.12f
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.24f * motion),
                            tint.copy(alpha = 0.13f * motion),
                            Color.White.copy(alpha = 0.08f * motion)
                        )
                    ),
                    topLeft = Offset(insetX, insetY),
                    size = Size(size.width - insetX * 2f, size.height - insetY * 2f),
                    cornerRadius = CornerRadius(size.height * 0.42f)
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.18f * motion),
                    radius = size.minDimension * 0.27f,
                    center = Offset(size.width * 0.5f, size.height * 0.5f)
                )
            }
        }
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 9.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(28.dp)
                    .border(1.dp, tint.copy(alpha = if (selected) 0.95f else 0.45f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(Icons.Default.CheckCircle, null, tint = tint, modifier = Modifier.size(17.dp))
                } else {
                    Box(Modifier.size(6.dp).border(1.dp, tint, CircleShape))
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

/** Shared liquid press feedback: a soft capsule expands on contact and springs back. */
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
    val motion by animateFloatAsState(
        targetValue = when {
            pressed -> 1f
            tapPulse -> 0.84f
            else -> 0f
        },
        animationSpec = spring(dampingRatio = 0.30f, stiffness = 390f),
        label = "liquid-pill-motion"
    )
    val transparency = LocalGlassTransparency.current
    val tintAlpha = (0.31f - transparency * 0.22f).coerceIn(0.08f, 0.31f)

    val glassBrush = Brush.verticalGradient(
        when {
            pressed || tapPulse -> listOf(
                Color.White.copy(alpha = tintAlpha + motion * 0.12f),
                tint.copy(alpha = tintAlpha * 0.80f + motion * 0.10f),
                Color.White.copy(alpha = tintAlpha + motion * 0.06f)
            )
            selected -> listOf(
                Color.White.copy(alpha = tintAlpha + 0.08f),
                tint.copy(alpha = tintAlpha * 0.92f),
                Color(0xFFBDEAFF).copy(alpha = tintAlpha * 0.84f)
            )
            else -> listOf(
                Color.White.copy(alpha = tintAlpha + 0.045f),
                Color(0xFF9DDFFF).copy(alpha = tintAlpha * 0.82f),
                Color(0xFFBDEAFF).copy(alpha = tintAlpha * 0.70f)
            )
        }
    )
    val rimBrush = Brush.linearGradient(
        when {
            pressed || tapPulse || selected -> listOf(
                Color.White.copy(alpha = 1f),
                tint.copy(alpha = 0.82f),
                Color(0xFFDDF7FF).copy(alpha = 0.95f)
            )
            else -> listOf(
                Color.White.copy(alpha = 0.96f),
                Color(0xFFB8ECFF).copy(alpha = 0.58f),
                Color(0xFFFDFEFF).copy(alpha = 0.90f)
            )
        }
    )

    LaunchedEffect(tapPulse) {
        if (tapPulse) {
            delay(220L)
            tapPulse = false
        }
    }

    Box(
        modifier
            .graphicsLayer {
                scaleX = 1f + motion * 0.065f
                scaleY = 1f - motion * 0.080f
            }
            .clip(shape)
            .background(glassBrush, shape)
            .border(1.dp, rimBrush, shape)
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
        Canvas(Modifier.fillMaxSize()) {
            // Broad diagonal mirror reflection, clipped to the rounded glass capsule.
            val mirrorBand = Path().apply {
                moveTo(size.width * 0.66f, 0f)
                lineTo(size.width * 0.80f, 0f)
                lineTo(size.width * 0.48f, size.height)
                lineTo(size.width * 0.36f, size.height)
                close()
            }
            drawPath(
                mirrorBand,
                Brush.linearGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.06f), Color.Transparent),
                    start = Offset(size.width * 0.78f, 0f),
                    end = Offset(size.width * 0.38f, size.height)
                )
            )
            // Keep the specular line fully inside the rounded button to avoid edge artifacts.
            val reflection = Path().apply {
                moveTo(size.width * 0.08f, size.height * 0.10f)
                cubicTo(
                    size.width * 0.28f, size.height * 0.02f,
                    size.width * 0.66f, size.height * 0.16f,
                    size.width * 0.92f, size.height * 0.08f
                )
            }
            drawPath(
                reflection,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.78f),
                        Color.White.copy(alpha = 0.30f),
                        Color.Transparent
                    )
                ),
                style = Stroke(width = 1.15.dp.toPx(), cap = StrokeCap.Round)
            )

            if (motion > 0.001f) {
                val insetX = size.width * 0.035f
                val insetY = size.height * 0.17f
                drawRoundRect(
                    color = tint.copy(alpha = 0.16f * motion),
                    topLeft = Offset(insetX, insetY),
                    size = Size(size.width - insetX * 2f, size.height - insetY * 2f),
                    cornerRadius = CornerRadius(size.height * 0.44f)
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.20f * motion),
                    radius = size.minDimension * 0.30f,
                    center = Offset(size.width * 0.5f, size.height * 0.5f)
                )
            }
        }
        content()
    }
}
