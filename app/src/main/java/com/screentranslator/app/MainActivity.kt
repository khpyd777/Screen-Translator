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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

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

                LiquidGlassPanel(glow = highlight) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            Icons.Default.CheckCircle,
                            null,
                            tint = Aqua,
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
                    "SCREEN TRANSLATOR  ·  WHITE LIQUID GLASS  ·  V1.9.0",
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
        animationSpec = spring(dampingRatio = 0.30f, stiffness = 390f),
        label = "liquid-press-x"
    )
    val scaleY by animateFloatAsState(
        targetValue = when {
            pressed -> 1.14f
            tapPulse -> 1.06f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.32f, stiffness = 360f),
        label = "liquid-press-y"
    )
    val fill = when {
        pressed || tapPulse -> Brush.linearGradient(
            listOf(tint.copy(alpha = 0.34f), Color.White, tint.copy(alpha = 0.24f))
        )
        selected -> Brush.linearGradient(
            listOf(Color.White, tint.copy(alpha = 0.18f), Color(0xFFEAF3F6))
        )
        else -> Brush.linearGradient(
            listOf(Color(0xFFFDFEFF), Color(0xFFEAF3F6), Color(0xFFF9FCFD))
        )
    }

    LaunchedEffect(tapPulse) {
        if (tapPulse) {
            delay(230L)
            tapPulse = false
        }
    }

    Box(
        modifier
            .graphicsLayer {
                this.scaleX = scaleX
                this.scaleY = scaleY
            }
            .shadow(if (pressed) 2.dp else 7.dp, shape)
            .clip(shape)
            .background(fill, shape)
            .border(
                width = if (pressed || tapPulse) 2.dp else 1.dp,
                brush = Brush.linearGradient(
                    if (pressed || tapPulse) listOf(Color(0xFF80C9D0), tint, Color.White)
                    else listOf(Color.White, Color(0xFFBDD7DF), Color.White)
                ),
                shape = shape
            )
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
        if (pressed || tapPulse) {
            androidx.compose.foundation.Canvas(
                Modifier.matchParentSize().clip(shape)
            ) {
                val center = androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.5f)
                val radius = size.minDimension * if (pressed) 0.62f else 0.78f
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.58f), tint.copy(alpha = 0.20f), Color.Transparent),
                        center = center,
                        radius = radius
                    ),
                    radius = radius,
                    center = center
                )
            }
        }
        content()
    }
}
