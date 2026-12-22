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
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

private val Ink = Color(0xFF202640)
private val MutedInk = Color(0xFF65708D)
private val Violet = Color(0xFF6257B7)
private val GlassWhite = Color.White.copy(alpha = 0.60f)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(235, 239, 255)
        window.navigationBarColor = android.graphics.Color.rgb(235, 239, 255)
        setContent { TranslatorHome(this) }
    }
}

@Composable
private fun TranslatorHome(activity: MainActivity) {
    var online by remember { mutableStateOf(true) }
    var opacity by remember { mutableFloatStateOf(0.88f) }
    var status by remember { mutableStateOf("准备就绪") }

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
            status = "翻译服务已启动 · 自由框模式"
        } else {
            status = "未授予屏幕录制权限"
        }
    }

    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Violet,
            onPrimary = Color.White,
            background = Color(0xFFEFF2FF),
            surface = Color(0xFFF7F8FF),
            onSurface = Ink
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            Color(0xFFF8F5FF),
                            Color(0xFFE8EEFF),
                            Color(0xFFF4F0FF)
                        )
                    )
                )
        ) {
            // Soft light pools create a glass-like depth without expensive real-time blur.
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 68.dp, y = (-42).dp)
                    .size(230.dp)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0xFFB9C7FF).copy(alpha = 0.65f), Color.Transparent)
                        ),
                        CircleShape
                    )
            )
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = (-78).dp, y = 54.dp)
                    .size(250.dp)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0xFFE7C9FF).copy(alpha = 0.62f), Color.Transparent)
                        ),
                        CircleShape
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color.White.copy(alpha = 0.67f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.95f)),
                        shadowElevation = 8.dp
                    ) {
                        Box(Modifier.size(54.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Translate,
                                contentDescription = null,
                                tint = Violet,
                                modifier = Modifier.size(29.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "屏幕实时翻译器",
                            color = Ink,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text("ENGLISH / 日本語  →  简体中文", color = MutedInk, fontSize = 11.sp)
                    }
                }

                GlassPanel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Bolt, contentDescription = null, tint = Violet)
                        Spacer(Modifier.width(8.dp))
                        Text("快速翻译", color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                        Spacer(Modifier.weight(1f))
                        GlassTag("自由框")
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "拖动顶部液态玻璃栏移动识别区域，拖动右下角调整大小。系统逐行识别并翻译，减少译文错位和重叠。",
                        color = MutedInk,
                        fontSize = 13.sp,
                        lineHeight = 20.sp
                    )
                }

                GlassPanel {
                    Text("翻译引擎", color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilterChip(
                            selected = !online,
                            onClick = { online = false },
                            label = { Text("离线优先") },
                            leadingIcon = { Icon(Icons.Default.Cloud, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                        FilterChip(
                            selected = online,
                            onClick = { online = true },
                            label = { Text("在线优先") },
                            leadingIcon = { Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                    }
                    Text(
                        if (online) {
                            "在线优先：优先在线翻译以缩短首次等待；网络失败时回退到离线模型。首次离线使用仍需下载语言模型。"
                        } else {
                            "离线优先：使用本机 ML Kit 模型，首次使用需下载英文/日文模型；之后可离线翻译。"
                        },
                        color = MutedInk,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }

                GlassPanel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("悬浮框透明度", color = Ink, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Text("${(opacity * 100).toInt()}%", color = Violet, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = opacity,
                        onValueChange = { opacity = it },
                        valueRange = 0.45f..0.92f
                    )
                    Text("调节译文层透明度；玻璃标题栏保持高透亮度，便于拖动和查看状态。", color = MutedInk, fontSize = 11.sp)
                }

                Button(
                    onClick = {
                        if (!Settings.canDrawOverlays(activity)) {
                            activity.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${activity.packageName}")
                                )
                            )
                            status = "请允许显示在其他应用上层，然后返回并再次开始"
                        } else {
                            val manager = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            captureLauncher.launch(manager.createScreenCaptureIntent())
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(22.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Violet),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 6.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("开始实时翻译", fontWeight = FontWeight.SemiBold)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            activity.startService(Intent(activity, ScreenTranslateService::class.java).setAction(ScreenTranslateService.ACTION_PAUSE))
                            status = "翻译已暂停"
                        },
                        modifier = Modifier.weight(1f).height(52.dp),
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.95f))
                    ) {
                        Icon(Icons.Default.Pause, contentDescription = null)
                        Spacer(Modifier.width(5.dp))
                        Text("暂停")
                    }
                    OutlinedButton(
                        onClick = {
                            activity.startService(Intent(activity, ScreenTranslateService::class.java).setAction(ScreenTranslateService.ACTION_RESUME))
                            status = "翻译继续运行"
                        },
                        modifier = Modifier.weight(1f).height(52.dp),
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.95f))
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(5.dp))
                        Text("继续")
                    }
                }
                OutlinedButton(
                    onClick = {
                        activity.startService(Intent(activity, ScreenTranslateService::class.java).setAction(ScreenTranslateService.ACTION_STOP))
                        status = "悬浮框已关闭"
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.95f))
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("停止并关闭悬浮框")
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.48f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.8f))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(8.dp).background(Color(0xFF43A889), CircleShape))
                        Spacer(Modifier.width(9.dp))
                        Text("状态：$status", color = Ink, fontSize = 12.sp)
                    }
                }

                GlassPanel {
                    Text("本次性能优化", color = Ink, fontWeight = FontWeight.SemiBold)
                    Text(
                        "• 限制截图频率，避免重复处理每一帧\n• 英文与日文 OCR 同时执行\n• 多段翻译并发处理，并缓存已翻译内容\n• 采集屏幕时短暂隐藏译文层，避免把译文再次识别",
                        color = MutedInk,
                        fontSize = 12.sp,
                        lineHeight = 19.sp
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun GlassPanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(10.dp, RoundedCornerShape(26.dp)),
        shape = RoundedCornerShape(26.dp),
        color = GlassWhite,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.94f))
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.64f),
                            Color(0xFFE7EAFF).copy(alpha = 0.35f),
                            Color.White.copy(alpha = 0.52f)
                        )
                    )
                )
                .padding(18.dp),
            content = content
        )
    }
}

@Composable
private fun GlassTag(label: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = Color.White.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, Color.White),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
            color = Violet,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
