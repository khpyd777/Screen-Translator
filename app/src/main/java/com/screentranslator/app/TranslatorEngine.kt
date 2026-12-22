package com.screentranslator.app

import android.text.Html
import android.os.Build
import android.util.Log
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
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

    /** Download both supported offline language models before the user starts translation. */
    suspend fun downloadRequiredModels(onProgress: ((String) -> Unit)? = null) {
        onProgress?.invoke("正在下载英语离线模型…")
        translator(false)
        onProgress?.invoke("英语模型完成，正在下载日语离线模型…")
        translator(true)
        onProgress?.invoke("英语和日语离线模型均已下载")
    }

    private suspend fun translator(japaneseSource: Boolean): Translator {
        val current = if (japaneseSource) japanese else english
        if (current != null) return current
        val mutex = if (japaneseSource) japaneseMutex else englishMutex

        return mutex.withLock {
            val existing = if (japaneseSource) japanese else english
            if (existing != null) return@withLock existing

            onStatus?.invoke(if (japaneseSource) "正在准备日文离线模型（首次需要下载）" else "正在准备英文离线模型（首次需要下载）")
            val options = TranslatorOptions.Builder()
                .setSourceLanguage(if (japaneseSource) TranslateLanguage.JAPANESE else TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.CHINESE)
                .build()
            val created = Translation.getClient(options)
            try {
                withTimeout(90_000L) {
                    suspendCancellableCoroutine<Unit> { continuation ->
                        created.downloadModelIfNeeded()
                            .addOnSuccessListener { if (continuation.isActive) continuation.resume(Unit) }
                            .addOnFailureListener { error -> if (continuation.isActive) continuation.resumeWithException(error) }
                    }
                }
            } catch (error: Exception) {
                created.close()
                throw error
            }
            if (japaneseSource) japanese = created else english = created
            onStatus?.invoke("离线模型已就绪")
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
