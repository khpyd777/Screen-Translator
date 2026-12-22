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
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.launch

private val Night = Color(0xFF11151B)
private val NightBlue = Color(0xFF1B222B)
private val Ink = Color(0xFFF2F5F7)
private val Muted = Color(0xFFADB7C1)
private val Violet = Color(0xFF9FBCCB)
private val Cyan = Color(0xFFB7D7E2)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(17, 21, 27)
        window.navigationBarColor = android.graphics.Color.rgb(17, 21, 27)
        window.decorView.systemUiVisibility = 0
        setContent { TranslatorHome(this) }
    }
}

@Composable
private fun TranslatorHome(activity: MainActivity) {
    var online by remember { mutableStateOf(true) }
    var opacity by remember { mutableFloatStateOf(0.88f) }
    var status by remember { mutableStateOf("准备就绪") }
    val prefs = remember { activity.getSharedPreferences("translator_setup", Context.MODE_PRIVATE) }
    var offlineModelsReady by remember { mutableStateOf(prefs.getBoolean("offline_models_ready", false)) }
    var downloadingModels by remember { mutableStateOf(false) }
    val uiScope = rememberCoroutineScope()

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
            status = "服务已启动 · 只识别自由框内部"
        } else {
            status = "未授予屏幕录制权限"
        }
    }



    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Violet,
            onPrimary = Color.White,
            background = Night,
            surface = Color(0xFF17233B),
            onSurface = Ink
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF101419), Color(0xFF1B222A), Color(0xFF121820))
                    )
                )
        ) {


            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(21.dp),
                        color = Color.White.copy(alpha = 0.07f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                        shadowElevation = 7.dp
                    ) {
                        Box(Modifier.size(58.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Translate, null, tint = Cyan, modifier = Modifier.size(31.dp))
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("屏幕实时翻译器", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("SCREEN TRANSLATOR  /  FROSTED GLASS", color = Muted, fontSize = 9.sp, letterSpacing = 1.1.sp)
                    }
                }

                GlassCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("框内实时翻译", color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            Text("AUTO DETECT  ·  EN / JA  →  ZH", color = Cyan, fontSize = 10.sp, letterSpacing = 1.sp)
                        }
                        GlassPill("2.0 SEC", accent = Cyan)
                    }
                    Spacer(Modifier.height(13.dp))
                    Text(
                        "只识别自由框内部。自动判断英文或日文，不需要手动切换语言。翻译结果贴回原文字块位置。",
                        color = Muted,
                        fontSize = 13.sp,
                        lineHeight = 20.sp
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        StepChip("01", "截图", Cyan)
                        Text("›", color = Muted, fontSize = 18.sp)
                        StepChip("02", "自动识别", Violet)
                        Text("›", color = Muted, fontSize = 18.sp)
                        StepChip("03", "覆盖中文", Color(0xFF75D9B8))
                    }
                }

                GlassCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("翻译引擎", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Text("在线 / 离线", color = Muted, fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(9.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        FilterChip(
                            selected = !online,
                            onClick = { online = false },
                            label = { Text("离线翻译") },
                            leadingIcon = { Icon(Icons.Default.Cloud, null, modifier = Modifier.size(16.dp)) }
                        )
                        FilterChip(
                            selected = online,
                            onClick = { online = true },
                            label = { Text("在线翻译") },
                            leadingIcon = { Icon(Icons.Default.Bolt, null, modifier = Modifier.size(16.dp)) }
                        )
                    }
                    Text(
                        if (online) "在线翻译通过网络请求中文结果；需要可用网络。" else if (offlineModelsReady) "英语和日语离线模型已准备好，可以离线翻译。" else "请先下载英语和日语离线模型，下载完成后才能开始离线翻译。",
                        color = Muted,
                        fontSize = 11.sp,
                        lineHeight = 17.sp
                    )
                }

                GlassCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("离线语言包", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (offlineModelsReady) "英语 + 日语模型已下载" else "首次使用请先下载，约需等待网络完成",
                                color = if (offlineModelsReady) Color(0xFF75D9B8) else Muted,
                                fontSize = 11.sp
                            )
                        }
                        Icon(Icons.Default.CheckCircle, null, tint = if (offlineModelsReady) Color(0xFF75D9B8) else Muted)
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        enabled = !downloadingModels,
                        onClick = {
                            downloadingModels = true
                            status = "正在准备离线语言包…"
                            uiScope.launch {
                                val modelEngine = TranslatorEngine(false)
                                try {
                                    modelEngine.downloadRequiredModels { message -> status = message }
                                    offlineModelsReady = true
                                    prefs.edit().putBoolean("offline_models_ready", true).apply()
                                    status = "英语和日语离线模型下载完成，可以开始翻译"
                                } catch (error: Exception) {
                                    offlineModelsReady = false
                                    prefs.edit().putBoolean("offline_models_ready", false).apply()
                                    status = "模型下载失败：请检查网络后重试"
                                } finally {
                                    modelEngine.close()
                                    downloadingModels = false
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(15.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF344957))
                    ) {
                        Icon(Icons.Default.Download, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (downloadingModels) "正在下载语言包…" else if (offlineModelsReady) "重新下载 / 检查语言包" else "先下载英语 + 日语语言包")
                    }
                    Text("下载完成后，离线模式才允许启动。在线模式不需要下载语言包。", color = Muted, fontSize = 10.sp, lineHeight = 15.sp)
                }

                GlassCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("译文层透明度", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Text("${(opacity * 100).toInt()}%", color = Cyan, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    Slider(value = opacity, onValueChange = { opacity = it }, valueRange = 0.45f..0.95f)
                    Text("翻译框边缘带动态反射亮边；拖动顶部玻璃栏移动区域，拖动右下角调整大小。", color = Muted, fontSize = 11.sp, lineHeight = 17.sp)
                }

                Button(
                    onClick = {
                        if (!online && !offlineModelsReady) {
                            status = "请先点击‘先下载英语 + 日语语言包’，下载完成后再开始翻译"
                        } else if (!Settings.canDrawOverlays(activity)) {
                            activity.startActivity(
                                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${activity.packageName}"))
                            )
                            status = "请先允许显示在其他应用上层，再返回点击开始"
                        } else {
                            val manager = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                            captureLauncher.launch(manager.createScreenCaptureIntent())
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(59.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF557080)),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 5.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text("开始 · 2 秒循环翻译", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassAction("暂停", Icons.Default.Pause, Modifier.weight(1f)) {
                        activity.startService(Intent(activity, ScreenTranslateService::class.java).setAction(ScreenTranslateService.ACTION_PAUSE))
                        status = "翻译已暂停"
                    }
                    GlassAction("继续", Icons.Default.PlayArrow, Modifier.weight(1f)) {
                        activity.startService(Intent(activity, ScreenTranslateService::class.java).setAction(ScreenTranslateService.ACTION_RESUME))
                        status = "翻译继续运行"
                    }
                }
                GlassAction("停止并关闭悬浮框", Icons.Default.Stop, Modifier.fillMaxWidth(), danger = true) {
                    activity.startService(Intent(activity, ScreenTranslateService::class.java).setAction(ScreenTranslateService.ACTION_STOP))
                    status = "悬浮框已关闭"
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White.copy(alpha = 0.075f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF69DDBB), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(9.dp))
                        Text("状态：$status", color = Ink, fontSize = 12.sp)
                    }
                }
                Text(
                    "刷新原则：每 2 秒尝试一次；上一轮未完成时不堆积旧截图。在线接口受网络和限流影响；首次离线模型下载可能需要更久。",
                    color = Muted.copy(alpha = 0.82f),
                    fontSize = 10.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 3.dp)
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun GlassCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(7.dp, RoundedCornerShape(22.dp)),
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFF303942).copy(alpha = 0.58f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = 0.085f),
                            Color(0xFF899BA7).copy(alpha = 0.035f),
                            Color.Transparent
                        )
                    )
                )
                .padding(18.dp),
            content = content
        )
    }
}

@Composable
private fun GlassPill(label: String, accent: Color) {
    Surface(
        shape = CircleShape,
        color = accent.copy(alpha = 0.09f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.32f))
    ) {
        Text(label, color = accent, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StepChip(number: String, label: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color.White.copy(alpha = 0.045f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.22f))
    ) {
        Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(number, color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(5.dp))
            Text(label, color = Ink, fontSize = 10.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun GlassAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (danger) Color(0xFFE59A9A) else Color(0xFFBCD1DC)
    Surface(
        modifier = modifier.height(53.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = Color.White.copy(alpha = 0.055f),
        border = BorderStroke(1.dp, if (danger) tint.copy(alpha = 0.32f) else Color.White.copy(alpha = 0.15f))
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 13.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, color = if (danger) tint else Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
