package com.screentranslator.app

import android.text.Html
import android.os.Build
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Online-first translation with an on-device ML Kit fallback.
 * Online calls are deliberately short so a slow public endpoint cannot freeze the overlay.
 * The first offline translation can take longer while ML Kit downloads its language model.
 */
class TranslatorEngine(private val onlineMode: Boolean) {
    private var english: Translator? = null
    private var japanese: Translator? = null
    private val englishMutex = Mutex()
    private val japaneseMutex = Mutex()

    @Volatile
    var onStatus: ((String) -> Unit)? = null

    suspend fun translate(text: String, japaneseSource: Boolean): String {
        if (text.isBlank()) return ""

        if (onlineMode) {
            val online = withTimeoutOrNull(1400L) {
                try {
                    onlineTranslate(text, japaneseSource)
                } catch (_: Exception) {
                    null
                }
            }
            if (!online.isNullOrBlank() && !online.equals(text, ignoreCase = true)) {
                return online
            }
        }

        return try {
            val client = translator(japaneseSource)
            suspendCancellableCoroutine { continuation ->
                client.translate(text)
                    .addOnSuccessListener { result ->
                        if (continuation.isActive) continuation.resume(result)
                    }
                    .addOnFailureListener { error ->
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
            }.trim().takeIf { it.isNotBlank() && !it.equals(text, ignoreCase = true) }.orEmpty()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            onStatus?.invoke("离线翻译暂不可用，请检查语言模型")
            ""
        }
    }

    private suspend fun onlineTranslate(text: String, japaneseSource: Boolean): String = withContext(Dispatchers.IO) {
        runInterruptible {
            val source = if (japaneseSource) "ja" else "en"
            runCatching { googleQuickTranslate(text, source) }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: myMemoryTranslate(text, source)
        }
    }

    /** Fast Google web endpoint; it is public but undocumented and may be rate-limited. */
    private fun googleQuickTranslate(text: String, source: String): String? {
        if (text.length > 420) return null
        val encoded = URLEncoder.encode(text, "UTF-8")
        val url = URL(
            "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$source&tl=zh-CN&dt=t&q=$encoded"
        )
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 650
            readTimeout = 800
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) ScreenTranslator/1.2")
        }
        try {
            if (connection.responseCode !in 200..299) return null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONArray(body)
            val segments = root.optJSONArray(0) ?: return null
            val translated = buildString {
                for (index in 0 until segments.length()) {
                    val segment = segments.optJSONArray(index) ?: continue
                    append(segment.optString(0))
                }
            }.trim()
            return translated.takeIf { it.isNotBlank() && !it.equals(text, ignoreCase = true) }
        } finally {
            connection.disconnect()
        }
    }

    /** MyMemory backup endpoint, also time-bounded. */
    private fun myMemoryTranslate(text: String, source: String): String {
        require(text.length <= 450) { "Text exceeds online endpoint limit" }
        val encoded = URLEncoder.encode(text, "UTF-8")
        val pair = URLEncoder.encode("$source|zh-CN", "UTF-8")
        val url = URL("https://api.mymemory.translated.net/get?q=$encoded&langpair=$pair")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 550
            readTimeout = 700
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ScreenTranslator/1.2 Android")
        }
        try {
            val responseCode = connection.responseCode
            val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
            val body = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val raw = JSONObject(body).optJSONObject("responseData")?.optString("translatedText")
                ?.takeIf { it.isNotBlank() && !it.equals("null", true) }
                ?: throw IllegalStateException("Empty online translation")
            val decoded = if (Build.VERSION.SDK_INT >= 24) {
                Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
            } else {
                @Suppress("DEPRECATION")
                Html.fromHtml(raw).toString()
            }
            return decoded.replace("\r", "").trim().ifBlank { throw IllegalStateException("Empty decoded translation") }
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun translator(japaneseSource: Boolean): Translator {
        val current = if (japaneseSource) japanese else english
        if (current != null) return current
        val mutex = if (japaneseSource) japaneseMutex else englishMutex

        return mutex.withLock {
            val existing = if (japaneseSource) japanese else english
            if (existing != null) return@withLock existing

            onStatus?.invoke(if (japaneseSource) "首次准备日文离线模型" else "首次准备英文离线模型")
            val options = TranslatorOptions.Builder()
                .setSourceLanguage(if (japaneseSource) TranslateLanguage.JAPANESE else TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.CHINESE)
                .build()
            val created = Translation.getClient(options)
            try {
                suspendCancellableCoroutine<Unit> { continuation ->
                    created.downloadModelIfNeeded()
                        .addOnSuccessListener {
                            if (continuation.isActive) continuation.resume(Unit)
                        }
                        .addOnFailureListener { error ->
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                }
            } catch (error: Exception) {
                created.close()
                throw error
            }
            if (japaneseSource) japanese = created else english = created
            onStatus?.invoke("离线语言模型已就绪")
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
