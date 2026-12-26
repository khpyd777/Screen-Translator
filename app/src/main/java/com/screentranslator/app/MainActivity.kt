package com.screentranslator.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.media.projection.MediaProjectionManager
import android.media.projection.MediaProjectionConfig
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.*

/**
 * Observe a GlasmioSlider drag without consuming pointer events.
 * A distant tap remains a spring-animated value change; once movement passes touch slop,
 * the displayed thumb snaps to the finger so direct dragging stays immediate.
 */
private fun Modifier.observeSliderDragging(onDragging: (Boolean) -> Unit): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(
                requireUnconsumed = false,
                pass = PointerEventPass.Initial
            )
            var dragging = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break

                    val dx = change.position.x - down.position.x
                    val dy = change.position.y - down.position.y
                    val slop = viewConfiguration.touchSlop
                    if (!dragging && dx * dx + dy * dy > slop * slop) {
                        dragging = true
                        onDragging(true)
                    }
                }
            } finally {
                onDragging(false)
            }
        }
    }

private fun amplifiedOpacity(value: Float, neutralValue: Float, gain: Float): Float {
    val position = value.coerceIn(0f, 1f)
    val neutral = neutralValue.coerceIn(0f, 1f)
    if (neutral <= 0f) return (1f - (1f - position).pow(gain)).coerceIn(0f, 1f)
    if (neutral >= 1f) return position.pow(gain).coerceIn(0f, 1f)

    return if (position <= neutral) {
        neutral * (position / neutral).coerceIn(0f, 1f).pow(gain)
    } else {
        1f - (1f - neutral) *
            ((1f - position) / (1f - neutral)).coerceIn(0f, 1f).pow(gain)
    }
}

private fun opacityPercentLabel(value: Float): String =
    "${opacityPercentValue(value)}%"

@Composable
private fun ResetSettingsActions(
    onSettingsClick: () -> Unit,
    onResetClick: () -> Unit,
) {
    GlasmioToolbarContactRow(
        backdrop = LocalGlassBackdrop.current,
        enabled = true,
    ) {
        GlasmioToolbarActionGroup(
            style = GlasmioToolbarActionStyle.Separated,
        ) {
            GlasmioIconButton(
                onClick = onSettingsClick,
                modifier = Modifier.size(32.dp),
                size = 32.dp,
                backdrop = LocalGlassBackdrop.current,
                emphasis = GlassEmphasis.Regular,
                sampleBackdrop = true,
            ) {
                SfIcon(
                    "gearshape",
                    "设置自定义默认值",
                    tint = muted(),
                    size = 15.dp,
                )
            }
            ResetDefaultAction(onClick = onResetClick)
        }
    }
}

