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
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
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
            val onlineResult = withTimeoutOrNull(4_800L) {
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
            val offlineResult = withTimeoutOrNull(8_000L) {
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
            if (clean.isBlank() || clean.equals(sourceText, ignoreCase = true)) {
                onStatus?.invoke("离线翻译未返回，请确认语言模型已下载")
                ""
            } else clean
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("ScreenTranslator", "Offline translation failed", error)
            onStatus?.invoke("离线翻译失败；请检查语言模型或网络")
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
            connectTimeout = 1_400
            readTimeout = 1_800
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
            connectTimeout = 1_200
            readTimeout = 1_700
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
     * Translation needs source and target models. English is built in; Japanese-to-Chinese
     * needs both the Japanese source and simplified-Chinese target models.
     */
    suspend fun requiredModelStates(): Pair<Boolean, Boolean> {
        val manager = RemoteModelManager.getInstance()
        val chineseReady = runCatching {
            isModelDownloaded(manager, remoteModel(TranslateLanguage.CHINESE), "简体中文目标")
        }.getOrDefault(false)
        val japaneseReady = runCatching {
            isModelDownloaded(manager, remoteModel(TranslateLanguage.JAPANESE), "日语源")
        }.getOrDefault(false)
        return chineseReady to japaneseReady
    }

    suspend fun areRequiredModelsDownloaded(): Boolean {
        val (chineseReady, japaneseReady) = requiredModelStates()
        return chineseReady && japaneseReady
    }

    /**
     * User-initiated download using the official Translator API.
     * It does not require Wi-Fi, but it does require a validated Internet connection.
     */
    suspend fun downloadRequiredModels(context: Context, onProgress: ((String) -> Unit)? = null) {
        validateDownloadEnvironment(context)
        val chineseModel = remoteModel(TranslateLanguage.CHINESE)
        val japaneseModel = remoteModel(TranslateLanguage.JAPANESE)
        val manager = RemoteModelManager.getInstance()

        onProgress?.invoke("正在检查简体中文目标模型…")
        if (!isModelDownloaded(manager, chineseModel, "简体中文目标")) {
            downloadForLanguage(false, "简体中文目标模型", onProgress)
        }

        onProgress?.invoke("正在检查日语源模型…")
        if (!isModelDownloaded(manager, japaneseModel, "日语源")) {
            downloadForLanguage(true, "日语源模型", onProgress)
        }

        onProgress?.invoke("正在验证中文目标与日语源模型…")
        if (!isModelDownloaded(manager, chineseModel, "简体中文目标")) {
            throw IllegalStateException("设备仍未检测到简体中文目标模型。请检查网络和 Google Play 服务后重试。")
        }
        if (!isModelDownloaded(manager, japaneseModel, "日语源")) {
            throw IllegalStateException("设备仍未检测到日语源模型。日语离线翻译尚未就绪，请重试下载。")
        }
        onProgress?.invoke("中文目标模型 + 日语源模型均已验证；英语源模型为内置模型")
    }

    private fun validateDownloadEnvironment(context: Context) {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: throw IllegalStateException("无法读取 Android 网络状态")
        val network = manager.activeNetwork
            ?: throw IllegalStateException("当前没有活动网络。请先连接 Wi-Fi 或移动数据。")
        val capabilities = manager.getNetworkCapabilities(network)
            ?: throw IllegalStateException("无法读取当前网络能力，请切换网络后重试。")
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            throw IllegalStateException("当前网络没有互联网访问能力。")
        }
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
            throw IllegalStateException("Android 尚未验证当前网络可访问互联网。请关闭需要登录的 Wi-Fi 门户、检查 VPN/私人 DNS，或切换网络。")
        }

        val playServices = try {
            @Suppress("DEPRECATION")
            context.packageManager.getApplicationInfo("com.google.android.gms", 0)
        } catch (_: Exception) {
            throw IllegalStateException("设备未检测到 Google Play 服务。ML Kit 离线语言模型需要 Google Play 服务；请安装或启用 Google Play 服务后重试。")
        }
        if (!playServices.enabled) {
            throw IllegalStateException("Google Play 服务当前已停用。请在系统设置中启用并更新 Google Play 服务后重试。")
        }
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

    private suspend fun downloadForLanguage(
        japaneseSource: Boolean,
        label: String,
        onProgress: ((String) -> Unit)? = null
    ) {
        val client = createTranslator(japaneseSource)
        try {
            onProgress?.invoke("网络和 Google Play 服务检查通过，正在请求下载$label…")
            val completed = withTimeoutOrNull(120_000L) {
                // The official API returns a Task that finishes only after the required models are installed.
                awaitVoid(client.downloadModelIfNeeded(DownloadConditions.Builder().build()))
                true
            } ?: false
            if (!completed) {
                throw IllegalStateException("$label 两分钟内没有完成下载。网络可能无法访问 Google 模型服务；请切换 Wi-Fi/移动数据，检查 VPN 或私人 DNS 后重试。")
            }
            onProgress?.invoke("${label}下载任务已完成，正在验证设备模型…")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val reason = error.message ?: error.cause?.message ?: error.javaClass.simpleName
            throw IllegalStateException("${label}下载失败：$reason", error)
        } finally {
            client.close()
        }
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

    private suspend fun awaitBoolean(task: Task<Boolean>): Boolean {
        return suspendCancellableCoroutine { continuation ->
            task.addOnSuccessListener { result ->
                if (continuation.isActive) continuation.resume(result)
            }.addOnFailureListener { error ->
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        }
    }

    private suspend fun translator(japaneseSource: Boolean): Translator {
        val current = if (japaneseSource) japanese else english
        if (current != null) return current
        val mutex = if (japaneseSource) japaneseMutex else englishMutex

        return mutex.withLock {
            val existing = if (japaneseSource) japanese else english
            if (existing != null) return@withLock existing

            val languageName = if (japaneseSource) "日语" else "英语"
            onStatus?.invoke("正在确认${languageName}离线模型…")
            val manager = RemoteModelManager.getInstance()
            if (!isModelDownloaded(manager, remoteModel(TranslateLanguage.CHINESE), "简体中文目标")) {
                throw IllegalStateException("离线模式缺少简体中文目标模型。请先在主界面下载中文模型。")
            }
            if (japaneseSource &&
                !isModelDownloaded(manager, remoteModel(TranslateLanguage.JAPANESE), "日语源")
            ) {
                throw IllegalStateException("离线模式缺少日语源模型。请先在主界面下载日语模型。")
            }
            // Never start a hidden download inside live offline translation.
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
