package com.screentranslator.app

import android.app.Activity
import android.content.Intent
import android.content.Context
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { TranslatorHome(this) }
    }
}

@Composable
private fun TranslatorHome(activity: MainActivity) {
    var online by remember { mutableStateOf(false) }
    var opacity by remember { mutableFloatStateOf(0.94f) }
    var status by remember { mutableStateOf("尚未开始") }
    val captureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val service = Intent(activity, ScreenTranslateService::class.java).apply {
                action = ScreenTranslateService.ACTION_START
                putExtra(ScreenTranslateService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenTranslateService.EXTRA_DATA, result.data)
                putExtra(ScreenTranslateService.EXTRA_ONLINE, online)
                putExtra(ScreenTranslateService.EXTRA_OPACITY, opacity)
            }
            ContextCompat.startForegroundService(activity, service)
            status = "翻译服务已启动"
        } else status = "未授予屏幕录制权限"
    }

    MaterialTheme {
        Scaffold { padding ->
            Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("屏幕实时翻译器", style = MaterialTheme.typography.headlineMedium)
                Text("英文 / 日文 → 简体中文", color = MaterialTheme.colorScheme.primary)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("自由框模式", style = MaterialTheme.typography.titleLarge)
                        Text("启动后会出现可拖动的翻译框。拖动标题栏移动，拖动右下角调整大小。只翻译框内识别到的文字。")
                    }
                }
                Text("翻译方式", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(selected = !online, onClick = { online = false }, label = { Text("离线优先") })
                    FilterChip(selected = online, onClick = { online = true }, label = { Text("在线接口") })
                }
                Text(if (online) "在线模式使用 MyMemory 公共翻译接口；网络不可用或接口失败时自动尝试离线模型。" else "离线模式使用 Google ML Kit 翻译模型，首次使用需要联网下载英文/日文模型。")
                Text("悬浮框透明度：${(opacity * 100).toInt()}%")
                Slider(value = opacity, onValueChange = { opacity = it }, valueRange = 0.35f..1f)
                Button(onClick = {
                    if (!Settings.canDrawOverlays(activity)) {
                        activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${activity.packageName}")))
                        status = "请允许显示在其他应用上层，然后返回并再次点击开始"
                    } else {
                        val manager = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                        captureLauncher.launch(manager.createScreenCaptureIntent())
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("开始翻译") }
                OutlinedButton(onClick = {
                    activity.startService(Intent(activity, ScreenTranslateService::class.java).setAction(ScreenTranslateService.ACTION_PAUSE))
                    status = "已暂停"
                }, modifier = Modifier.fillMaxWidth()) { Text("暂停翻译") }
                OutlinedButton(onClick = {
                    activity.startService(Intent(activity, ScreenTranslateService::class.java).setAction(ScreenTranslateService.ACTION_RESUME))
                    status = "继续翻译"
                }, modifier = Modifier.fillMaxWidth()) { Text("继续翻译") }
                OutlinedButton(onClick = {
                    activity.startService(Intent(activity, ScreenTranslateService::class.java).setAction(ScreenTranslateService.ACTION_STOP))
                    status = "已停止"
                }, modifier = Modifier.fillMaxWidth()) { Text("停止并关闭悬浮框") }
                Text("状态：$status", style = MaterialTheme.typography.bodyMedium)
                HorizontalDivider()
                Text("使用说明", style = MaterialTheme.typography.titleMedium)
                Text("1. 点击开始翻译并允许系统屏幕录制。\n2. 在其他应用上会显示自由翻译框。\n3. 拖动顶部区域移动翻译框，拖动右下角改变大小。\n4. 翻译结果显示在识别文字附近。\n5. Android 系统可能会在录屏期间显示系统提示，这是正常的隐私保护机制。")
            }
        }
    }
}