@Composable
private fun DefaultOpacityEditor(
    value: Float,
    onValueChange: (Float) -> Unit,
    onConfirm: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "自定义默认值",
                color = ink(),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.weight(1f))
            Text(
                opacityPercentLabel(value),
                color = ink(),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        GlasmioSlider(
            backdrop = LocalGlassBackdrop.current,
            value = value,
            onValueChange = onValueChange,
            valueRange = 0f..1f,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            GlasmioButton(
                onClick = onConfirm,
                modifier = Modifier.width(64.dp),
                size = GlasmioButtonSize.Small,
                emphasis = GlassEmphasis.Regular,
                sampleBackdrop = true,
            ) {
                Box(
                    modifier = Modifier.width(44.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "确认",
                        modifier = Modifier.fillMaxWidth(),
                        color = muted(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ink(): Color = MaterialTheme.colorScheme.onSurface

@Composable
private fun muted(): Color = MaterialTheme.colorScheme.onSurfaceVariant

@Composable
private fun ResetDefaultAction(onClick: () -> Unit) {
    GlasmioButton(
        onClick = onClick,
        modifier = Modifier.width(64.dp),
        size = GlasmioButtonSize.Small,
        emphasis = GlassEmphasis.Regular,
        sampleBackdrop = true,
    ) {
        // GlasmioButton adds 10.dp horizontal inset on each side at Small size.
        // A compact 44.dp content width leaves only a small margin around the centered label.
        Box(
            modifier = Modifier.width(44.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "恢复默认",
                modifier = Modifier.fillMaxWidth(),
                color = muted(),
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
    }
}

private val Aqua = Color(0xFF6FE8F1)
private val Sky = Color(0xFF83C8FF)
private const val DEFAULT_TRANSLATION_BACKGROUND_OPACITY = 0.80f
private const val DEFAULT_FRAME_BORDER_TRANSPARENCY = 0.40f
private const val DEFAULT_TRIANGLE_GRIP_TRANSPARENCY = 0.20f
private const val DEFAULT_GLASS_TRANSPARENCY = 0.85f
private val LocalGlassTransparency = staticCompositionLocalOf { DEFAULT_GLASS_TRANSPARENCY }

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
private fun FreeUseNoticeDialog(
    dontShowAgain: Boolean,
    onDontShowAgainChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onOpenSource: () -> Unit,
) {
    val linkButtonWidthPx = remember { mutableIntStateOf(0) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            GlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = ContinuousRoundedRectangle(27.dp),
                emphasis = GlassEmphasis.Regular,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "免费使用声明",
                            modifier = Modifier.weight(1f),
                            color = ink(),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        GlasmioIconButton(
                            modifier = Modifier.size(34.dp),
                            onClick = onDismiss,
                            size = 34.dp,
                            backdrop = LocalGlassBackdrop.current,
                            emphasis = GlassEmphasis.Regular,
                            sampleBackdrop = true,
                        ) {
                            SfIcon("xmark", "关闭弹窗", tint = ink(), size = 15.dp)
                        }
                    }
                    Spacer(Modifier.height(13.dp))
                    Text(
                        "此翻译软件为免费，不收1分钱，不收1分钱，不收1分钱，所有源码均已在Git开源，如下载到盗版，请删除后进行退款。",
                        color = ink(),
                        fontSize = 13.sp,
                        lineHeight = 21.sp,
                    )
                    Spacer(Modifier.height(15.dp))
                    GlasmioToolbarContactRow(
                        modifier = Modifier.fillMaxWidth(),
                        backdrop = LocalGlassBackdrop.current,
                        enabled = true,
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                GlasmioButton(
                                    onClick = onOpenSource,
                                    modifier = Modifier.onSizeChanged { linkButtonWidthPx.intValue = it.width },
                                    size = GlasmioButtonSize.Small,
                                    emphasis = GlassEmphasis.Regular,
                                    sampleBackdrop = true,
                                ) {
                                    Text(
                                        "前往链接",
                                        color = ink(),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Spacer(Modifier.width(9.dp))
                                Text(
                                    "https://github.com/khpyd777/Screen-Translator",
                                    modifier = Modifier.weight(1f),
                                    color = muted(),
                                    fontSize = 9.sp,
                                    lineHeight = 13.sp,
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Row(
                                modifier = Modifier.offset {
                                    val squareWidth = 30.dp.roundToPx()
                                    IntOffset(
                                        x = ((linkButtonWidthPx.intValue - squareWidth) / 2).coerceAtLeast(0),
                                        y = 0,
                                    )
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                GlassSurface(
                                    modifier = Modifier.size(30.dp),
                                    backdrop = LocalGlassBackdrop.current,
                                    shape = ContinuousRoundedRectangle(7.dp),
                                    emphasis = GlassEmphasis.Regular,
                                    sampleBackdrop = true,
                                    onClick = { onDontShowAgainChange(!dontShowAgain) },
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        SfIcon(
                                            if (dontShowAgain) "checkmark.square.fill" else "square",
                                            if (dontShowAgain) "已选择不再显示" else "选择不再显示",
                                            tint = ink(),
                                            size = 17.dp,
                                        )
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "不再显示",
                                    modifier = Modifier.clickable {
                                        onDontShowAgainChange(!dontShowAgain)
                                    },
                                    color = muted(),
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TranslatorHome(activity: MainActivity) {
    val prefs = remember { activity.getSharedPreferences("translator_setup", Context.MODE_PRIVATE) }
    var selectedJapaneseSource by remember {
        mutableStateOf(prefs.getBoolean("source_is_japanese", false))
    }
    var isDarkAppearance by remember {
        mutableStateOf(prefs.getBoolean("dark_appearance", true))
    }
    val initialTranslationBackgroundOpacity = remember {
        val savedOpacity = prefs.getFloat(
            "translation_background_opacity",
            DEFAULT_TRANSLATION_BACKGROUND_OPACITY
        )
        if (prefs.contains("translation_background_opacity") && savedOpacity == 0.70f) {
            prefs.edit()
                .putFloat("translation_background_opacity", DEFAULT_TRANSLATION_BACKGROUND_OPACITY)
                .apply()
            DEFAULT_TRANSLATION_BACKGROUND_OPACITY
        } else {
            savedOpacity
        }
    }
    var translationBackgroundOpacity by remember {
        mutableFloatStateOf(initialTranslationBackgroundOpacity)
    }
    var frameBorderTransparency by remember {
        mutableFloatStateOf(
            prefs.getFloat("frame_border_transparency", DEFAULT_FRAME_BORDER_TRANSPARENCY)
        )
    }
    var triangleGripTransparency by remember {
        mutableFloatStateOf(
            prefs.getFloat("triangle_grip_transparency", DEFAULT_TRIANGLE_GRIP_TRANSPARENCY)
        )
    }
    var translationBackgroundDefaultOpacity by remember {
        mutableFloatStateOf(
            prefs.getFloat(
                "translation_background_default_opacity",
                DEFAULT_TRANSLATION_BACKGROUND_OPACITY
            ).coerceIn(0f, 1f)
        )
    }
    var frameBorderDefaultTransparency by remember {
        mutableFloatStateOf(
            prefs.getFloat(
                "frame_border_default_transparency",
                DEFAULT_FRAME_BORDER_TRANSPARENCY
            ).coerceIn(0f, 1f)
        )
    }
    var triangleGripDefaultTransparency by remember {
        mutableFloatStateOf(
            prefs.getFloat(
                "triangle_grip_default_transparency",
                DEFAULT_TRIANGLE_GRIP_TRANSPARENCY
            ).coerceIn(0f, 1f)
        )
    }
    var translationDefaultDraft by remember {
        mutableFloatStateOf(translationBackgroundDefaultOpacity)
    }
    var frameBorderDefaultDraft by remember {
        mutableFloatStateOf(frameBorderDefaultTransparency)
    }
    var triangleGripDefaultDraft by remember {
        mutableFloatStateOf(triangleGripDefaultTransparency)
    }
    var translationDefaultEditorExpanded by remember { mutableStateOf(false) }
    var frameBorderDefaultEditorExpanded by remember { mutableStateOf(false) }
    var triangleGripDefaultEditorExpanded by remember { mutableStateOf(false) }
    var periodicFrameRecheckEnabled by remember {
        mutableStateOf(prefs.getBoolean("periodic_frame_recheck_enabled", true))
    }
    var screenFrameRate by remember {
        mutableStateOf(
            ScreenFrameRate.normalize(
                prefs.getInt("screen_frame_rate", ScreenFrameRate.DEFAULT_OPTION)
            )
        )
    }
    var translationOpacityNeutral by remember {
        mutableFloatStateOf(translationBackgroundOpacity)
    }
    var frameBorderOpacityNeutral by remember {
        mutableFloatStateOf(frameBorderTransparency)
    }
    val effectiveTranslationBackgroundOpacity =
        amplifiedOpacity(translationBackgroundOpacity, translationOpacityNeutral, 5f)
    val effectiveFrameBorderTransparency =
        amplifiedOpacity(frameBorderTransparency, frameBorderOpacityNeutral, 5f)
    val effectiveTriangleGripTransparency = triangleGripTransparency
    var translationOpacitySliderDragging by remember { mutableStateOf(false) }
    var frameBorderTransparencySliderDragging by remember { mutableStateOf(false) }
    var triangleGripTransparencySliderDragging by remember { mutableStateOf(false) }
    val displayedTranslationBackgroundOpacity by animateFloatAsState(
        targetValue = translationBackgroundOpacity,
        animationSpec = if (translationOpacitySliderDragging) snap() else spring(
            dampingRatio = 0.9f,
            stiffness = 360f
        ),
        label = "translation-opacity-track-settle"
    )
    val displayedFrameBorderTransparency by animateFloatAsState(
        targetValue = frameBorderTransparency,
        animationSpec = if (frameBorderTransparencySliderDragging) snap() else spring(
            dampingRatio = 0.9f,
            stiffness = 360f
        ),
        label = "frame-border-transparency-track-settle"
    )
    val displayedTriangleGripTransparency by animateFloatAsState(
        targetValue = triangleGripTransparency,
        animationSpec = if (triangleGripTransparencySliderDragging) snap() else spring(
            dampingRatio = 0.9f,
            stiffness = 360f
        ),
        label = "triangle-grip-transparency-track-settle"
    )
    var status by remember { mutableStateOf("准备就绪 · 在线翻译") }
    var selectedTab by remember { mutableStateOf("home") }
    var showFreeUseNotice by rememberSaveable {
        mutableStateOf(!prefs.getBoolean("free_use_notice_dont_show_again", false))
    }
    var freeUseNoticeDontShowAgain by rememberSaveable {
        mutableStateOf(prefs.getBoolean("free_use_notice_dont_show_again", false))
    }
    val navigationCompactProgress = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isDarkAppearance) {
        val systemBarColor = if (isDarkAppearance) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        activity.window.statusBarColor = systemBarColor
        activity.window.navigationBarColor = systemBarColor
        activity.window.decorView.systemUiVisibility = if (isDarkAppearance) {
            0
        } else {
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
    }

    // Remove the legacy private NLLB cache after moving to the online-only release.
    LaunchedEffect(Unit) {
        prefs.edit().remove("liquid_glass_transparency").apply()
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
                    effectiveTranslationBackgroundOpacity
                )
                putExtra(
                    ScreenTranslateService.EXTRA_FRAME_BORDER_TRANSPARENCY,
                    effectiveFrameBorderTransparency
                )
                putExtra(
                    ScreenTranslateService.EXTRA_TRIANGLE_GRIP_TRANSPARENCY,
                    effectiveTriangleGripTransparency
                )
                putExtra(
                    ScreenTranslateService.EXTRA_PERIODIC_FRAME_RECHECK_ENABLED,
                    periodicFrameRecheckEnabled
                )
                putExtra(
                    ScreenTranslateService.EXTRA_SCREEN_FRAME_RATE,
                    screenFrameRate
                )
            }
            ContextCompat.startForegroundService(activity, service)
            status = "悬浮翻译已启动 · " +
                (if (selectedJapaneseSource) "日文→中文" else "英文→中文") + " · 在线"
        } else {
            status = "未授予屏幕录制权限"
        }
    }

    GlasmioTheme(
        isDark = isDarkAppearance,
        colorScheme = glasmioColorScheme(isDarkAppearance),
        appearance = GlassAppearance(
            glassDiffusion = 1f - DEFAULT_GLASS_TRANSPARENCY,
        ),
    ) {
      CompositionLocalProvider(LocalGlassTransparency provides DEFAULT_GLASS_TRANSPARENCY) {
        GlasmioBackdropHost(
            modifier = Modifier.fillMaxSize(),
            sampledContent = {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(if (isDarkAppearance) Color.Black else Color.White)
                )
            },
            overlayContent = {
            Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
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
                            color = ink(),
                            fontSize = 8.sp,
                            letterSpacing = 1.35.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(7.dp))
                        Text(
                            when (selectedTab) {
                                "home" -> "主页"
                                "adjust" -> "调节"
                                else -> "关于"
                            },
                            color = ink(),
                            fontSize = 29.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("英文 / 日文在线翻译 · Glasmio Liquid Glass。", color = muted(), fontSize = 11.sp)
                    }
                    GlasmioIconButton(
                        modifier = Modifier.size(44.dp),
                        onClick = {
                            isDarkAppearance = !isDarkAppearance
                            prefs.edit().putBoolean("dark_appearance", isDarkAppearance).apply()
                        },
                    ) {
                        SfIcon(
                            if (isDarkAppearance) "sun.max" else "moon",
                            if (isDarkAppearance) "切换浅色模式" else "切换深色模式",
                            tint = ink(),
                            size = 22.dp,
                        )
                    }
                }

            if (selectedTab == "home") {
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
                            Text(
                                "画面轻量检测目标：每秒约 ${if (screenFrameRate == ScreenFrameRate.DEFAULT_OPTION) 25 else screenFrameRate} 次",
                                color = muted(),
                                fontSize = 10.sp
                            )
                        }
                        Text(
                            "只有 OCR 确认识别文字发生变化，才会启动翻译；画面动画不重复翻译。",
                            color = muted(),
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

            }

            if (selectedTab == "adjust") {
                LiquidGlassPanel {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("画面定时复查", color = ink(), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (periodicFrameRecheckEnabled) {
                                    "开启：横屏每 8 秒、竖屏每 12 秒额外复查原文。"
                                } else {
                                    "关闭：不做定时复查；画面变化检测仍按当前屏幕帧率设置运行。"
                                },
                                color = muted(),
                                fontSize = 10.sp,
                                lineHeight = 15.sp
                            )
                        }
                        GlasmioSwitch(
                            checked = periodicFrameRecheckEnabled,
                            backdrop = LocalGlassBackdrop.current,
                            onCheckedChange = { enabled ->
                                periodicFrameRecheckEnabled = enabled
                                prefs.edit()
                                    .putBoolean("periodic_frame_recheck_enabled", enabled)
                                    .apply()
                                activity.startService(
                                    Intent(activity, ScreenTranslateService::class.java)
                                        .setAction(ScreenTranslateService.ACTION_UPDATE_PERIODIC_FRAME_RECHECK)
                                        .putExtra(
                                            ScreenTranslateService.EXTRA_PERIODIC_FRAME_RECHECK_ENABLED,
                                            enabled
                                        )
                                )
                            }
                        )
                    }
                }

            }

            if (selectedTab == "adjust") {
                LiquidGlassPanel {
                    Column {
                        SectionTitle("屏幕帧率", "SCREEN FRAME RATE")
                        Spacer(Modifier.height(10.dp))
                        GlasmioSegmentedControl(
                            items = listOf(
                                ScreenFrameRate.DEFAULT_OPTION to "默认",
                                60 to "60",
                                90 to "90",
                                120 to "120"
                            ),
                            selected = screenFrameRate,
                            onSelected = { selectedRate ->
                                screenFrameRate = selectedRate
                                prefs.edit().putInt("screen_frame_rate", selectedRate).apply()
                                activity.startService(
                                    Intent(activity, ScreenTranslateService::class.java)
                                        .setAction(ScreenTranslateService.ACTION_UPDATE_SCREEN_FRAME_RATE)
                                        .putExtra(
                                            ScreenTranslateService.EXTRA_SCREEN_FRAME_RATE,
                                            selectedRate
                                        )
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            height = 44.dp,
                            backdrop = LocalGlassBackdrop.current,
                        )
                        Spacer(Modifier.height(7.dp))
                        Text(
                            "默认：保持原有约 25 次/秒的画面检测频率。",
                            color = muted(),
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "帧率越高可能会导致画面卡顿或闪退",
                            color = muted(),
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
            }

            if (selectedTab == "home") {
                LiquidGlassPanel {
                    Column {
                        SectionTitle("在线翻译", "ONLINE TRANSLATION")
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "仅使用网络翻译服务，支持英文→中文与日文→中文。识别到新文字后并行请求，每个识别段落独立显示为中文译文块。原文会发送给 Google Translate；主服务不可用时可能发送给 MyMemory。",
                            color = muted(),
                            fontSize = 11.sp,
                            lineHeight = 17.sp
                        )
                    }
                }

            }

            if (selectedTab == "adjust") {
                LiquidGlassPanel {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle("译文白底覆盖透明度", "TRANSLATION BACKGROUND OPACITY")
                            Spacer(Modifier.weight(1f))
                            ResetSettingsActions(
                                onSettingsClick = {
                                    if (translationDefaultEditorExpanded) {
                                        translationDefaultEditorExpanded = false
                                    } else {
                                        translationDefaultDraft = translationBackgroundDefaultOpacity
                                        translationDefaultEditorExpanded = true
                                    }
                                },
                                onResetClick = {
                                    val resetValue = translationBackgroundDefaultOpacity
                                    translationBackgroundOpacity = resetValue
                                    translationOpacityNeutral = resetValue
                                    prefs.edit().putFloat("translation_background_opacity", resetValue).apply()
                                    activity.startService(
                                        Intent(activity, ScreenTranslateService::class.java)
                                            .setAction(ScreenTranslateService.ACTION_UPDATE_TRANSLATION_BACKGROUND_OPACITY)
                                            .putExtra(
                                                ScreenTranslateService.EXTRA_TRANSLATION_BACKGROUND_OPACITY,
                                                resetValue
                                            )
                                    )
                                },
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                opacityPercentLabel(
                                    amplifiedOpacity(
                                        displayedTranslationBackgroundOpacity,
                                        translationOpacityNeutral,
                                        5f
                                    )
                                ),
                                color = ink(),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        GlasmioSlider(
                            modifier = Modifier.observeSliderDragging { translationOpacitySliderDragging = it },
                            backdrop = LocalGlassBackdrop.current,
                            value = displayedTranslationBackgroundOpacity,
                            onValueChange = {
                                translationBackgroundOpacity = it
                                prefs.edit().putFloat("translation_background_opacity", it).apply()
                                activity.startService(
                                    Intent(activity, ScreenTranslateService::class.java)
                                        .setAction(ScreenTranslateService.ACTION_UPDATE_TRANSLATION_BACKGROUND_OPACITY)
                                        .putExtra(
                                            ScreenTranslateService.EXTRA_TRANSLATION_BACKGROUND_OPACITY,
                                            amplifiedOpacity(it, translationOpacityNeutral, 5f)
                                        )
                                )
                            },
                            valueRange = 0f..1f
                        )
                        if (translationDefaultEditorExpanded) {
                            Spacer(Modifier.height(8.dp))
                            DefaultOpacityEditor(
                                value = translationDefaultDraft,
                                onValueChange = { translationDefaultDraft = it },
                                onConfirm = {
                                    translationBackgroundDefaultOpacity = translationDefaultDraft
                                    prefs.edit()
                                        .putFloat(
                                            "translation_background_default_opacity",
                                            translationDefaultDraft
                                        )
                                        .apply()
                                    translationDefaultEditorExpanded = false
                                },
                            )
                        }
                    }
                }

                LiquidGlassPanel {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle("边框透明度", "FRAME BORDER TRANSPARENCY")
                            Spacer(Modifier.weight(1f))
                            ResetSettingsActions(
                                onSettingsClick = {
                                    if (frameBorderDefaultEditorExpanded) {
                                        frameBorderDefaultEditorExpanded = false
                                    } else {
                                        frameBorderDefaultDraft = frameBorderDefaultTransparency
                                        frameBorderDefaultEditorExpanded = true
                                    }
                                },
                                onResetClick = {
                                    val resetValue = frameBorderDefaultTransparency
                                    frameBorderTransparency = resetValue
                                    frameBorderOpacityNeutral = resetValue
                                    prefs.edit().putFloat("frame_border_transparency", resetValue).apply()
                                    activity.startService(
                                        Intent(activity, ScreenTranslateService::class.java)
                                            .setAction(ScreenTranslateService.ACTION_UPDATE_FRAME_BORDER_TRANSPARENCY)
                                            .putExtra(
                                                ScreenTranslateService.EXTRA_FRAME_BORDER_TRANSPARENCY,
                                                resetValue
                                            )
                                    )
                                },
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                opacityPercentLabel(
                                    amplifiedOpacity(
                                        displayedFrameBorderTransparency,
                                        frameBorderOpacityNeutral,
                                        5f
                                    )
                                ),
                                color = ink(),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        GlasmioSlider(
                            modifier = Modifier.observeSliderDragging {
                                frameBorderTransparencySliderDragging = it
                            },
                            backdrop = LocalGlassBackdrop.current,
                            value = displayedFrameBorderTransparency,
                            onValueChange = {
                                frameBorderTransparency = it
                                prefs.edit().putFloat("frame_border_transparency", it).apply()
                                activity.startService(
                                    Intent(activity, ScreenTranslateService::class.java)
                                        .setAction(ScreenTranslateService.ACTION_UPDATE_FRAME_BORDER_TRANSPARENCY)
                                        .putExtra(
                                            ScreenTranslateService.EXTRA_FRAME_BORDER_TRANSPARENCY,
                                            amplifiedOpacity(it, frameBorderOpacityNeutral, 5f)
                                        )
                                )
                            },
                            valueRange = 0f..1f
                        )
                        if (frameBorderDefaultEditorExpanded) {
                            Spacer(Modifier.height(8.dp))
                            DefaultOpacityEditor(
                                value = frameBorderDefaultDraft,
                                onValueChange = { frameBorderDefaultDraft = it },
                                onConfirm = {
                                    frameBorderDefaultTransparency = frameBorderDefaultDraft
                                    prefs.edit()
                                        .putFloat(
                                            "frame_border_default_transparency",
                                            frameBorderDefaultDraft
                                        )
                                        .apply()
                                    frameBorderDefaultEditorExpanded = false
                                },
                            )
                        }
                    }
                }

                LiquidGlassPanel {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle("三角按键透明度", "TRIANGLE BUTTON TRANSPARENCY")
                            Spacer(Modifier.weight(1f))
                            ResetSettingsActions(
                                onSettingsClick = {
                                    if (triangleGripDefaultEditorExpanded) {
                                        triangleGripDefaultEditorExpanded = false
                                    } else {
                                        triangleGripDefaultDraft = triangleGripDefaultTransparency
                                        triangleGripDefaultEditorExpanded = true
                                    }
                                },
                                onResetClick = {
                                    val resetValue = triangleGripDefaultTransparency
                                    triangleGripTransparency = resetValue
                                    prefs.edit().putFloat("triangle_grip_transparency", resetValue).apply()
                                    activity.startService(
                                        Intent(activity, ScreenTranslateService::class.java)
                                            .setAction(ScreenTranslateService.ACTION_UPDATE_TRIANGLE_GRIP_TRANSPARENCY)
                                            .putExtra(
                                                ScreenTranslateService.EXTRA_TRIANGLE_GRIP_TRANSPARENCY,
                                                resetValue
                                            )
                                    )
                                },
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                opacityPercentLabel(displayedTriangleGripTransparency),
                                color = ink(),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        GlasmioSlider(
                            modifier = Modifier.observeSliderDragging {
                                triangleGripTransparencySliderDragging = it
                            },
                            backdrop = LocalGlassBackdrop.current,
                            value = displayedTriangleGripTransparency,
                            onValueChange = {
                                triangleGripTransparency = it
                                prefs.edit().putFloat("triangle_grip_transparency", it).apply()
                                activity.startService(
                                    Intent(activity, ScreenTranslateService::class.java)
                                        .setAction(ScreenTranslateService.ACTION_UPDATE_TRIANGLE_GRIP_TRANSPARENCY)
                                        .putExtra(
                                            ScreenTranslateService.EXTRA_TRIANGLE_GRIP_TRANSPARENCY,
                                            it
                                        )
                                )
                            },
                            valueRange = 0f..1f
                        )
                        if (triangleGripDefaultEditorExpanded) {
                            Spacer(Modifier.height(8.dp))
                            DefaultOpacityEditor(
                                value = triangleGripDefaultDraft,
                                onValueChange = { triangleGripDefaultDraft = it },
                                onConfirm = {
                                    triangleGripDefaultTransparency = triangleGripDefaultDraft
                                    prefs.edit()
                                        .putFloat(
                                            "triangle_grip_default_transparency",
                                            triangleGripDefaultDraft
                                        )
                                        .apply()
                                    triangleGripDefaultEditorExpanded = false
                                },
                            )
                        }
                    }
                }

            }

            if (selectedTab == "home") {
                LiquidGlassPanel {
                    Column {
                        SectionTitle("选择原文语言", "SOURCE LANGUAGE")
                        Spacer(Modifier.height(10.dp))
                        GlasmioSegmentedControl(
                            items = listOf(false to "英文 → 中文", true to "日文 → 中文"),
                            selected = selectedJapaneseSource,
                            onSelected = { japanese ->
                                selectedJapaneseSource = japanese
                                prefs.edit().putBoolean("source_is_japanese", japanese).apply()
                                status = if (japanese) "已选择日文→中文" else "已选择英文→中文"
                            },
                            modifier = Modifier.fillMaxWidth(),
                            height = 46.dp,
                            backdrop = LocalGlassBackdrop.current,
                        )
                        Spacer(Modifier.height(5.dp))
                        Text(
                            "开始后只识别所选语言，不再自动判断英文或日文。",
                            color = ink(),
                            fontSize = 10.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                // Keep the actions as separate members. GlasmioToolbarContactRow
                // fuses their outlines only when their live press geometry comes within
                // the contact distance, then restores two independent glass capsules.
                GlasmioToolbarContactRow(
                    modifier = Modifier.fillMaxWidth(),
                    backdrop = LocalGlassBackdrop.current,
                    enabled = true,
                ) {
                    GlasmioToolbarActionGroup(
                        modifier = Modifier.fillMaxWidth(),
                        style = GlasmioToolbarActionStyle.Separated,
                    ) {
                    GlasmioButton(
                        modifier = Modifier.weight(1.38f),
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
                                // Capture the full display so switching apps does not stop capturing the source.
                                val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                    manager.createScreenCaptureIntent(
                                        MediaProjectionConfig.createConfigForDefaultDisplay()
                                    )
                                } else {
                                    manager.createScreenCaptureIntent()
                                }
                                captureLauncher.launch(captureIntent)
                            }
                        },
                        size = GlasmioButtonSize.Large,
                        emphasis = GlassEmphasis.Regular,
                    ) {
                        SfIcon(SfSymbol.PlayFilled, contentDescription = null, tint = ink(), size = 20.dp)
                        Text(
                            "开始实时翻译",
                            color = ink(),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    GlasmioButton(
                        modifier = Modifier.weight(0.72f),
                        onClick = {
                            activity.startService(
                                Intent(activity, ScreenTranslateService::class.java)
                                    .setAction(ScreenTranslateService.ACTION_STOP)
                            )
                            status = "悬浮框已关闭"
                        },
                        size = GlasmioButtonSize.Large,
                        destructive = true,
                    ) {
                        SfIcon("stop.fill", contentDescription = null, tint = ink(), size = 18.dp)
                        Text("关闭", color = ink(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    }
                }

            }

            if (selectedTab == "adjust") {
                LiquidGlassPanel {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("后台运行保护", color = ink(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("减少切换应用后被系统省电策略暂停的概率", color = muted(), fontSize = 9.sp)
                        }
                        GlasmioButton(
                            onClick = {
                                val powerManager = activity.getSystemService(Context.POWER_SERVICE) as PowerManager
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                                    !powerManager.isIgnoringBatteryOptimizations(activity.packageName)
                                ) {
                                    try {
                                        activity.startActivity(
                                            Intent(
                                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                                Uri.parse("package:" + activity.packageName)
                                            )
                                        )
                                        status = "请允许屏幕翻译器不受电池优化限制"
                                    } catch (error: Exception) {
                                        activity.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                        status = "请在电池设置中将屏幕翻译器设为不受限制"
                                    }
                                } else {
                                    status = "系统电池优化豁免已开启；若仍被清理，请在手机管家允许后台活动与自启动"
                                }
                            },
                            size = GlasmioButtonSize.Small,
                        ) {
                            SfIcon("gearshape", contentDescription = null, tint = Aqua, size = 16.dp)
                            Text("设置", color = ink(), fontSize = 12.sp)
                        }
                    }
                }

            }

            if (selectedTab == "home") {
                Text(
                    "关闭翻译框可在顶上状态栏中关闭。",
                    modifier = Modifier.fillMaxWidth(),
                    color = muted(),
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SfIcon("checkmark.circle.fill", contentDescription = null, tint = Aqua, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("当前状态", color = ink(), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            status,
                            color = muted(),
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (selectedTab == "about") {
                LiquidGlassPanel {
                    Column {
                        SectionTitle("关于屏幕翻译器", "ABOUT SCREEN TRANSLATOR")
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "屏幕翻译器可在其他应用上方实时显示译文，支持英文→简体中文与日文→简体中文在线翻译。文字识别与翻译在后台运行，切换应用后仍可继续捕获整个屏幕。",
                            color = muted(), fontSize = 11.sp, lineHeight = 18.sp
                        )
                    }
                }
                LiquidGlassPanel {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                SectionTitle("液态玻璃来源于Glasmio", "GLASMIO LIQUID GLASS UI")
                            }
                            GlasmioButton(
                                onClick = {
                                    activity.startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://github.com/NEORUAA/Glasmio")
                                        )
                                    )
                                },
                                size = GlasmioButtonSize.Small,
                            ) {
                                Text("点击前往链接", color = ink(), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "界面使用 Glasmio 0.1.7 Jetpack Compose 组件：Liquid Glass 材质、按钮、开关、分段选择、滑块、图标与底部导航。Glasmio 是独立第三方 Android 实现，并非 Apple 官方软件。",
                            color = muted(), fontSize = 11.sp, lineHeight = 18.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Glasmio 采用 Apache License 2.0；第三方依赖遵循各自的许可声明。",
                            color = muted(), fontSize = 10.sp, lineHeight = 16.sp
                        )
                    }
                }
                LiquidGlassPanel {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "制作者: GitHub·khpyd777",
                            modifier = Modifier.weight(1f),
                            color = ink(),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        GlasmioButton(
                            onClick = {
                                activity.startActivity(
                                    Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://github.com/khpyd777/Screen-Translator")
                                    )
                                )
                            },
                            size = GlasmioButtonSize.Small,
                        ) {
                            Text(
                                "点击前往链接",
                                color = ink(),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                LiquidGlassPanel {
                    Column {
                        SectionTitle("应用信息", "APPLICATION INFO")
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("当前版本", color = muted(), fontSize = 12.sp)
                            Text(BuildConfig.VERSION_NAME, color = ink(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("最低系统版本", color = muted(), fontSize = 12.sp)
                            Text("Android 15", color = ink(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("当前系统版本", color = muted(), fontSize = 12.sp)
                            Text(
                                "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                                color = ink(),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("翻译方式", color = muted(), fontSize = 12.sp)
                            Text("在线翻译", color = ink(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Text(
                    "SCREEN TRANSLATOR  ·  GLASMIO  ·  V${BuildConfig.VERSION_NAME.uppercase()}",
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp),
                    color = muted().copy(alpha = 0.65f),
                    fontSize = 8.sp,
                    letterSpacing = 1.05.sp
                )
            }
            }
            GlasmioNavigationBar(
                items = listOf(
                    GlasmioTabItem("home", "主页", if (selectedTab == "home") SfSymbol.HouseFilled else SfSymbol.House),
                    GlasmioTabItem("adjust", "调节", SfSymbol.Gearshape),
                    GlasmioTabItem("about", "关于", SfSymbol.InfoCircle),
                ),
                selectedKey = selectedTab,
                onSelected = { selectedTab = it },
                onExpand = { navigationCompactProgress.floatValue = 0f },
                compactProgress = navigationCompactProgress,
                compactSize = 44.dp,
                backdrop = LocalGlassBackdrop.current,
                style = GlasmioNavigationBarStyle.Portrait,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 26.dp)
                    .padding(top = 4.dp, bottom = 6.dp)
                    .navigationBarsPadding(),
            )
        }
        if (showFreeUseNotice) {
            FreeUseNoticeDialog(
                dontShowAgain = freeUseNoticeDontShowAgain,
                onDontShowAgainChange = { checked ->
                    freeUseNoticeDontShowAgain = checked
                    prefs.edit()
                        .putBoolean("free_use_notice_dont_show_again", checked)
                        .apply()
                },
                onDismiss = { showFreeUseNotice = false },
                onOpenSource = {
                    activity.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://github.com/khpyd777/Screen-Translator")
                        )
                    )
                },
            )
        }
        }
        )
    }
}
}

@Composable
private fun LiquidGlassPanel(
    content: @Composable ColumnScope.() -> Unit
) {
    GlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = ContinuousRoundedRectangle(24.dp),
        emphasis = GlassEmphasis.Regular,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 15.dp),
            content = content,
        )
    }
}

@Composable
private fun SectionTitle(title: String, caption: String) {
    Column {
        Text(title, color = ink(), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(3.dp))
        Text(
            caption,
            color = ink(),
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
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(code, color = ink(), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(7.dp))
            Text(label, color = ink(), fontSize = 10.sp, fontWeight = FontWeight.Medium)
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
    GlassSurface(
        modifier = modifier.height(70.dp),
        shape = ContinuousRoundedRectangle(20.dp),
        emphasis = if (selected) GlassEmphasis.Prominent else GlassEmphasis.Regular,
        onClick = onClick,
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 9.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(28.dp)
                    .border(1.dp, tint.copy(alpha = if (selected) 0.95f else 0.45f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(Icons.Default.CheckCircle, null, tint = tint, modifier = Modifier.size(17.dp))
                } else {
                    Box(Modifier.size(6.dp).border(1.dp, tint, CircleShape))
                }
            }
            Spacer(Modifier.width(7.dp))
            Column {
                Text(title, color = ink(), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(detail, color = muted(), fontSize = 9.sp)
            }
        }
    }
}

/** Shared liquid press feedback: a soft capsule expands on contact and springs back. */
@Suppress("UNUSED_PARAMETER")
@Composable
private fun LiquidActionButton(
    modifier: Modifier = Modifier,
    shape: Shape = ContinuousRoundedRectangle(17.dp),
    tint: Color = Sky,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    GlassSurface(
        modifier = modifier,
        shape = shape,
        emphasis = if (selected) GlassEmphasis.Prominent else GlassEmphasis.Regular,
        enabled = enabled,
        onClick = onClick,
        content = content,
    )
}
