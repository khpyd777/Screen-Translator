package com.screentranslator.app

import android.text.Html
import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Bounded translation engine.
 * Online mode tries two public endpoints. Offline mode uses NLLB-200 ONNX locally.
 * Every network path has a timeout so one stalled request
 * cannot leave the overlay permanently in "translating" state.
 */
class TranslatorEngine(private val onlineMode: Boolean, context: Context? = null) {
    private val appContext = context?.applicationContext
    private val nllbModelManager by lazy { appContext?.let { NllbModelManager(it) } }
    @Volatile private var nllbEngine: NllbTranslatorEngine? = null
    private val nllbLoadMutex = Mutex()
    private val nllbTranslateMutex = Mutex()
    private val engineStateLock = Any()
    @Volatile private var closed = false

    @Volatile
    var onStatus: ((String) -> Unit)? = null

    suspend fun translate(text: String, japaneseSource: Boolean): String {
        if (closed) throw CancellationException("翻译引擎已关闭")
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
            val activeEngine = loadNllbEngine()
            nllbTranslateMutex.withLock {
                withContext(Dispatchers.Default) {
                    activeEngine.translate(
                        sourceText,
                        if (japaneseSource) "jpn_Jpan" else "eng_Latn",
                        "zho_Hans"
                    )
                }
            }.trim().also { translated ->
                if (translated.isBlank() || translated.equals(sourceText, ignoreCase = true)) {
                    onStatus?.invoke("NLLB 本地翻译未返回有效中文")
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e("ScreenTranslator", "NLLB offline translation failed", error)
            onStatus?.invoke("NLLB 离线翻译失败：" + (error.message ?: error.javaClass.simpleName))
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
        val ready = nllbModelManager?.isModelReady() == true
        return Triple(ready, ready, ready)
    }

    suspend fun areRequiredModelsDownloaded(): Boolean =
        nllbModelManager?.isModelReady() == true

    suspend fun downloadRequiredModels(context: Context, onProgress: ((String) -> Unit)? = null) {
        val manager = nllbModelManager ?: NllbModelManager(context.applicationContext)
        onProgress?.invoke("正在连接 NLLB 模型镜像（总计约 658 MB）…")
        manager.downloadModel { progress ->
            val percent = (progress.fraction * 100f).toInt()
            val speedMb = progress.bytesPerSecond / (1024L * 1024L)
            val phase = if (progress.verifying) "校验 SHA-256" else "下载"
            onProgress?.invoke(
                "$phase ${progress.currentFileIndex}/${progress.totalFiles}：" +
                    "${progress.currentFileName} · $percent% · ${speedMb} MB/s"
            )
        }
        onProgress?.invoke("模型文件下载并完成 SHA-256 校验，正在启动本地引擎…")
        loadNllbEngine()
        verifyOfflineTranslations(onProgress)
        onProgress?.invoke("NLLB 离线模型验证通过：英文→中文、日文→中文")
    }

    suspend fun verifyOfflineTranslations(onProgress: ((String) -> Unit)? = null) {
        val activeEngine = loadNllbEngine()
        val probes = listOf(
            Triple("eng_Latn", "Good morning.", "英文→中文"),
            Triple("jpn_Jpan", "こんにちは、今日はいい天気です。", "日文→中文")
        )
        for ((source, sample, label) in probes) {
            onProgress?.invoke("正在进行 $label 本地实测…")
            val translated = nllbTranslateMutex.withLock {
                withContext(Dispatchers.Default) {
                    activeEngine.translate(sample, source, "zho_Hans")
                }
            }.trim()
            if (translated.isBlank() || translated.equals(sample, true) ||
                translated.none { it.code in 0x4E00..0x9FFF }) {
                throw IllegalStateException("$label 实测未返回有效中文：${translated.take(80)}")
            }
        }
    }

    private suspend fun loadNllbEngine(): NllbTranslatorEngine {
        if (closed) throw CancellationException("翻译引擎已关闭")
        nllbEngine?.let { return it }
        return nllbLoadMutex.withLock {
            if (closed) throw CancellationException("翻译引擎已关闭")
            nllbEngine?.let { return@withLock it }
            val manager = nllbModelManager
                ?: throw IllegalStateException("离线引擎未取得 Android Context")
            if (!manager.isModelReady()) {
                throw IllegalStateException("尚未安装完整的 NLLB 模型。请先下载模型并完成校验。")
            }
            onStatus?.invoke("正在加载 NLLB 本地模型（首次可能需要一些时间）…")
            val loaded = withContext(Dispatchers.IO) {
                NllbTranslatorEngine.load(manager.modelDir)
            }
            synchronized(engineStateLock) {
                if (closed) {
                    loaded.close()
                    throw CancellationException("翻译引擎已关闭")
                }
                nllbEngine = loaded
            }
            loaded
        }
    }

    /** Load the single multilingual NLLB engine before live OCR starts. */
    suspend fun warmUp(japaneseSource: Boolean) {
        loadNllbEngine()
    }

    fun close() {
        val engineToClose = synchronized(engineStateLock) {
            closed = true
            nllbEngine.also { nllbEngine = null }
        }
        runCatching { engineToClose?.close() }
    }
}
