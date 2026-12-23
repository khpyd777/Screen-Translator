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
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap

private val Ink = Color(0xFF101418)
private val Muted = Color(0xFF35424A)
private val Aqua = Color(0xFF3FBFC0)
private val Sky = Color(0xFF66AEE8)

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
    var selectedJapaneseSource by remember {
        mutableStateOf(prefs.getBoolean("source_is_japanese", false))
    }
    var opacity by remember { mutableFloatStateOf(prefs.getFloat("overlay_opacity", 0.88f)) }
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
                putExtra(ScreenTranslateService.EXTRA_OPACITY, opacity)
            }
            ContextCompat.startForegroundService(activity, service)
            status = "悬浮翻译已启动 · " +
                (if (selectedJapaneseSource) "日文→中文" else "英文→中文") + " · 在线"
        } else {
            status = "未授予屏幕录制权限"
        }
    }

    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Aqua,
            secondary = Sky,
            background = Color(0xFFFBFDFF),
            surface = Color.White,
            onSurface = Ink
        )
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xFFFBFDFF))
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val glow1 = Offset(size.width * 0.92f, size.height * 0.07f)
                val glow2 = Offset(size.width * 0.06f, size.height * 0.78f)
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0x267FE5E7), Color(0x1079CBEA), Color.Transparent),
                        center = glow1,
                        radius = size.minDimension * 0.62f
                    ),
                    center = glow1,
                    radius = size.minDimension * 0.62f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0x1C83C9EF), Color(0x0D86DED2), Color.Transparent),
                        center = glow2,
                        radius = size.minDimension * 0.55f
                    ),
                    center = glow2,
                    radius = size.minDimension * 0.55f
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

                LiquidGlassPanel {
                    Column {
                        SectionTitle("在线翻译", "ONLINE TRANSLATION")
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "仅使用网络翻译服务，支持英文→中文与日文→中文。识别到新文字后会并行请求，并逐段显示结果。",
                            color = Muted,
                            fontSize = 11.sp,
                            lineHeight = 17.sp
                        )
                    }
                }

                LiquidGlassPanel {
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
                        Text("调整译文与发光边框的透明度；翻译框内部保持透明。", color = Muted, fontSize = 10.sp)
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
                    "SCREEN TRANSLATOR  ·  LIQUID GLASS  ·  V1.9.2",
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
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .shadow(9.dp, shape)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xF9FFFFFF), Color(0xF4F8FCFF), Color(0xEAF0F8FC))
                ),
                shape
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(Color.White, Color(0xA8B9E8F0), Color(0x80AFC7E0), Color.White)
                ),
                shape
            )
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val highlight = Path().apply {
                moveTo(-size.width * 0.08f, size.height * 0.18f)
                cubicTo(
                    size.width * 0.20f, -size.height * 0.05f,
                    size.width * 0.66f, size.height * 0.11f,
                    size.width * 1.06f, size.height * 0.02f
                )
            }
            drawPath(
                highlight,
                Brush.linearGradient(
                    listOf(Color(0xCFFFFFFF), Color(0x55FFFFFF), Color.Transparent)
                ),
                style = Stroke(width = 17.dp.toPx(), cap = StrokeCap.Round)
            )
            val reflectionCenter = Offset(size.width * 0.92f, size.height * 0.10f)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color(0x35FFFFFF), Color(0x1477D6E6), Color.Transparent),
                    center = reflectionCenter,
                    radius = size.minDimension * 0.82f
                ),
                radius = size.minDimension * 0.82f,
                center = reflectionCenter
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
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(listOf(Color(0xBFFFFFFF), Color(0x68EAF7FC))),
                shape
            )
            .border(
                1.dp,
                Brush.linearGradient(listOf(Color.White, Color(0x99A8D5E4), Color.White)),
                shape
            )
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
                Text(detail, color = Ink, fontSize = 9.sp)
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

/** Reflective liquid-glass button. Every visual layer is clipped to the same rounded shape. */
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

    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.965f
            tapPulse -> 0.985f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.34f, stiffness = 430f),
        label = "liquid-glass-press"
    )
    val glassBrush = Brush.verticalGradient(
        when {
            pressed -> listOf(
                tint.copy(alpha = 0.25f),
                Color(0xEFFFFFFF),
                tint.copy(alpha = 0.16f)
            )
            selected -> listOf(
                Color.White,
                tint.copy(alpha = 0.20f),
                Color(0xEAF7FCFF)
            )
            else -> listOf(
                Color(0xF8FFFFFF),
                Color(0xEAF5FBFF),
                Color(0xDDEAF4F9)
            )
        }
    )
    val rimBrush = Brush.linearGradient(
        when {
            pressed || tapPulse -> listOf(Color.White, tint, Color(0xFFB8E9F2), Color.White)
            selected -> listOf(Color.White, tint.copy(alpha = 0.9f), Color(0xFFB9E5ED), Color.White)
            else -> listOf(Color.White, Color(0xA8AFCFDC), Color(0xD9FFFFFF), Color(0xA0B9D9E5))
        }
    )

    LaunchedEffect(tapPulse) {
        if (tapPulse) {
            delay(210L)
            tapPulse = false
        }
    }

    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(if (pressed) 3.dp else 8.dp, shape)
            .clip(shape)
            .background(glassBrush, shape)
            .border(if (pressed || selected) 1.6.dp else 1.1.dp, rimBrush, shape)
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
            // A broad curved specular reflection across the top edge.
            val reflection = Path().apply {
                moveTo(-size.width * 0.10f, size.height * 0.25f)
                cubicTo(
                    size.width * 0.16f, -size.height * 0.10f,
                    size.width * 0.70f, size.height * 0.18f,
                    size.width * 1.10f, size.height * 0.04f
                )
            }
            drawPath(
                reflection,
                Brush.linearGradient(
                    listOf(Color(0xEFFFFFFF), Color(0x88FFFFFF), Color.Transparent)
                ),
                style = Stroke(width = 13.dp.toPx(), cap = StrokeCap.Round)
            )
            val lightCenter = Offset(size.width * 0.78f, size.height * 0.12f)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color(0x55FFFFFF), tint.copy(alpha = 0.09f), Color.Transparent),
                    center = lightCenter,
                    radius = size.minDimension * 0.85f
                ),
                center = lightCenter,
                radius = size.minDimension * 0.85f
            )
            if (pressed || tapPulse) {
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0x88FFFFFF), tint.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.5f),
                        radius = size.minDimension * 0.80f
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.5f),
                    radius = size.minDimension * 0.80f
                )
            }
        }
        content()
    }
}

