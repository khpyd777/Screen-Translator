package com.screentranslator.app

import android.text.Html
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import android.os.Build
import android.util.Log
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Bounded translation engine.
 * Online mode tries two public endpoints and then a time-bounded ML Kit fallback.
 * Offline mode uses only ML Kit. Every path has a timeout so one stalled request
 * cannot leave the overlay permanently in "translating" state.
 */
class TranslatorEngine(private val onlineMode: Boolean) {
    private var english: Translator? = null
    private var japanese: Translator? = null
    private val englishMutex = Mutex()
    private val japaneseMutex = Mutex()

    @Volatile
    var onStatus: ((String) -> Unit)? = null

    suspend fun translate(text: String, japaneseSource: Boolean): String {
        val sourceText = text.trim()
        if (sourceText.isBlank()) return ""

        // Online and offline are explicit modes. Do not silently fall back to
        // downloading a large offline model after an online timeout: that was
        // the reason the service could remain in "translating" for a long time.
        if (onlineMode) {
            val onlineResult = withTimeoutOrNull(3_600L) {
                try {
                    onlineTranslate(sourceText, japaneseSource)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w("ScreenTranslator", "Online translation failed", error)
                    null
                }
            }
            val clean = onlineResult?.trim().orEmpty()
            if (clean.isNotBlank() && !clean.equals(sourceText, ignoreCase = true)) return clean
            onStatus?.invoke("在线翻译没有返回，请检查网络或切换离线翻译")
            return ""
        }

        return try {
            val client = translator(japaneseSource)
            val offlineResult = withTimeoutOrNull(2_000L) {
                suspendCancellableCoroutine<String> { continuation ->
                    client.translate(sourceText)
                        .addOnSuccessListener { result ->
                            if (continuation.isActive) continuation.resume(result)
                        }
                        .addOnFailureListener { error ->
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                }
            }
            val clean = offlineResult?.trim().orEmpty()
            if (offlineResult == null) {
                onStatus?.invoke("本地翻译超过 2 秒，本轮已结束；会等待下一次文字变化")
                ""
            } else if (clean.isBlank() || clean.equals(sourceText, ignoreCase = true)) {
                onStatus?.invoke("离线翻译未返回有效中文，请检查语言模型")
                ""
            } else clean
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("ScreenTranslator", "Offline translation failed", error)
            onStatus?.invoke("离线翻译失败：${error.message ?: error.javaClass.simpleName}")
            ""
        }
    }

    private suspend fun onlineTranslate(text: String, japaneseSource: Boolean): String? = withContext(Dispatchers.IO) {
        val source = if (japaneseSource) "ja" else "en"
        val google = runCatching { googleQuickTranslate(text, source) }.getOrNull()
        if (!google.isNullOrBlank() && !google.equals(text, ignoreCase = true)) return@withContext google
        runCatching { myMemoryTranslate(text, source) }.getOrNull()
    }

    /** Public Google web endpoint. It may be throttled, so the MyMemory fallback follows it. */
    private fun googleQuickTranslate(text: String, source: String): String? {
        if (text.length > 420) return null
        val encoded = URLEncoder.encode(text, "UTF-8")
        val url = URL("https://translate.googleapis.com/translate_a/single?client=gtx&sl=$source&tl=zh-CN&dt=t&q=$encoded")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 1_000
            readTimeout = 1_300
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) ScreenTranslator/1.2.2")
        }
        try {
            if (connection.responseCode !in 200..299) return null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val segments = JSONArray(body).optJSONArray(0) ?: return null
            val translated = buildString {
                for (index in 0 until segments.length()) {
                    val segment = segments.optJSONArray(index) ?: continue
                    val part = segment.optString(0)
                    if (part != "null") append(part)
                }
            }.trim()
            return translated.takeIf { it.isNotBlank() && !it.equals(text, ignoreCase = true) }
        } finally {
            connection.disconnect()
        }
    }

    private fun myMemoryTranslate(text: String, source: String): String? {
        if (text.length > 450) return null
        val encoded = URLEncoder.encode(text, "UTF-8")
        val pair = URLEncoder.encode("$source|zh-CN", "UTF-8")
        val url = URL("https://api.mymemory.translated.net/get?q=$encoded&langpair=$pair")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 900
            readTimeout = 1_200
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ScreenTranslator/1.2.2 Android")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) return null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val raw = JSONObject(body).optJSONObject("responseData")?.optString("translatedText")
                ?.takeIf { it.isNotBlank() && !it.equals("null", true) } ?: return null
            val decoded = if (Build.VERSION.SDK_INT >= 24) {
                Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
            } else {
                @Suppress("DEPRECATION")
                Html.fromHtml(raw).toString()
            }
            return decoded.replace("\r", "").trim().takeIf { it.isNotBlank() && !it.equals(text, true) }
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Translation needs source and target language models. English, Japanese and Chinese
     * are all checked explicitly so a partially installed pair is never reported as ready.
     */
    /**
     * Return model availability in this order: Chinese target, Japanese source, English source.
     * Translator requires the source and target language models to be present.
     */
    suspend fun requiredModelStates(): Triple<Boolean, Boolean, Boolean> {
        val manager = RemoteModelManager.getInstance()
        return coroutineScope {
            val chinese = async {
                isModelDownloaded(manager, remoteModel(TranslateLanguage.CHINESE), "简体中文目标")
            }
            val japanese = async {
                isModelDownloaded(manager, remoteModel(TranslateLanguage.JAPANESE), "日语源")
            }
            val english = async {
                isModelDownloaded(manager, remoteModel(TranslateLanguage.ENGLISH), "英语源")
            }
            Triple(chinese.await(), japanese.await(), english.await())
        }
    }

    suspend fun areRequiredModelsDownloaded(): Boolean {
        val (chineseReady, japaneseReady, englishReady) = requiredModelStates()
        return chineseReady && japaneseReady && englishReady
    }

    /**
     * User-initiated download using the official Translator API.
     * It does not require Wi-Fi, but it does require a validated Internet connection.
     */
    /**
     * Download through the same supported Translator API that later performs translation.
     * Then verify model presence and run real English/Japanese sample translations.
     */
    /**
     * Download the two supported language pairs with visible stage reporting.
     * One overall deadline prevents an unresponsive Play Services request from
     * leaving the UI waiting for several minutes without a useful error.
     */
    /**
     * Download, verify model state, and run two local sample translations under
     * one hard deadline. Every stage is reported to the UI so a stalled Play
     * Services request cannot masquerade as an active download indefinitely.
     */
    suspend fun downloadRequiredModels(context: Context, onProgress: ((String) -> Unit)? = null) {
        val networkSummary = validateDownloadEnvironment(context)
        onProgress?.invoke(networkSummary)

        var activeStage = "准备请求 ML Kit 模型服务"
        val completed = withTimeoutOrNull(180_000L) {
            val conditions = DownloadConditions.Builder().build()
            val downloadSteps = listOf(
                false to "第 1/2 步：下载英文源模型与中文目标模型（模型约 30 MB）",
                true to "第 2/2 步：下载日文源模型（已下载的中文目标模型会复用）"
            )

            for ((japaneseSource, label) in downloadSteps) {
                activeStage = label
                onProgress?.invoke(label + "。正在等待 Google Play 服务确认下载…")
                val client = createTranslator(japaneseSource)
                try {
                    awaitVoid(client.downloadModelIfNeeded(conditions))
                } finally {
                    client.close()
                }
            }

            activeStage = "核对中文、英文、日文三个模型状态"
            onProgress?.invoke(activeStage + "…")
            val (chineseReady, japaneseReady, englishReady) = requiredModelStates()
            if (!chineseReady || !japaneseReady || !englishReady) {
                throw IllegalStateException(
                    "下载任务返回但模型状态不完整（中文目标=" + chineseReady +
                        "，英文源=" + englishReady + "，日文源=" + japaneseReady +
                        "）。ML Kit 尚未确认安装成功。"
                )
            }

            activeStage = "执行英文→中文离线试译"
            verifyOfflineTranslations { message ->
                activeStage = message
                onProgress?.invoke(message)
            }
            true
        } ?: false

        if (!completed) {
            throw IllegalStateException(
                "整个离线安装和测试超过 180 秒，卡在：" + activeStage +
                    "。本次等待已结束。请检查 Google Play 服务、网络访问 Google 下载服务及系统日期时间，再点按钮重试。"
            )
        }
        onProgress?.invoke("下载和实测通过：英文→中文、日文→中文均可离线翻译")
    }

    /**
     * Run actual local translations, not just a model-file existence check.
     * Offline mode is only marked ready when both probes return Chinese text.
     */
    suspend fun verifyOfflineTranslations(onProgress: ((String) -> Unit)? = null) {
        val (chineseReady, japaneseReady, englishReady) = requiredModelStates()
        if (!chineseReady || !japaneseReady || !englishReady) {
            throw IllegalStateException(
                "模型未完整安装（中文目标=" + chineseReady + "，日语源=" + japaneseReady +
                    "，英语源=" + englishReady + "）。"
            )
        }

        val probes = listOf(
            Triple(false, "Good morning.", "英译中"),
            Triple(true, "こんにちは、今日はいい天気です。", "日译中")
        )
        for ((japaneseSource, sample, label) in probes) {
            onProgress?.invoke("正在执行" + label + "离线实测…")
            val client = createTranslator(japaneseSource)
            try {
                val translated = withTimeoutOrNull(15_000L) {
                    awaitString(client.translate(sample))
                }?.trim().orEmpty()
                val hasChinese = translated.any { it.code in 0x4E00..0x9FFF }
                if (translated.isBlank() || translated.equals(sample, ignoreCase = true) || !hasChinese) {
                    throw IllegalStateException(label + "实测未返回有效中文：" + translated.take(80))
                }
            } finally {
                client.close()
            }
        }
    }

    private fun validateDownloadEnvironment(context: Context): String {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: throw IllegalStateException("无法读取 Android 网络状态")
        val network = manager.activeNetwork
            ?: throw IllegalStateException("当前没有活动网络。请先连接 Wi-Fi 或移动数据。")
        val capabilities = manager.getNetworkCapabilities(network)
            ?: throw IllegalStateException("无法读取当前网络能力，请切换网络后重试。")
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            throw IllegalStateException("当前网络没有互联网访问能力。")
        }
        val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        if (!validated) {
            throw IllegalStateException(
                "Android 尚未验证当前网络可访问互联网。请先打开网页确认网络正常，关闭需要网页登录的 Wi-Fi 门户或 VPN/私人 DNS 后重试。"
            )
        }
        val transport = when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "移动数据"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "以太网"
            else -> "其他网络"
        }
        val playServices = try {
            @Suppress("DEPRECATION")
            context.packageManager.getApplicationInfo("com.google.android.gms", 0)
        } catch (_: Exception) {
            throw IllegalStateException("设备未检测到 Google Play 服务。ML Kit 当前翻译下载接口需要可用的 Google 服务组件；请安装或启用 Google Play 服务后重试。")
        }
        if (!playServices.enabled) {
            throw IllegalStateException("Google Play 服务当前已停用。请在系统设置中启用并更新 Google Play 服务后重试。")
        }
        val gmsVersion = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo("com.google.android.gms", 0).versionName
        }.getOrNull() ?: "未知"
        return "网络检查：" + transport + "；系统联网验证=" +
            (if (validated) "通过" else "未通过") + "；Google Play 服务=" + gmsVersion + "。"
    }

    private suspend fun isModelDownloaded(
        manager: RemoteModelManager,
        model: TranslateRemoteModel,
        label: String
    ): Boolean {
        return withTimeoutOrNull(15_000L) {
            awaitBoolean(manager.isModelDownloaded(model))
        } ?: throw IllegalStateException(
            "查询${label}模型状态超过 15 秒，Google Play 服务没有响应。请更新/启用 Google Play 服务，切换网络后重试。"
        )
    }

    private fun remoteModel(language: String): TranslateRemoteModel =
        TranslateRemoteModel.Builder(language).build()

    private fun createTranslator(japaneseSource: Boolean): Translator {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(if (japaneseSource) TranslateLanguage.JAPANESE else TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.CHINESE)
            .build()
        return Translation.getClient(options)
    }

    private suspend fun awaitVoid(task: Task<Void>) {
        suspendCancellableCoroutine<Unit> { continuation ->
            task.addOnSuccessListener {
                if (continuation.isActive) continuation.resume(Unit)
            }.addOnFailureListener { error ->
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        }
    }

    private suspend fun awaitString(task: Task<String>): String {
        return suspendCancellableCoroutine { continuation ->
            task.addOnSuccessListener { result ->
                if (continuation.isActive) continuation.resume(result)
            }.addOnFailureListener { error ->
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        }
    }

    private suspend fun awaitBoolean(task: Task<Boolean>): Boolean {
        return suspendCancellableCoroutine { continuation ->
            task.addOnSuccessListener { result ->
                if (continuation.isActive) continuation.resume(result)
            }.addOnFailureListener { error ->
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        }
    }

    /** Prepare the language pair selected before screen capture starts. */
    suspend fun warmUp(japaneseSource: Boolean) {
        translator(japaneseSource = japaneseSource)
    }

    private suspend fun translator(japaneseSource: Boolean): Translator {
        val current = if (japaneseSource) japanese else english
        if (current != null) return current
        val mutex = if (japaneseSource) japaneseMutex else englishMutex

        return mutex.withLock {
            val existing = if (japaneseSource) japanese else english
            if (existing != null) return@withLock existing

            val languageName = if (japaneseSource) "日语" else "英语"
            // The home screen already verified the required models before capture starts.
            // Avoid querying Google Play services again on the first live OCR round.
            val created = createTranslator(japaneseSource)
            if (japaneseSource) japanese = created else english = created
            onStatus?.invoke("${languageName}离线翻译已就绪")
            created
        }
    }

    fun close() {
        english?.close()
        japanese?.close()
        english = null
        japanese = null
    }
}
